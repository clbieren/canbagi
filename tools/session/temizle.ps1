<#
.SYNOPSIS
CanBağı demo sunucusunu durdurur ve isteğe bağlı olarak yerel test verilerini temizler.
Yönetici izni gerektirmez.
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [switch]$RemoveVolumes
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$composeFile = Join-Path $repoRoot "docker-compose.yml"

if (-not (Test-Path $composeFile)) {
    throw "docker-compose.yml bulunamadi: $composeFile"
}

$argsList = @("compose", "-f", $composeFile, "down")
if ($RemoveVolumes) {
    $argsList += "-v"
}

if ($PSCmdlet.ShouldProcess($composeFile, "docker $($argsList -join ' ')")) {
    & docker @argsList
    if ($LASTEXITCODE -ne 0) {
        throw "docker compose down basarisiz oldu."
    }
    Write-Host "[TAMAM] Demo servisleri durduruldu." -ForegroundColor Green
}

# Bagli Android cihazlarda tum adb reverse yonlendirmelerini kaldir
$adbCmd = Get-Command adb -ErrorAction SilentlyContinue
if ($PSCmdlet.ShouldProcess("adb devices", "Tum bagli telefonlarda adb reverse --remove-all calistir")) {
    if ($null -ne $adbCmd) {
        $serials = (adb devices | Select-String "\tdevice$") | ForEach-Object { ($_.Line -split "\s+")[0] }
        foreach ($serial in $serials) {
            adb -s $serial reverse --remove-all
            Write-Host "[TAMAM] $serial icin adb reverse kaldirildi." -ForegroundColor Green
        }
    } else {
        Write-Host "[BILGI] adb bulunamadi; reverse temizligi atlandi." -ForegroundColor Yellow
    }
}
