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
