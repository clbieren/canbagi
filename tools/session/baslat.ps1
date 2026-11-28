<#
.SYNOPSIS
CanBağı yerel demo sunucusu + PostgreSQL + Yetkili Web Panelini başlatır (yönetici izni gerektirmez).
Admin kimlik bilgileri için kullanıcıdan parola ister (sabit parola gömülü DEĞİLDİR).
#>
[CmdletBinding(SupportsShouldProcess = $true)]
param(
    [string]$AdminUser = "",
    [string]$AdminPassword = ""
)

$ErrorActionPreference = "Stop"
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..\..")).Path
$composeFile = Join-Path $repoRoot "docker-compose.yml"

if (-not (Test-Path $composeFile)) {
    throw "docker-compose.yml bulunamadi: $composeFile"
}

if ([string]::IsNullOrWhiteSpace($AdminUser) -or $AdminUser -eq "<CHANGE_ME>") {
    if ($WhatIfPreference) {
        $AdminUser = "<CHANGE_ME>"
    } else {
        $AdminUser = Read-Host "Demo panel admin kullanici adi (or. operator)"
    }
}
if ([string]::IsNullOrWhiteSpace($AdminPassword) -or $AdminPassword -eq "<CHANGE_ME>") {
    if ($WhatIfPreference) {
        $AdminPassword = "<CHANGE_ME>"
    } else {
        $sec = Read-Host "Demo panel admin parolasi (en az 10 karakter)" -AsSecureString
        $bstr = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($sec)
        try { $AdminPassword = [Runtime.InteropServices.Marshal]::PtrToStringAuto($bstr) }
        finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($bstr) }
    }
}

if ($PSCmdlet.ShouldProcess($composeFile, "docker compose up -d (sunucu + postgres + panel)")) {
    $env:CANBAGI_ADMIN_USER = $AdminUser
    $env:CANBAGI_ADMIN_PASS = $AdminPassword
    $env:ALLOW_INSECURE_HTTP_TEST = "true"
    docker compose -f $composeFile up -d
    if ($LASTEXITCODE -ne 0) {
        throw "docker compose baslatilamadi. Docker Desktop durumunu kontrol edin."
    }
    Write-Host "[TAMAM] Demo ortami ayakta. Panel: http://localhost:5173  Sunucu: http://localhost:8080/health" -ForegroundColor Green
}
