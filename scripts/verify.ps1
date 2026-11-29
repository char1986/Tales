param(
    [switch]$PipelineOnly,
    [switch]$AndroidOnly,
    [switch]$Release,
    [switch]$Detail
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot

function Invoke-PipelineChecks {
    Write-Host "[Tales] === Pipeline Verification ===" -ForegroundColor Cyan
    $venvPython = Join-Path $repoRoot ".venv\Scripts\python.exe"
    if (-not (Test-Path $venvPython)) {
        throw "Python venv not found at $venvPython. Run M0 setup first."
    }

    $pytestArgs = @("-m", "pytest", (Join-Path $repoRoot "pipeline\tests"))
    if ($Detail) {
        $pytestArgs += "-v"
    } else {
        $pytestArgs += "-q"
    }

    $env:PYTHONPATH = Join-Path $repoRoot "pipeline\src"
    & $venvPython @pytestArgs
    if ($LASTEXITCODE -ne 0) {
        throw "Pipeline pytest failed with exit code $LASTEXITCODE"
    }
    Write-Host "[Tales] Pipeline pytest PASS" -ForegroundColor Green
}

function Invoke-AndroidChecks {
    $androidDir = Join-Path $repoRoot "android_app"
    $gradlew = Join-Path $androidDir "gradlew.bat"
    if (-not (Test-Path $gradlew)) {
        Write-Host "[Tales] Android project not initialized yet (expected before M3) -> SKIP" -ForegroundColor Yellow
        return
    }

    Write-Host "[Tales] === Android Verification ===" -ForegroundColor Cyan
    $jdk = $env:JAVA_HOME
    if (-not $jdk -or -not (Test-Path "$jdk\bin\java.exe")) {
        $candidates = @(
            Get-ChildItem 'C:\Program Files\Eclipse Adoptium\jdk-17*' -Directory -ErrorAction SilentlyContinue
            Get-ChildItem 'C:\Program Files\Microsoft\jdk-17*' -Directory -ErrorAction SilentlyContinue
        ) | Sort-Object Name -Descending
        if ($candidates.Count -eq 0) { throw "JDK 17 not found." }
        $jdk = $candidates[0].FullName
    }
    $sdk = if ($env:ANDROID_HOME -and (Test-Path $env:ANDROID_HOME)) { $env:ANDROID_HOME } else { 'C:\Android\Sdk' }
    if (-not (Test-Path $sdk)) { throw "Android SDK not found at $sdk" }

    $env:JAVA_HOME = $jdk
    $env:ANDROID_HOME = $sdk
    $env:ANDROID_SDK_ROOT = $sdk
    $env:PATH = "$jdk\bin;$sdk\platform-tools;$env:PATH"

    Push-Location $androidDir
    try {
        $tasks = @("testDebugUnitTest")
        $tasks += if ($Release) { "assembleRelease" } else { "assembleDebug" }
        $gradleArgs = $tasks + @("--no-daemon")
        if (-not $Detail) { $gradleArgs += "--console=plain" }

        & $gradlew @gradleArgs
        if ($LASTEXITCODE -ne 0) {
            throw "Gradle build failed with exit code $LASTEXITCODE"
        }

        $apkRel = if ($Release) { "app\build\outputs\apk\release\app-release.apk" } else { "app\build\outputs\apk\debug\app-debug.apk" }
        $apkSrc = Join-Path $androidDir $apkRel
        if (Test-Path $apkSrc) {
            $distDir = Join-Path $repoRoot "dist"
            New-Item -ItemType Directory -Force -Path $distDir | Out-Null
            $apkName = if ($Release) { "Tales-release.apk" } else { "Tales-debug.apk" }
            $apkDst = Join-Path $distDir $apkName
            Copy-Item -Path $apkSrc -Destination $apkDst -Force
            $sizeMb = [Math]::Round((Get-Item $apkDst).Length / 1MB, 2)
            Write-Host "[Tales] Exported APK -> $apkDst ($sizeMb MB)" -ForegroundColor Green
        }
        Write-Host "[Tales] Android Gradle PASS" -ForegroundColor Green
    } finally {
        Pop-Location
    }
}

if (-not $AndroidOnly) {
    Invoke-PipelineChecks
}
if (-not $PipelineOnly) {
    Invoke-AndroidChecks
}
Write-Host "[Tales] ALL VERIFICATIONS PASSED" -ForegroundColor Green
