<#
.SYNOPSIS
CanBağı debug APK derler ve bağlı tüm Android telefonlara (adb -s <seri> install -r) kurar.
Yönetici izni gerektirmez.
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [switch]$SkipBuild,
    [switch]$BuildOnly
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$androidDir = Join-Path $repoRoot "android"
$apkPath = Join-Path $androidDir "app\build\outputs\apk\standard\debug\app-standard-debug.apk"

if (-not $SkipBuild) {
    if ($PSCmdlet.ShouldProcess($androidDir, "Gradle :app:assembleStandardDebug derle")) {
        Push-Location $androidDir
        try {
            .\gradlew.bat :app:assembleStandardDebug --no-daemon
            if ($LASTEXITCODE -ne 0) {
                throw "APK derlemesi basarisiz oldu. JAVA_HOME ayarini kontrol edin."
            }
        } finally {
            Pop-Location
        }
    }
}

if ($BuildOnly) {
    Write-Host "[TAMAM] APK derlendi (kurulum -BuildOnly ile atlandi): $apkPath" -ForegroundColor Green
    return
}

if (-not (Test-Path $apkPath) -and -not $WhatIfPreference) {
    throw "APK bulunamadi: $apkPath"
}

$adbCmd = Get-Command adb -ErrorAction SilentlyContinue
if ($null -eq $adbCmd) {
    throw "adb bulunamadi. APK'yi elle telefona kopyalayip kurabilirsiniz: $apkPath"
}

if ($PSCmdlet.ShouldProcess("adb devices", "Bagli telefonlara APK kur")) {
    $serials = (adb devices | Select-String "\tdevice$") | ForEach-Object { ($_.Line -split "\s+")[0] }
    if (-not $serials -or $serials.Count -eq 0) {
        throw "Kurulum icin bagli telefon bulunamadi. USB hata ayiklama iznini kontrol edin."
    }
    foreach ($serial in $serials) {
        Write-Host "Kuruluyor -> $serial ..." -ForegroundColor Cyan
        adb -s $serial install -r $apkPath
        if ($LASTEXITCODE -ne 0) {
            throw "Kurulum basarisiz ($serial). Xiaomi cihazlarda 'USB uzerinden yukle' acik olmalidir."
        }
        adb -s $serial reverse tcp:8080 tcp:8080
        Write-Host "[TAMAM] $serial kuruldu ve adb reverse tcp:8080 ayarlandi." -ForegroundColor Green
    }
}
