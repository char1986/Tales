param(
    [switch]$PushSampleBook,
    [string]$DeviceSerial = ""
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$adb = if ($env:ANDROID_HOME -and (Test-Path "$env:ANDROID_HOME\platform-tools\adb.exe")) {
    "$env:ANDROID_HOME\platform-tools\adb.exe"
} else {
    "C:\Android\Sdk\platform-tools\adb.exe"
}
if (-not (Test-Path $adb)) { throw "adb.exe not found at $adb" }

$adbArgs = @()
if ($DeviceSerial) { $adbArgs += @("-s", $DeviceSerial) }

$apk = Join-Path $repoRoot "dist\Tales-debug.apk"
if (-not (Test-Path $apk)) {
    throw "APK not found at $apk. Run 'pwsh ./scripts/verify.ps1 -AndroidOnly' first."
}

Write-Host "[Tales] Installing $apk ..." -ForegroundColor Cyan
& $adb @adbArgs install -r $apk
if ($LASTEXITCODE -ne 0) { throw "adb install failed ($LASTEXITCODE)" }

if ($PushSampleBook) {
    $sampleBook = Join-Path $repoRoot "output_books\Books\xiyouji"
    if (-not (Test-Path $sampleBook)) {
        throw "Sample book not found at $sampleBook"
    }
    Write-Host "[Tales] Pushing xiyouji book bundle to /sdcard/Books/xiyouji ..." -ForegroundColor Cyan
    & $adb @adbArgs shell mkdir -p /sdcard/Books
    & $adb @adbArgs push $sampleBook /sdcard/Books/
    if ($LASTEXITCODE -ne 0) { throw "adb push failed ($LASTEXITCODE)" }
    Write-Host "[Tales] Pushed! Open Tales App -> tap Folder icon -> choose Books/ folder." -ForegroundColor Green
}

Write-Host "[Tales] Launching Tales App..." -ForegroundColor Cyan
& $adb @adbArgs shell am start -n com.family.tales/.MainActivity
Write-Host "[Tales] DEPLOY DONE" -ForegroundColor Green
