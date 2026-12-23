# Stage 1 build script (Windows PowerShell 5.1).
# Usage: powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts\build.ps1
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$workspace = Split-Path -Parent $root
$probe = Join-Path $workspace 'ledger-capture-probe'

$jdk = Join-Path $probe '.toolchain\jdk'
$sdk = Join-Path $probe '.android-sdk'
$gradleHome = Join-Path $probe '.gradle-home'
$androidHome = Join-Path $probe '.android-home'
$tmp = Join-Path $probe '.tmp'
$userHome = Join-Path $probe '.user-home'

if (!(Test-Path (Join-Path $jdk 'bin\java.exe'))) { throw "JDK not found: $jdk" }
if (!(Test-Path (Join-Path $sdk 'platforms\android-35\android.jar'))) { throw "Android SDK 35 not found: $sdk" }

$env:JAVA_HOME = $jdk
$env:ANDROID_HOME = $sdk
$env:ANDROID_SDK_ROOT = $sdk
$env:GRADLE_USER_HOME = $gradleHome
$env:ANDROID_USER_HOME = $androidHome
$env:JAVA_TOOL_OPTIONS = "-Djava.io.tmpdir=$tmp -Duser.home=$userHome"
Remove-Item Env:\ANDROID_PREFS_ROOT -ErrorAction SilentlyContinue
New-Item -ItemType Directory -Force -Path $tmp, $userHome, $gradleHome, $androidHome | Out-Null

$gradle = Join-Path $probe '.toolchain\gradle\bin\gradle.bat'
Push-Location $root
try {
    & $gradle --no-daemon :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
    if ($LASTEXITCODE -ne 0) { throw "Gradle build failed with exit code $LASTEXITCODE" }
} finally {
    Pop-Location
}

$apkDir = Join-Path $root 'app\build\outputs\apk\debug'
$standard = Join-Path $apkDir 'app-debug.apk'
if (!(Test-Path $standard)) { throw "Build output not found: $standard" }

$dist = Join-Path $root 'dist'
New-Item -ItemType Directory -Force -Path $dist | Out-Null
$buildGradle = Get-Content (Join-Path $root 'app\build.gradle') -Raw
$versionName = [regex]::Match($buildGradle, "versionName\s+'([^']+)'").Groups[1].Value
if ([string]::IsNullOrWhiteSpace($versionName)) { throw "versionName not found in app/build.gradle" }
$standardOut = Join-Path $dist "ledger-local-$versionName-standard-debug.apk"
Copy-Item $standard $standardOut -Force

& (Join-Path $PSScriptRoot 'verify-apk.ps1') -Apk $standardOut
if ($LASTEXITCODE -ne 0) { throw "APK verification failed" }

Write-Host ""
Write-Host "Build complete: $standardOut"
Write-Host "Verification: $(Join-Path $dist 'verification.txt')"
