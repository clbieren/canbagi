<#
.SYNOPSIS
Docker Desktop olmadan yerel CanBagi demo sunucusunu (InMemory) ve AFAD Yetkili Web Panelini (Vite) başlatır.
Yonetici izni gerektirmez; parola/sir gomulu DEGILDIR, calisma aninda uretilir.
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [string]$AdminUser = "",
    [string]$AdminPassword = "",
    [int]$Port = 8080,
    [int]$PanelPort = 5173,
    [switch]$NoBrowser
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$androidDir = Join-Path $repoRoot "android"
$panelDir = Join-Path $repoRoot "panel"
$serverBat = Join-Path $repoRoot "server\build\install\server\bin\server.bat"

function Find-JavaHome {
    if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
        return $env:JAVA_HOME
    }
    $jbr = "D:\AndroidStudio\jbr"
    if (Test-Path (Join-Path $jbr "bin\java.exe")) {
        return $jbr
    }
    $javaCmd = Get-Command java -ErrorAction SilentlyContinue
    if ($null -ne $javaCmd) {
        return (Split-Path (Split-Path $javaCmd.Source -Parent) -Parent)
    }
    return $null
}

function New-RandomBase32([int]$ByteCount = 20) {
    $bytes = New-Object byte[] $ByteCount
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    $alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    $sb = New-Object System.Text.StringBuilder
    $buffer = 0
    $bitsLeft = 0
    foreach ($b in $bytes) {
        $buffer = ($buffer -shl 8) -bor ($b -band 0xFF)
        $bitsLeft += 8
        while ($bitsLeft -ge 5) {
            $index = ($buffer -shr ($bitsLeft - 5)) -band 0x1F
            [void]$sb.Append($alphabet[$index])
            $bitsLeft -= 5
        }
    }
    if ($bitsLeft -gt 0) {
        $index = ($buffer -shl (5 - $bitsLeft)) -band 0x1F
        [void]$sb.Append($alphabet[$index])
    }
    return $sb.ToString()
}

function New-RandomSecretHex([int]$ByteCount = 24) {
    $bytes = New-Object byte[] $ByteCount
    $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
    try { $rng.GetBytes($bytes) } finally { $rng.Dispose() }
    return ([BitConverter]::ToString($bytes) -replace "-", "").ToLowerInvariant()
}

function ConvertFrom-Base32([string]$Base32) {
    $clean = ($Base32.ToUpperInvariant() -creplace "[^A-Z2-7]", "")
    $alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    $out = New-Object System.Collections.Generic.List[byte]
    $buffer = 0
    $bitsLeft = 0
    foreach ($ch in $clean.ToCharArray()) {
        $val = $alphabet.IndexOf($ch)
        if ($val -lt 0) { continue }
        $buffer = ($buffer -shl 5) -bor $val
        $bitsLeft += 5
        if ($bitsLeft -ge 8) {
            $out.Add([byte](($buffer -shr ($bitsLeft - 8)) -band 0xFF))
            $bitsLeft -= 8
        }
    }
    return ,$out.ToArray()
}

function Get-TotpCode([string]$Base32Secret) {
    $epoch = [DateTimeOffset]::UtcNow.ToUnixTimeSeconds()
    $step = [int64][Math]::Floor($epoch / 30.0)
    $remSec = 30 - [int]($epoch % 30)
    $counter = [BitConverter]::GetBytes($step)
    if ([BitConverter]::IsLittleEndian) {
        [Array]::Reverse($counter)
    }
    $key = [byte[]](ConvertFrom-Base32 $Base32Secret)
    $hmac = New-Object System.Security.Cryptography.HMACSHA1 (,$key)
    try {
        $hash = $hmac.ComputeHash($counter)
    } finally {
        $hmac.Dispose()
    }
    $offset = $hash[$hash.Length - 1] -band 0x0F
    $binary = (($hash[$offset] -band 0x7F) -shl 24) -bor
              (($hash[$offset + 1] -band 0xFF) -shl 16) -bor
              (($hash[$offset + 2] -band 0xFF) -shl 8) -bor
              ($hash[$offset + 3] -band 0xFF)
    $code = ($binary % 1000000).ToString("D6")
    return [PSCustomObject]@{
        Code = $code
        RemainingSec = $remSec
    }
}

function Get-LanIpv4Addresses {
    return @(Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
        Where-Object {
            $_.IPAddress -notlike "127.*" -and
            $_.IPAddress -notlike "169.254.*" -and
            $_.InterfaceAlias -notmatch "Loopback|vEthernet|WSL|Docker|VMware|VirtualBox"
        } |
        Select-Object InterfaceAlias, IPAddress)
}

function Wait-HttpReady([string]$Url, [int]$TimeoutSec = 30) {
    $deadline = (Get-Date).AddSeconds($TimeoutSec)
    while ((Get-Date) -lt $deadline) {
        try {
            $resp = Invoke-WebRequest -Uri $Url -UseBasicParsing -TimeoutSec 2 -ErrorAction Stop
            if ($resp.StatusCode -ge 200 -and $resp.StatusCode -lt 500) {
                return $true
            }
        } catch {
            Start-Sleep -Milliseconds 500
        }
    }
    return $false
}

function Stop-ProcessTree([System.Diagnostics.Process]$Proc) {
    if ($null -eq $Proc) { return }
    try {
        if (-not $Proc.HasExited) {
            & taskkill.exe /PID $Proc.Id /T /F *> $null
        }
    } catch {
        # Cikis temizligi sirasinda yoksay
    }
}

$javaHome = Find-JavaHome
if ([string]::IsNullOrWhiteSpace($javaHome)) {
    throw "JDK 17+ bulunamadi. JAVA_HOME veya PATH icinde Java olmali."
}
$env:JAVA_HOME = $javaHome

if (-not (Test-Path $serverBat)) {
    Write-Host "[HAZIRLIK] Sunucu paketi derleniyor (:server:installDist)..." -ForegroundColor Cyan
    if ($PSCmdlet.ShouldProcess($androidDir, "gradlew.bat :server:installDist")) {
        Push-Location $androidDir
        try {
            & .\gradlew.bat :server:installDist --console=plain
            if ($LASTEXITCODE -ne 0) {
                throw ":server:installDist basarisiz oldu."
            }
        } finally {
            Pop-Location
        }
    }
}

if (-not (Test-Path (Join-Path $panelDir "node_modules"))) {
    throw "panel/node_modules bulunamadi. Once 'cd panel; npm install' calistirin."
}

if ([string]::IsNullOrWhiteSpace($AdminUser) -or $AdminUser -eq "<CHANGE_ME>") {
    if ($WhatIfPreference) {
        $AdminUser = "operator"
    } else {
        $inputUser = Read-Host "AFAD Paneli kullanici adi [Enter = operator]"
        $AdminUser = if ([string]::IsNullOrWhiteSpace($inputUser)) { "operator" } else { $inputUser.Trim() }
    }
}

if ([string]::IsNullOrWhiteSpace($AdminPassword) -or $AdminPassword -eq "<CHANGE_ME>") {
    if ($WhatIfPreference) {
        $AdminPassword = "<CHANGE_ME>"
    } else {
        while ($true) {
            $sec = Read-Host "AFAD Paneli parolasi (en az 8 karakter)" -AsSecureString
            $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
            try { $AdminPassword = [Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr) }
            finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
            if ($AdminPassword.Length -ge 8) { break }
            Write-Host "Parola en az 8 karakter olmalidir." -ForegroundColor Yellow
        }
    }
}

if (-not $PSCmdlet.ShouldProcess("Port $Port & $PanelPort", "Yerel sunucu ve AFAD panelini baslat")) {
    return
}

$jwtSecret = New-RandomSecretHex 24
$totpSecret = New-RandomBase32 20

$logDir = Join-Path ([System.IO.Path]::GetTempPath()) "canbagi_local_session"
if (-not (Test-Path $logDir)) {
    New-Item -ItemType Directory -Path $logDir -Force | Out-Null
}
$serverLogOut = Join-Path $logDir "server.out.log"
$serverLogErr = Join-Path $logDir "server.err.log"
$panelLogOut = Join-Path $logDir "panel.out.log"
$panelLogErr = Join-Path $logDir "panel.err.log"

$env:APP_ENV = "test"
$env:ALLOW_INSECURE_HTTP_TEST = "true"
$env:CANBAGI_PORT = "$Port"
$env:CANBAGI_JWT_SECRET = $jwtSecret
$env:CANBAGI_SEED_ADMIN_USER = $AdminUser
$env:CANBAGI_SEED_ADMIN_PASS = $AdminPassword
$env:CANBAGI_SEED_ADMIN_TOTP_SECRET = $totpSecret
$env:CANBAGI_DB_URL = ""
$env:JAVA_OPTS = "-Duser.language=en -Duser.country=US"
$env:VITE_API_TARGET = "http://127.0.0.1:$Port"

$serverProc = $null
$panelProc = $null

try {
    Write-Host "[1/2] CanBagi Sunucu baslatiliyor (port $Port, Docker'siz bellek-ici mod)..." -ForegroundColor Cyan
    $serverProc = Start-Process -FilePath "cmd.exe" `
        -ArgumentList "/c", "`"$serverBat`"" `
        -WorkingDirectory $repoRoot `
        -WindowStyle Hidden `
        -RedirectStandardOutput $serverLogOut `
        -RedirectStandardError $serverLogErr `
        -PassThru

    if (-not (Wait-HttpReady "http://127.0.0.1:$Port/health" 35)) {
        $errTail = if (Test-Path $serverLogErr) { (Get-Content $serverLogErr -Tail 20) -join "`n" } else { "" }
        throw "Sunucu baslatilamadi (port $Port yanit vermedi). Log:`n$errTail"
    }

    Write-Host "[2/2] AFAD Yetkili Web Paneli baslatiliyor (port $PanelPort)..." -ForegroundColor Cyan
    $panelProc = Start-Process -FilePath "cmd.exe" `
        -ArgumentList "/c", "npm run dev -- --port $PanelPort" `
        -WorkingDirectory $panelDir `
        -WindowStyle Hidden `
        -RedirectStandardOutput $panelLogOut `
        -RedirectStandardError $panelLogErr `
        -PassThru

    if (-not (Wait-HttpReady "http://localhost:$PanelPort" 30)) {
        $pErrTail = if (Test-Path $panelLogErr) { (Get-Content $panelLogErr -Tail 20) -join "`n" } else { "" }
        throw "Panel baslatilamadi (port $PanelPort yanit vermedi). Log:`n$pErrTail"
    }

    if (-not $NoBrowser) {
        Start-Process "http://localhost:$PanelPort" | Out-Null
    }

    $ips = Get-LanIpv4Addresses
    Write-Host ""
    Write-Host "================================================================" -ForegroundColor Green
    Write-Host "  CANBAGI YEREL SUNUCU + AFAD PANELI HAZIR (Docker'siz)" -ForegroundColor Green
    Write-Host "================================================================" -ForegroundColor Green
    Write-Host "  AFAD Paneli (PC Tarayici) : http://localhost:$PanelPort" -ForegroundColor White
    Write-Host "  Sunucu Saglik (PC)        : http://localhost:$Port/health" -ForegroundColor Gray
    if ($ips.Count -gt 0) {
        foreach ($ip in $ips) {
            Write-Host "  Telefona Yazilacak Adres  : http://$($ip.IPAddress):$Port  ($($ip.InterfaceAlias))" -ForegroundColor Yellow
        }
    } else {
        Write-Host "  Telefona Yazilacak Adres  : http://<PC-IP>:$Port" -ForegroundColor Yellow
    }
    $listenerConn = Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1
    if ($null -ne $listenerConn) {
        $procInfo = Get-Process -Id $listenerConn.OwningProcess -ErrorAction SilentlyContinue
        $procName = if ($null -ne $procInfo) { $procInfo.ProcessName } else { "bilinmiyor" }
        Write-Host "  Port $Port Dinleyen Surec  : PID $($listenerConn.OwningProcess) ($procName)" -ForegroundColor Gray
    } else {
        Write-Host "  [UYARI] Port $Port uzerinde dinleyen TCP sureci gorunmuyor!" -ForegroundColor Red
    }
    $fwAllow = Get-NetFirewallRule -Enabled True -Direction Inbound -Action Allow -ErrorAction SilentlyContinue |
        Where-Object {
            $pf = $_ | Get-NetFirewallPortFilter -ErrorAction SilentlyContinue
            $null -ne $pf -and ($pf.Protocol -eq "TCP" -or $pf.Protocol -eq "Any") -and ($pf.LocalPort -contains "$Port" -or $pf.LocalPort -eq "Any")
        } | Select-Object -First 1
    if ($null -eq $fwAllow) {
        Write-Host "----------------------------------------------------------------" -ForegroundColor DarkGray
        Write-Host "  [UYARI] Windows Guvenlik Duvari TCP $Port gelen izni bulunamadi!" -ForegroundColor Yellow
        Write-Host "  Telefonlar ayni Wi-Fi/Hotspot'ta baglanamazsa Yonetici PowerShell'de calistirin:" -ForegroundColor Yellow
        Write-Host "  New-NetFirewallRule -DisplayName `"CanBagi $Port`" -Direction Inbound -LocalPort $Port -Protocol TCP -Action Allow -Profile Any" -ForegroundColor Cyan
    } else {
        Write-Host "  Guvenlik Duvari ($Port)    : Izinli ($($fwAllow.DisplayName))" -ForegroundColor Green
    }
    Write-Host "----------------------------------------------------------------" -ForegroundColor DarkGray
    Write-Host "  Panel Kullanici Adi       : $AdminUser" -ForegroundColor Cyan
    Write-Host "  Panel Parolasi            : (az once girdiginiz parola)" -ForegroundColor Cyan
    Write-Host "----------------------------------------------------------------" -ForegroundColor DarkGray
    Write-Host "  Not: Telefonlar 'Sunucu yanit vermedi' derse Wi-Fi'nin ayni" -ForegroundColor DarkYellow
    Write-Host "  agda oldugunu ve Windows Guvenlik Duvari TCP $Port iznini" -ForegroundColor DarkYellow
    Write-Host "  kontrol edin (Veya PC Wi-Fi profilini 'Ozel Ag' yapin)." -ForegroundColor DarkYellow
    Write-Host "  Kapatmak icin bu pencerede Ctrl+C basin." -ForegroundColor Gray
    Write-Host ""

    while (-not $serverProc.HasExited -and -not $panelProc.HasExited) {
        $totp = Get-TotpCode $totpSecret
        Write-Host "`r  Canli 6 Haneli TOTP Kodu: $($totp.Code)  ($($totp.RemainingSec.ToString('D2')) sn kaldi)   " -NoNewline -ForegroundColor Green
        Start-Sleep -Seconds 2
    }
    Write-Host ""
    Write-Host "[UYARI] Sunucu veya panel sureci sonlandi. Loglar: $logDir" -ForegroundColor Yellow
} finally {
    Write-Host ""
    Write-Host "[KAPANIYOR] Sunucu ve panel kapatiliyor..." -ForegroundColor Cyan
    Stop-ProcessTree $panelProc
    Stop-ProcessTree $serverProc
}
