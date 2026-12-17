param(
    [string]$Apk = "app/build/outputs/apk/debug/app-debug.apk",
    [string]$Package = "se.farmfield.weightline.public",
    [string]$Label = "Weight Line Public",
    [string]$ExpectedSignerSha256 = ""
)
$ErrorActionPreference = 'Stop'
$isWindowsHost = ($env:OS -eq 'Windows_NT')
$repoRoot = Split-Path $PSScriptRoot -Parent
$apkPath = if ([IO.Path]::IsPathRooted($Apk)) { $Apk } else { Join-Path $repoRoot $Apk }
$apkPath = (Resolve-Path -LiteralPath $apkPath).Path

$config = Get-Content -LiteralPath (Join-Path $repoRoot 'app/build.gradle.kts') -Raw
$versionName = [regex]::Match($config, 'versionName\s*=\s*"([^"]+)"').Groups[1].Value
$versionCode = [regex]::Match($config, 'versionCode\s*=\s*(\d+)').Groups[1].Value
$applicationId = [regex]::Match($config, 'applicationId\s*=\s*"([^"]+)"').Groups[1].Value
if ($applicationId -ne $Package) { throw "Gradle applicationId '$applicationId' does not match expected public package '$Package'." }
if ([string]::IsNullOrWhiteSpace($versionName) -or [string]::IsNullOrWhiteSpace($versionCode)) { throw 'Could not read versionName/versionCode from app/build.gradle.kts.' }

function Find-SdkRoot {
    if ($env:ANDROID_SDK_ROOT) { return $env:ANDROID_SDK_ROOT }
    if ($env:ANDROID_HOME) { return $env:ANDROID_HOME }
    $local = Join-Path $repoRoot 'local.properties'
    if (Test-Path -LiteralPath $local) {
        $match = [regex]::Match((Get-Content -LiteralPath $local -Raw), 'sdk\.dir\s*=\s*(.+)')
        if ($match.Success) { return $match.Groups[1].Value.Trim().Replace('\:', ':').Replace('\\', '\') }
    }
    if ($isWindowsHost) {
        if ($env:LOCALAPPDATA) { return (Join-Path $env:LOCALAPPDATA 'Android/Sdk') }
    } else {
        if ($env:HOME) { return (Join-Path $env:HOME 'Android/Sdk') }
    }
    throw 'Android SDK not found. Set ANDROID_SDK_ROOT or ANDROID_HOME.'
}
$sdkRoot = Find-SdkRoot
$buildToolsRoot = Join-Path $sdkRoot 'build-tools'
if (!(Test-Path -LiteralPath $buildToolsRoot)) { throw "Android build-tools not found under $sdkRoot." }
$preferredBuildTools = Join-Path $buildToolsRoot '35.0.0'
$buildTools = if (Test-Path -LiteralPath $preferredBuildTools) {
    Get-Item -LiteralPath $preferredBuildTools
} else {
    Get-ChildItem -LiteralPath $buildToolsRoot -Directory | Sort-Object { [version]$_.Name } -Descending | Select-Object -First 1
}
if (!$buildTools) { throw 'Android build tools not found.' }

function Resolve-Tool([string]$base) {
    $names = if ($isWindowsHost) { @("$base.exe", "$base.bat", $base) } else { @($base, "$base.bat", "$base.exe") }
    foreach ($name in $names) {
        $candidate = Join-Path $buildTools.FullName $name
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    return $null
}
$aapt = Resolve-Tool 'aapt'
if (!$aapt) { $aapt = Resolve-Tool 'aapt2' }
if (!$aapt) { throw 'aapt/aapt2 was not found in the Android build tools.' }
$apksigner = Resolve-Tool 'apksigner'
if (!$apksigner) { throw 'apksigner was not found in the Android build tools.' }

$badgingOutput = & $aapt dump badging $apkPath 2>&1
if ($LASTEXITCODE -ne 0) { throw "aapt could not read the APK: $($badgingOutput -join ' ')" }
$badging = ($badgingOutput | ForEach-Object { "$_" }) -join "`n"
$identityPattern = "package: name='$([regex]::Escape($Package))' versionCode='$versionCode' versionName='$([regex]::Escape($versionName))'"
if ($badging -notmatch $identityPattern) { throw "APK identity or version does not match the project. Expected: package: name='$Package' versionCode='$versionCode' versionName='$versionName'" }
$labelPattern = "application-label:'$([regex]::Escape($Label))'"
if ($badging -notmatch $labelPattern) { throw "Unexpected APK label. Expected: application-label:'$Label'" }
if ($badging -notmatch "sdkVersion:'34'") { throw 'Unexpected minimum Android SDK (expected 34 / Android 14).' }
if ($badging -notmatch "targetSdkVersion:'35'") { throw 'Unexpected target Android SDK (expected 35).' }

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead($apkPath)
$expectedAbis = @('arm64-v8a', 'armeabi-v7a', 'x86', 'x86_64')
$allowedNativeLibraries = @('libandroidx.graphics.path.so', 'libdatastore_shared_counter.so')
$nativeByLibrary = @{}
try {
    foreach ($entry in @('AndroidManifest.xml', 'classes.dex', 'resources.arsc')) {
        if (!$zip.GetEntry($entry)) { throw "Missing APK entry: $entry" }
    }
    $nativeEntries = @($zip.Entries | Where-Object { $_.FullName -match '^lib/' } | ForEach-Object { $_.FullName })
    foreach ($entry in $nativeEntries) {
        $match = [regex]::Match($entry, '^lib/([^/]+)/([^/]+)$')
        if (!$match.Success) { throw "Unexpected native entry layout: $entry" }
        $abi = $match.Groups[1].Value
        $library = $match.Groups[2].Value
        if ($library -notin $allowedNativeLibraries) { throw "Unexpected native library in APK: $entry" }
        if (!$nativeByLibrary.ContainsKey($library)) {
            $nativeByLibrary[$library] = New-Object System.Collections.Generic.List[string]
        }
        $nativeByLibrary[$library].Add($abi)
    }
    foreach ($library in $nativeByLibrary.Keys) {
        $abis = @($nativeByLibrary[$library] | Sort-Object -Unique)
        $missing = @($expectedAbis | Where-Object { $_ -notin $abis })
        if ($missing.Count -gt 0) { throw "APK is not universal: $library is missing ABIs $($missing -join ', ')." }
        $unexpected = @($abis | Where-Object { $_ -notin $expectedAbis })
        if ($unexpected.Count -gt 0) { throw "APK contains unexpected ABIs for ${library}: $($unexpected -join ', ')." }
    }
    $nativeAbis = @($nativeByLibrary.Keys | ForEach-Object { $nativeByLibrary[$_] } | Sort-Object -Unique)
    $nativeLibraries = @($nativeByLibrary.Keys | Sort-Object)
} finally { $zip.Dispose() }

$signatureOutput = & $apksigner verify --verbose --print-certs $apkPath 2>&1
if ($LASTEXITCODE -ne 0) { throw "APK signature verification failed: $($signatureOutput -join ' ')" }
$signatureLines = @($signatureOutput | ForEach-Object { "$_" })
$signature = $signatureLines -join "`n"
if ($signature -notmatch 'Verifies') { throw 'apksigner did not confirm the signature.' }
$signerSha256 = ''
foreach ($line in $signatureLines) {
    if ($line -match '(?i)certificate.*sha[-\s]?256.*digest') {
        $parts = $line -split ':', 2
        if ($parts.Count -eq 2) {
            $hex = ($parts[1] -replace '[^0-9a-fA-F]', '')
            if ($hex.Length -eq 64) {
                $signerSha256 = $hex.ToLowerInvariant()
                break
            }
        }
    }
}
if (!$signerSha256) {
    $fallback = [regex]::Match($signature, '(?im)^\s*Signer\s*#1\s+certificate\s+SHA[-\s]?256\s+digest\s*:\s*([0-9a-fA-F:]+)')
    if ($fallback.Success) { $signerSha256 = ($fallback.Groups[1].Value -replace ':', '').ToLowerInvariant() }
}
if (![string]::IsNullOrWhiteSpace($ExpectedSignerSha256) -and $signerSha256 -ne $ExpectedSignerSha256.Trim().ToLowerInvariant()) {
    throw "APK signer certificate '$signerSha256' does not match expected permanent signer '$ExpectedSignerSha256'. apksigner output: $signature"
}

[PSCustomObject]@{
    Package = $Package
    Label = $Label
    Version = $versionName
    VersionCode = [int]$versionCode
    MinSdk = 34
    TargetSdk = 35
    Universal = $true
    NativeCode = [string[]]$nativeAbis
    NativeLibraries = [string[]]$nativeLibraries
    Bytes = (Get-Item -LiteralPath $apkPath).Length
    SHA256 = (Get-FileHash -LiteralPath $apkPath -Algorithm SHA256).Hash.ToLowerInvariant()
    SignatureVerified = $true
    SignerSha256 = $signerSha256
} | ConvertTo-Json
