# APK verification: permissions, launch entry, targetSdk, 16KB alignment, SQLCipher/OCR native libs.
# Usage: powershell.exe -NoProfile -ExecutionPolicy Bypass -File scripts\verify-apk.ps1 -Apk <path>
param(
    [Parameter(Mandatory = $true)][string]$Apk
)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$workspace = Split-Path -Parent $root
$probe = Join-Path $workspace 'ledger-capture-probe'
$sdk = Join-Path $probe '.android-sdk'
$aapt = Join-Path $sdk 'build-tools\35.0.0\aapt2.exe'
$zipalign = Join-Path $sdk 'build-tools\35.0.0\zipalign.exe'
$dist = Join-Path $root 'dist'
New-Item -ItemType Directory -Force -Path $dist | Out-Null
$log = Join-Path $dist 'verification.txt'
$failures = New-Object System.Collections.Generic.List[string]
$logLines = New-Object System.Collections.Generic.List[string]

if (!(Test-Path $Apk)) { throw "APK not found: $Apk" }
if (!(Test-Path $aapt)) { throw "aapt2 not found: $aapt" }

$badging = (& $aapt dump badging $Apk 2>&1) -join "`n"
$permissions = (& $aapt dump permissions $Apk 2>&1) -join "`n"
$logLines.Add("APK: $Apk")
$logLines.Add("SHA256: $((Get-FileHash $Apk -Algorithm SHA256).Hash)")
$logLines.Add("--- badging ---")
$logLines.Add($badging)
$logLines.Add("--- permissions ---")
$logLines.Add($permissions)

if ($badging -notmatch "package: name='io\.github\.localledger'") {
    $failures.Add("package is not io.github.localledger")
}
if ($badging -notmatch "targetSdkVersion:'35'") {
    $failures.Add("targetSdk is not 35")
}
if ($badging -notmatch "launchable-activity: name='io\.github\.localledger\.ui\.MainActivity'") {
    $failures.Add("missing launchable MainActivity")
}
foreach ($permission in @('android.permission.INTERNET', 'android.permission.ACCESS_NETWORK_STATE',
        'android.permission.RECEIVE_SMS', 'android.permission.RECEIVE_SENSITIVE_NOTIFICATIONS')) {
    if ($permissions -match [regex]::Escape($permission)) {
        $failures.Add("forbidden permission: $permission")
    }
}

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($Apk)
try {
    $names = @($zip.Entries | ForEach-Object { $_.FullName })
    if (-not ($names -match '^lib/arm64-v8a/libsqlcipher\.so$')) {
        $failures.Add("missing libsqlcipher.so (arm64-v8a)")
    }
    if (-not ($names -match '^lib/arm64-v8a/libtesseract\.so$')) {
        $failures.Add("missing libtesseract.so (arm64-v8a)")
    }
    if (-not ($names -match 'assets/tessdata/chi_sim\.traineddata$')) {
        $failures.Add("missing chi_sim.traineddata")
    }
} finally {
    $zip.Dispose()
}

& $zipalign -c -P 16 -v 4 $Apk | Out-Null
if ($LASTEXITCODE -ne 0) {
    $failures.Add("zipalign 16KB check failed")
}

$utf8 = New-Object System.Text.UTF8Encoding($false)
if ($failures.Count -gt 0) {
    $logLines.Add("--- FAILURES ---")
    foreach ($failure in $failures) { $logLines.Add($failure) }
    [System.IO.File]::WriteAllText($log, ($logLines -join [Environment]::NewLine) + [Environment]::NewLine, $utf8)
    Get-Content $log | Write-Host
    exit 1
}

$logLines.Add("RESULT: PASS (permissions/launcher/targetSdk/16KB/SQLCipher/OCR assets)")
[System.IO.File]::WriteAllText($log, ($logLines -join [Environment]::NewLine) + [Environment]::NewLine, $utf8)
Get-Content $log -Encoding UTF8 | Write-Host
exit 0
