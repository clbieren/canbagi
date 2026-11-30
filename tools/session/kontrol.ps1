<#
.SYNOPSIS
CanBagi Faz 9 seans on kontrol betigi (yonetici izni gerektirmez, salt ASCII).
Arac surumleri (java/node/npm/python/git), Docker, adb/bagli telefonlar, port 8080 ve APK varligini denetler.
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [int]$ServerPort = 8080
)

$ErrorActionPreference = "Continue"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$apkPath = Join-Path $repoRoot "android\app\build\outputs\apk\standard\debug\app-standard-debug.apk"

$okCount = 0
$warnCount = 0
$errCount = 0

function Add-Ok([string]$msg) {
    $script:okCount++
    Write-Host "[TAMAM] $msg" -ForegroundColor Green
}
function Add-Warn([string]$msg) {
    $script:warnCount++
    Write-Host "[UYARI] $msg" -ForegroundColor Yellow
}
function Add-Err([string]$msg) {
    $script:errCount++
    Write-Host "[HATA] $msg" -ForegroundColor Red
}

Write-Host "=== CanBagi Seans On Kontrol ===" -ForegroundColor Cyan

# 1) Arac surumleri: java (>=17), node (>=18), npm, python, git
$javaExe = $null
$javaCmd = Get-Command java -ErrorAction SilentlyContinue
if ($null -ne $javaCmd) {
    $javaExe = $javaCmd.Source
} elseif ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME "bin\java.exe"))) {
    $javaExe = Join-Path $env:JAVA_HOME "bin\java.exe"
}
if ($null -eq $javaExe) {
    Add-Warn "java bulunamadi (PATH veya JAVA_HOME icinde JDK 17/21 gerekli)."
} else {
    if ($PSCmdlet.ShouldProcess($javaExe, "java -version kontrol et")) {
        $jOut = (& $javaExe -version 2>&1 | Select-Object -First 1) -as [string]
        $jMajor = 0
        if ($jOut -match '"(\d+)(?:\.(\d+))?') {
            $jMajor = [int]$Matches[1]
            if ($jMajor -eq 1 -and $Matches[2]) { $jMajor = [int]$Matches[2] }
        }
        if ($jMajor -lt 17) {
            Add-Warn "Java surumu eski veya okunamadi (JDK 17+ gerekli): $jOut"
        } else {
            Add-Ok "Java: $jOut"
        }
    }
}

$nodeCmd = Get-Command node -ErrorAction SilentlyContinue
if ($null -eq $nodeCmd) {
    Add-Warn "node bulunamadi (panel icin Node 18+ gerekli)."
} else {
    if ($PSCmdlet.ShouldProcess("node --version", "Node surumunu kontrol et")) {
        $nOut = (& node --version 2>&1 | Select-Object -First 1) -as [string]
        $nMajor = 0
        if ($nOut -match 'v?(\d+)') { $nMajor = [int]$Matches[1] }
        if ($nMajor -lt 18) {
            Add-Warn "Node surumu eski (Node 18+ gerekli): $nOut"
        } else {
            Add-Ok "Node: $nOut"
        }
    }
}

$npmCmd = Get-Command npm -ErrorAction SilentlyContinue
if ($null -eq $npmCmd) {
    Add-Warn "npm bulunamadi (panel derlemesi icin gerekli)."
} else {
    if ($PSCmdlet.ShouldProcess("npm --version", "npm surumunu kontrol et")) {
        $npmOut = (& npm --version 2>&1 | Select-Object -First 1) -as [string]
        Add-Ok "npm: $npmOut"
    }
}

$pyCmd = Get-Command python -ErrorAction SilentlyContinue
if ($null -eq $pyCmd) {
    Add-Warn "python bulunamadi (yardimci araclar icin onerilir)."
} else {
    if ($PSCmdlet.ShouldProcess("python --version", "Python surumunu kontrol et")) {
        $pyOut = (& python --version 2>&1 | Select-Object -First 1) -as [string]
        Add-Ok "Python: $pyOut"
    }
}

$gitCmd = Get-Command git -ErrorAction SilentlyContinue
if ($null -eq $gitCmd) {
    Add-Warn "git bulunamadi."
} else {
    if ($PSCmdlet.ShouldProcess("git --version", "Git surumunu kontrol et")) {
        $gitOut = (& git --version 2>&1 | Select-Object -First 1) -as [string]
        Add-Ok "Git: $gitOut"
    }
}

# 2) Docker
$dockerCmd = Get-Command docker -ErrorAction SilentlyContinue
if ($null -eq $dockerCmd) {
    Add-Warn "docker bulunamadi. Sunucu/PostgreSQL baslatmak icin Docker Desktop kurun."
} else {
    if ($PSCmdlet.ShouldProcess("docker info", "Docker durumunu kontrol et")) {
        docker info *> $null
        if ($LASTEXITCODE -eq 0) {
            Add-Ok "Docker calisiyor."
        } else {
            Add-Err "Docker Desktop acik degil. Lutfen Docker Desktop'i baslatin."
        }
    }
}

# 3) adb ve bagli cihazlar (device / unauthorized / offline)
$adbExe = $null
$adbCmd = Get-Command adb -ErrorAction SilentlyContinue
if ($null -ne $adbCmd) {
    $adbExe = $adbCmd.Source
} elseif ($env:LOCALAPPDATA -and (Test-Path (Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"))) {
    $adbExe = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
}

if ($null -eq $adbExe) {
    Add-Warn "adb bulunamadi (Android platform-tools kurulu degilse telefondan APK kurup Seans Raporunu Paylas kullanabilirsiniz)."
} else {
    if ($PSCmdlet.ShouldProcess("$adbExe devices", "Bagli Android telefonlari siniflandir")) {
        $rawLines = & $adbExe devices 2>&1 | Where-Object { $_ -match "^\S+\s+(device|unauthorized|offline)\s*$" }
        $readyDevs = @()
        $unauthDevs = @()
        $offlineDevs = @()
        foreach ($line in $rawLines) {
            $parts = ($line.ToString().Trim() -split "\s+")
            if ($parts.Count -ge 2) {
                switch ($parts[1]) {
                    "device"       { $readyDevs += $parts[0] }
                    "unauthorized" { $unauthDevs += $parts[0] }
                    "offline"      { $offlineDevs += $parts[0] }
                }
            }
        }

        if ($readyDevs.Count -eq 0 -and $unauthDevs.Count -eq 0 -and $offlineDevs.Count -eq 0) {
            Add-Warn "Bagli Android telefon gorunmuyor (USB kablosunu ve hata ayiklamayi kontrol edin)."
        } else {
            if ($readyDevs.Count -gt 0) {
                Add-Ok "Hazir Android telefon sayisi (device): $($readyDevs.Count)"
                foreach ($serial in $readyDevs) {
                    $brand = (& $adbExe -s $serial shell getprop ro.product.manufacturer 2>$null | Out-String).Trim()
                    $model = (& $adbExe -s $serial shell getprop ro.product.model 2>$null | Out-String).Trim()
                    $rel = (& $adbExe -s $serial shell getprop ro.build.version.release 2>$null | Out-String).Trim()
                    Write-Host "  - $serial | $brand $model | Android $rel" -ForegroundColor Cyan
                }
            }
            foreach ($serial in $unauthDevs) {
                Add-Warn "Yetkisiz cihaz ($serial - unauthorized): Telefon ekraninda USB hata ayiklama iznini onaylayin."
            }
            foreach ($serial in $offlineDevs) {
                Add-Warn "Cevrimdisi cihaz ($serial - offline): Kabloyu cikarip takin, adb kill-server deneyin."
            }
        }
    }
}

# 4) Port kontrolu
if ($PSCmdlet.ShouldProcess("127.0.0.1:$ServerPort", "Port durumunu kontrol et")) {
    $tcp = Test-NetConnection -ComputerName 127.0.0.1 -Port $ServerPort -WarningAction SilentlyContinue
    if ([bool]$tcp.TcpTestSucceeded) {
        Write-Host "[BILGI] Port $ServerPort su an dinleniyor (sunucu zaten acik olabilir)." -ForegroundColor Cyan
    } else {
        Add-Ok "Port $ServerPort bos."
    }
}

# 5) APK kontrolu (kur.ps1 icinde -BuildOnly parametresi mevcuttur)
if (Test-Path $apkPath) {
    $sizeMb = [Math]::Round((Get-Item $apkPath).Length / 1MB, 2)
    Add-Ok "Debug APK hazir: $apkPath ($sizeMb MB)"
} else {
    Add-Warn "Debug APK bulunamadi. Derlemek icin: .\tools\session\kur.ps1 -BuildOnly"
}

# 6) OZET ve cikis kodu
Write-Host ""
Write-Host "=== OZET: TAMAM=$okCount | UYARI=$warnCount | HATA=$errCount ===" -ForegroundColor Cyan
if ($errCount -gt 0) {
    exit 1
} else {
    exit 0
}
