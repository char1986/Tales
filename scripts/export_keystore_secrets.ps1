<#
.SYNOPSIS
    Print the 4 GitHub Secrets values from local android_app/tales-release.jks & keystore.properties
    for copying into GitHub Repository -> Settings -> Secrets and variables -> Actions.
    NEVER commit keystore files or paste their values into repo/Drive docs!
#>
$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$jksPath = Join-Path $repoRoot "android_app\tales-release.jks"
$propsPath = Join-Path $repoRoot "android_app\keystore.properties"

if (-not (Test-Path $jksPath) -or -not (Test-Path $propsPath)) {
    throw "Local keystore or keystore.properties not found under android_app/"
}

$props = @{}
foreach ($line in Get-Content $propsPath) {
    if ($line -match '^\s*([^#=]+?)\s*=\s*(.+?)\s*$') {
        $props[$matches[1]] = $matches[2]
    }
}

$b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($jksPath))
$b64Out = Join-Path $repoRoot "dist\ANDROID_KEYSTORE_BASE64.local.txt"
New-Item -ItemType Directory -Force -Path (Split-Path $b64Out) | Out-Null
Set-Content -Path $b64Out -Value $b64 -NoNewline -Encoding ASCII

Write-Host "=== 4 GitHub Secrets to configure in Repo Settings -> Actions Secrets ===" -ForegroundColor Cyan
Write-Host "1. ANDROID_KEYSTORE_BASE64   -> saved to local gitignored file: $b64Out (length: $($b64.Length) chars)"
Write-Host "2. ANDROID_KEYSTORE_PASSWORD -> $($props['storePassword'])"
Write-Host "3. ANDROID_KEY_ALIAS         -> $($props['keyAlias'])"
Write-Host "4. ANDROID_KEY_PASSWORD      -> $($props['keyPassword'])"
