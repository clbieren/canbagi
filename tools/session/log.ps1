<#
.SYNOPSIS
Bağlı Android telefondan yalnızca CANBAGI etiketli logcat çıktısını UTF-8 olarak docs/phase0/logs/ altına kaydeder.
PowerShell'de '>' yönlendirmesi YERİNE her zaman '| Out-File -Encoding utf8' kullanır.
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [string]$Serial = "",
    [string]$SessionLabel = "seans",
    [switch]$DumpAndExit
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$logDir = Join-Path $repoRoot "docs\phase0\logs"
$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
$safeLabel = ($SessionLabel -replace "[^a-zA-Z0-9_-]", "_")
$outFile = Join-Path $logDir "${safeLabel}_${stamp}.log"

if ($PSCmdlet.ShouldProcess($logDir, "Log dizinini hazirla")) {
    New-Item -ItemType Directory -Path $logDir -Force | Out-Null
}

$adbCmd = Get-Command adb -ErrorAction SilentlyContinue
if ($null -eq $adbCmd -and -not $WhatIfPreference) {
    throw "adb bulunamadi. Telefon uzerindeki 'Rapor -> Raporu Paylas (.txt)' dugmesini kullanabilirsiniz."
}

$adbArgs = @()
if (-not [string]::IsNullOrWhiteSpace($Serial)) {
    $adbArgs += @("-s", $Serial)
}
$adbArgs += @("logcat", "-v", "time", "CANBAGI:V", "*:S")
if ($DumpAndExit) {
    $adbArgs += "-d"
}

if ($PSCmdlet.ShouldProcess($outFile, "adb logcat CANBAGI:V -> UTF-8 dosyaya yaz")) {
    Write-Host "CANBAGI loglari kaydediliyor -> $outFile (Durdurmak icin Ctrl+C)" -ForegroundColor Cyan
    & adb @adbArgs | Out-File -FilePath $outFile -Encoding utf8
    Write-Host "[TAMAM] Log dosyasi kaydedildi: $outFile" -ForegroundColor Green
}
