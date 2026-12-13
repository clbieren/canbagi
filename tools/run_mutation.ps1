param(
    [Parameter(Mandatory = $true)]
    [string]$TargetFile,
    [Parameter(Mandatory = $true)]
    [string]$Find,
    [Parameter(Mandatory = $true)]
    [string]$Replace,
    [Parameter(Mandatory = $true)]
    [string]$TestCommand,
    [string]$RepoRoot = (Get-Location).Path
)

$ErrorActionPreference = "Stop"

$dirtyBefore = git -C $RepoRoot status --porcelain
if ($LASTEXITCODE -ne 0) {
    Write-Error "git status basarisiz oldu (RepoRoot=$RepoRoot)."
    exit 2
}
if (-not [string]::IsNullOrWhiteSpace(($dirtyBefore | Out-String))) {
    Write-Error "DUR: Mutasyon oncesi calisma agaci temiz degil! Once commit veya temizlik yapin.`n$($dirtyBefore | Out-String)"
    exit 2
}

$resolvedTarget = if ([System.IO.Path]::IsPathRooted($TargetFile)) {
    $TargetFile
} else {
    Join-Path $RepoRoot $TargetFile
}

if (-not (Test-Path $resolvedTarget)) {
    Write-Error "Hedef dosya bulunamadi: $resolvedTarget"
    exit 2
}

$testExit = 1
try {
    $raw = [System.IO.File]::ReadAllText($resolvedTarget, [System.Text.Encoding]::UTF8)
    if (-not $raw.Contains($Find)) {
        throw "Mutasyon hedef metni bulunamadi ($TargetFile): $Find"
    }
    $mutated = $raw.Replace($Find, $Replace)
    [System.IO.File]::WriteAllText($resolvedTarget, $mutated, [System.Text.UTF8Encoding]::new($false))

    Invoke-Expression $TestCommand
    if ($null -eq $LASTEXITCODE) {
        $testExit = 0
    } else {
        $testExit = [int]$LASTEXITCODE
    }
} finally {
    git -C $RepoRoot checkout -- $TargetFile | Out-Null
}

git -C $RepoRoot diff --exit-code | Out-Null
if ($LASTEXITCODE -ne 0) {
    Write-Error "KRITIK: Mutasyon sonrasi git diff --exit-code sifir degil! Calisma agaci kirli kaldi."
    exit 3
}

exit $testExit
