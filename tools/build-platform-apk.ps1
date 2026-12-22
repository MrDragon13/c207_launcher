<#
.SYNOPSIS
Builds, aligns and platform-signs the C207 Drive debug APK.

.DESCRIPTION
Runs the offline Gradle build (optionally skipping unit tests), aligns the debug APK
with zipalign, signs it with the supplied AOSP platform key pair via apksigner and
verifies that the signer certificate matches the C207 head-unit platform certificate.

Keys and tools are never stored in the repository:
  -PlatformKeyDir / $env:C207_PLATFORM_KEY_DIR  directory with platform.pk8 and platform.x509.pem
  $env:C207_GRADLE                              optional path to gradle.bat (otherwise gradle from PATH)
  $env:JAVA_HOME                                JDK 17 used by Gradle and apksigner
  local.properties sdk.dir / $env:ANDROID_HOME  Android SDK root
  $env:C207_BUILD_TOOLS                         fallback build-tools dir when the SDK has none
#>
param(
    [Parameter(Mandatory = $true)][string]$OutFile,
    [string]$PlatformKeyDir = $env:C207_PLATFORM_KEY_DIR,
    [switch]$SkipTests
)

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

$ExpectedCertSha256 = 'c8a2e9bccf597c2fb6dc66bee293fc13f2fc47ec77bc6b2b0d52c11f51192ab8'

function Fail([string]$Message) {
    throw "build-platform-apk: $Message"
}

# Resolve a relative output path against the caller's current location before changing directories.
$outPath = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($OutFile)
$outDir = Split-Path -Parent $outPath
if ($outDir -and -not (Test-Path -LiteralPath $outDir -PathType Container)) {
    New-Item -ItemType Directory -Path $outDir -Force | Out-Null
}

$repoRoot = Split-Path -Parent $PSScriptRoot
if (-not (Test-Path -LiteralPath (Join-Path $repoRoot 'app\build.gradle.kts') -PathType Leaf)) {
    Fail "repository root not found at $repoRoot"
}

if ([string]::IsNullOrWhiteSpace($env:JAVA_HOME)) {
    Fail 'JAVA_HOME is not set. Set JAVA_HOME to a JDK 17 installation before running this script.'
}

# --- Platform keys -------------------------------------------------------------------------
if ([string]::IsNullOrWhiteSpace($PlatformKeyDir)) {
    Fail 'Platform key directory is not set. Pass -PlatformKeyDir <dir> or set C207_PLATFORM_KEY_DIR.'
}
$keyDir = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($PlatformKeyDir)
$keyFile = Join-Path $keyDir 'platform.pk8'
$certFile = Join-Path $keyDir 'platform.x509.pem'
if (-not (Test-Path -LiteralPath $keyFile -PathType Leaf)) {
    Fail "platform.pk8 not found in '$keyDir'. Pass -PlatformKeyDir or set C207_PLATFORM_KEY_DIR to a directory containing platform.pk8 and platform.x509.pem."
}
if (-not (Test-Path -LiteralPath $certFile -PathType Leaf)) {
    Fail "platform.x509.pem not found in '$keyDir'. Pass -PlatformKeyDir or set C207_PLATFORM_KEY_DIR to a directory containing platform.pk8 and platform.x509.pem."
}

# --- Android SDK and build-tools -----------------------------------------------------------
$sdkDir = $null
$localProperties = Join-Path $repoRoot 'local.properties'
if (Test-Path -LiteralPath $localProperties -PathType Leaf) {
    foreach ($line in (Get-Content -LiteralPath $localProperties -Encoding UTF8)) {
        $trimmed = $line.Trim()
        if ($trimmed.StartsWith('sdk.dir=')) {
            $value = $trimmed.Substring('sdk.dir='.Length).Trim()
            $value = $value.Replace('\\', '\').Replace('\:', ':')
            if (-not [string]::IsNullOrWhiteSpace($value)) { $sdkDir = $value }
            break
        }
    }
}
if ([string]::IsNullOrWhiteSpace($sdkDir) -and -not [string]::IsNullOrWhiteSpace($env:ANDROID_HOME)) {
    $sdkDir = $env:ANDROID_HOME
}

$buildToolsDir = $null
if (-not [string]::IsNullOrWhiteSpace($sdkDir)) {
    $btRoot = Join-Path $sdkDir 'build-tools'
    if (Test-Path -LiteralPath $btRoot -PathType Container) {
        $versionDirs = @()
        foreach ($dir in @(Get-ChildItem -LiteralPath $btRoot -Directory)) {
            $parsed = [version]'0.0'
            [void][version]::TryParse($dir.Name, [ref]$parsed)
            $versionDirs += [pscustomobject]@{ Dir = $dir.FullName; Version = $parsed; Name = $dir.Name }
        }
        foreach ($entry in @($versionDirs | Sort-Object -Property Version, Name -Descending)) {
            if ((Test-Path -LiteralPath (Join-Path $entry.Dir 'zipalign.exe') -PathType Leaf) -and
                (Test-Path -LiteralPath (Join-Path $entry.Dir 'apksigner.bat') -PathType Leaf)) {
                $buildToolsDir = $entry.Dir
                break
            }
        }
    }
}
if ([string]::IsNullOrWhiteSpace($buildToolsDir) -and -not [string]::IsNullOrWhiteSpace($env:C207_BUILD_TOOLS)) {
    $candidate = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($env:C207_BUILD_TOOLS)
    if ((Test-Path -LiteralPath (Join-Path $candidate 'zipalign.exe') -PathType Leaf) -and
        (Test-Path -LiteralPath (Join-Path $candidate 'apksigner.bat') -PathType Leaf)) {
        $buildToolsDir = $candidate
    } else {
        Fail "C207_BUILD_TOOLS ('$candidate') must contain zipalign.exe and apksigner.bat."
    }
}
if ([string]::IsNullOrWhiteSpace($buildToolsDir)) {
    Fail 'No Android build-tools with zipalign.exe and apksigner.bat found. Set sdk.dir in local.properties (or ANDROID_HOME), or set C207_BUILD_TOOLS.'
}
$zipalign = Join-Path $buildToolsDir 'zipalign.exe'
$apksigner = Join-Path $buildToolsDir 'apksigner.bat'

# --- Gradle --------------------------------------------------------------------------------
$gradle = $null
if (-not [string]::IsNullOrWhiteSpace($env:C207_GRADLE)) {
    $gradle = $ExecutionContext.SessionState.Path.GetUnresolvedProviderPathFromPSPath($env:C207_GRADLE)
    if (-not (Test-Path -LiteralPath $gradle -PathType Leaf)) {
        Fail "C207_GRADLE points to a missing file: $gradle"
    }
} else {
    foreach ($name in @('gradle.bat', 'gradle')) {
        $command = Get-Command $name -ErrorAction SilentlyContinue
        if ($null -ne $command) { $gradle = $command.Source; break }
    }
}
if ([string]::IsNullOrWhiteSpace($gradle)) {
    Fail 'Gradle not found. Set C207_GRADLE to gradle.bat or add gradle to PATH.'
}

Write-Host "Repo root:      $repoRoot"
Write-Host "Gradle:         $gradle"
Write-Host "Build-tools:    $buildToolsDir"
Write-Host "Platform keys:  $keyDir"
Write-Host "Output APK:     $outPath"

$sourceApk = Join-Path $repoRoot 'app\build\outputs\apk\debug\app-debug.apk'
$alignedApk = Join-Path ([System.IO.Path]::GetTempPath()) ("c207-aligned-" + [guid]::NewGuid().ToString('N') + '.apk')

Push-Location -LiteralPath $repoRoot
try {
    # --- Build and unit tests --------------------------------------------------------------
    if ($SkipTests) {
        Write-Host 'Running: gradle --offline assembleDebug'
        & $gradle --offline assembleDebug
    } else {
        Write-Host 'Running: gradle --offline clean testDebugUnitTest assembleDebug'
        & $gradle --offline clean testDebugUnitTest assembleDebug
    }
    if ($LASTEXITCODE -ne 0) {
        Fail "Gradle build failed with exit code $LASTEXITCODE."
    }
    if (-not (Test-Path -LiteralPath $sourceApk -PathType Leaf)) {
        Fail "Debug APK not found at $sourceApk after Gradle build."
    }

    # --- Align -----------------------------------------------------------------------------
    Write-Host "Aligning: zipalign -p -f 4 $sourceApk $alignedApk"
    & $zipalign -p -f 4 $sourceApk $alignedApk
    if ($LASTEXITCODE -ne 0) {
        Fail "zipalign failed with exit code $LASTEXITCODE."
    }

    # --- Sign ------------------------------------------------------------------------------
    if (Test-Path -LiteralPath $outPath -PathType Leaf) { Remove-Item -LiteralPath $outPath -Force }
    Write-Host "Signing with platform key: $keyFile"
    & $apksigner sign --key $keyFile --cert $certFile --out $outPath $alignedApk
    if ($LASTEXITCODE -ne 0) {
        Fail "apksigner sign failed with exit code $LASTEXITCODE."
    }
    if (-not (Test-Path -LiteralPath $outPath -PathType Leaf)) {
        Fail "Signed APK was not created at $outPath."
    }

    # --- Verify certificate ----------------------------------------------------------------
    $verifyOutput = @(& $apksigner verify --print-certs $outPath 2>&1 | ForEach-Object { $_.ToString() })
    if ($LASTEXITCODE -ne 0) {
        Fail ("apksigner verify failed with exit code {0}: {1}" -f $LASTEXITCODE, ($verifyOutput -join ' | '))
    }
    $certSha256 = $null
    foreach ($line in $verifyOutput) {
        if ($line -match 'Signer #1 certificate SHA-256 digest:\s*([0-9a-fA-F]{64})') {
            $certSha256 = $Matches[1].ToLowerInvariant()
            break
        }
    }
    if ($null -eq $certSha256) {
        Fail ("Could not parse signer certificate SHA-256 from apksigner output: {0}" -f ($verifyOutput -join ' | '))
    }
    if ($certSha256 -ne $ExpectedCertSha256) {
        Fail "Signer certificate SHA-256 mismatch: got $certSha256, expected $ExpectedCertSha256."
    }
} finally {
    Pop-Location
    if (Test-Path -LiteralPath $alignedApk -PathType Leaf) {
        Remove-Item -LiteralPath $alignedApk -Force -ErrorAction SilentlyContinue
    }
}

$fileInfo = Get-Item -LiteralPath $outPath
$apkSha256 = (Get-FileHash -LiteralPath $outPath -Algorithm SHA256).Hash.ToLowerInvariant()

Write-Host ''
Write-Host 'Platform APK ready.'
Write-Host "APK:            $outPath"
Write-Host "Size:           $($fileInfo.Length) bytes"
Write-Host "SHA-256:        $apkSha256"
Write-Host "Cert SHA-256:   $certSha256"
