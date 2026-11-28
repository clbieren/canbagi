<#
.SYNOPSIS
CanBağı Faz 9 seans ön kontrol betiği (yönetici izni gerektirmez).
Docker, adb, bağlı telefonlar, sunucu portu (8080) ve APK varlığını denetler.
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [int]$ServerPort = 8080
)

$ErrorActionPreference = "Continue"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$apkPath = Join-Path $repoRoot "android\app\build\outputs\apk\standard\debug\app-standard-debug.apk"

Write-Host "=== CanBagi Seans On Kontrol ===" -ForegroundColor Cyan

# 1) Docker
$dockerCmd = Get-Command docker -ErrorAction SilentlyContinue
if ($null -eq $dockerCmd) {
    Write-Host "[UYARI] docker bulunamadi. Sunucu/PostgreSQL baslatmak icin Docker Desktop kurun." -ForegroundColor Yellow
} else {
    if ($PSCmdlet.ShouldProcess("docker info", "Docker durumunu kontrol et")) {
        docker info *> $null
        if ($LASTEXITCODE -eq 0) {
            Write-Host "[TAMAM] Docker calisiyor." -ForegroundColor Green
        } else {
            Write-Host "[HATA] Docker Desktop acik degil. Lutfen Docker Desktop'i baslatin." -ForegroundColor Red
        }
    }
}

# 2) adb ve bagli cihazlar
$adbCmd = Get-Command adb -ErrorAction SilentlyContinue
if ($null -eq $adbCmd) {
    Write-Host "[UYARI] adb PATH uzerinde degil (Android platform-tools kurulu degilse telefondan APK kurup Seans Raporunu Paylas kullanabilirsiniz)." -ForegroundColor Yellow
} else {
    if ($PSCmdlet.ShouldProcess("adb devices", "Bagli Android telefonlari listele")) {
        $devLines = adb devices | Select-String "\tdevice$"
        if ($devLines.Count -eq 0) {
            Write-Host "[UYARI] Bagli ve yetkili Android telefon gorunmuyor (USB hata ayiklama iznini onaylayin)." -ForegroundColor Yellow
        } else {
            Write-Host "[TAMAM] Bagli telefon sayisi: $($devLines.Count)" -ForegroundColor Green
            $devLines | ForEach-Object { Write-Host "  - $($_.Line)" }
        }
    }
}

# 3) Port kontrolu
$portBusy = $false
if ($PSCmdlet.ShouldProcess("127.0.0.1:$ServerPort", "Port durumunu kontrol et")) {
    $tcp = Test-NetConnection -ComputerName 127.0.0.1 -Port $ServerPort -WarningAction SilentlyContinue
    $portBusy = [bool]$tcp.TcpTestSucceeded
    if ($portBusy) {
        Write-Host "[BILGI] Port $ServerPort su an dinleniyor (sunucu zaten acik olabilir)." -ForegroundColor Cyan
    } else {
        Write-Host "[TAMAM] Port $ServerPort bos." -ForegroundColor Green
    }
}

# 4) APK kontrolu
if (Test-Path $apkPath) {
    $sizeMb = [Math]::Round((Get-Item $apkPath).Length / 1MB, 2)
    Write-Host "[TAMAM] Debug APK hazir: $apkPath ($sizeMb MB)" -ForegroundColor Green
} else {
    Write-Host "[UYARI] Debug APK bulunamadi. Derlemek icin: .\tools\session\kur.ps1 -BuildOnly" -ForegroundColor Yellow
}
