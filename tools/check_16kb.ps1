param(
    [string]$ApkPath = "android/app/build/outputs/apk/standard/debug/app-standard-debug.apk"
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

if (-not (Test-Path $ApkPath)) {
    throw "APK bulunamadi: $ApkPath (once :app:assembleStandardDebug calistirin)"
}

$resolvedApk = (Resolve-Path $ApkPath).Path
Write-Host "=== CanBagi 16 KB Sayfa Hizalama Denetimi ==="
Write-Host "APK: $resolvedApk"

# 1) zipalign -P 16 -c 4 kontrolu
$sdkRoot = if ($env:ANDROID_HOME) { $env:ANDROID_HOME } elseif ($env:ANDROID_SDK_ROOT) { $env:ANDROID_SDK_ROOT } else { Join-Path $env:LOCALAPPDATA "Android\Sdk" }
$zipalign = Get-ChildItem -Path (Join-Path $sdkRoot "build-tools") -Filter "zipalign.exe" -Recurse -ErrorAction SilentlyContinue |
    Sort-Object FullName -Descending | Select-Object -First 1

$zipalignOk = $false
if ($null -ne $zipalign) {
    Write-Host "zipalign: $($zipalign.FullName)"
    $zaOut = & $zipalign.FullName -P 16 -c -v 4 $resolvedApk 2>&1
    $zaCode = $LASTEXITCODE
    $zipalignOk = ($zaCode -eq 0)
    Write-Host "zipalign -P 16 -c 4 exit=$zaCode (OK=$zipalignOk)"
} else {
    Write-Host "UYARI: zipalign.exe bulunamadi (SDK: $sdkRoot)"
}

# 2) APK icindeki tum .so dosyalarinin ELF PT_LOAD p_align kontrolu
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($resolvedApk)
$results = @()
$has64BitFailure = $false

try {
    foreach ($entry in ($zip.Entries | Where-Object { $_.FullName -like "lib/*.so" } | Sort-Object FullName)) {
        $stream = $entry.Open()
        $ms = New-Object System.IO.MemoryStream
        $stream.CopyTo($ms)
        $stream.Close()
        $bytes = $ms.ToArray()
        $ms.Close()

        if ($bytes.Length -lt 64 -or $bytes[0] -ne 0x7F -or $bytes[1] -ne 0x45 -or $bytes[2] -ne 0x4C -or $bytes[3] -ne 0x46) {
            $results += [PSCustomObject]@{ Entry = $entry.FullName; Class = "INVALID"; MinLoadAlign = 0; Aligned16KB = $false }
            continue
        }

        $eiClass = $bytes[4] # 1=ELF32, 2=ELF64
        $minLoadAlign = [uint64]::MaxValue
        $loadCount = 0

        if ($eiClass -eq 2) {
            # ELF64 little-endian
            $ePhoff = [BitConverter]::ToUInt64($bytes, 32)
            $ePhentsize = [BitConverter]::ToUInt16($bytes, 54)
            $ePhnum = [BitConverter]::ToUInt16($bytes, 56)
            for ($i = 0; $i -lt $ePhnum; $i++) {
                $off = [int]($ePhoff + ($i * $ePhentsize))
                $pType = [BitConverter]::ToUInt32($bytes, $off)
                if ($pType -eq 1) { # PT_LOAD
                    $pAlign = [BitConverter]::ToUInt64($bytes, $off + 48)
                    if ($pAlign -lt $minLoadAlign) { $minLoadAlign = $pAlign }
                    $loadCount++
                }
            }
            $elfClass = "ELF64"
        } else {
            # ELF32 little-endian
            $ePhoff = [BitConverter]::ToUInt32($bytes, 28)
            $ePhentsize = [BitConverter]::ToUInt16($bytes, 42)
            $ePhnum = [BitConverter]::ToUInt16($bytes, 44)
            for ($i = 0; $i -lt $ePhnum; $i++) {
                $off = [int]($ePhoff + ($i * $ePhentsize))
                $pType = [BitConverter]::ToUInt32($bytes, $off)
                if ($pType -eq 1) { # PT_LOAD
                    $pAlign = [uint64][BitConverter]::ToUInt32($bytes, $off + 28)
                    if ($pAlign -lt $minLoadAlign) { $minLoadAlign = $pAlign }
                    $loadCount++
                }
            }
            $elfClass = "ELF32"
        }

        if ($loadCount -eq 0) { $minLoadAlign = 0 }
        $aligned16 = ($minLoadAlign -ge 16384)
        $is64Abi = ($entry.FullName -like "lib/arm64-v8a/*" -or $entry.FullName -like "lib/x86_64/*")
        if ($is64Abi -and -not $aligned16) {
            $has64BitFailure = $true
        }

        $results += [PSCustomObject]@{
            Entry = $entry.FullName
            Class = $elfClass
            MinLoadAlign = $minLoadAlign
            Aligned16KB = $aligned16
        }
    }
} finally {
    $zip.Dispose()
}

$results | Format-Table -AutoSize
if ($has64BitFailure -or -not $zipalignOk) {
    Write-Host "SONUC: 16 KB UYUMSUZ (64-bit .so hizalama hatasi=$has64BitFailure, zipalignOk=$zipalignOk)"
    exit 1
} else {
    Write-Host "SONUC: 16 KB UYUMLU (tum 64-bit .so p_align >= 16384 ve zipalign -P 16 OK)"
    exit 0
}
