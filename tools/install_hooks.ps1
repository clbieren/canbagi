param(
    [string]$RepoRoot = (Get-Location).Path
)

$ErrorActionPreference = "Stop"

$src = Join-Path $RepoRoot "tools\hooks\pre-commit"
$dstDir = Join-Path $RepoRoot ".git\hooks"
$dst = Join-Path $dstDir "pre-commit"

if (-not (Test-Path $src)) {
    Write-Error "Hook kaynak dosyasi bulunamadi: $src"
    exit 1
}
if (-not (Test-Path $dstDir)) {
    New-Item -ItemType Directory -Path $dstDir -Force | Out-Null
}

Copy-Item -Path $src -Destination $dst -Force
Write-Host "Pre-commit hook kuruldu: $dst"
exit 0
