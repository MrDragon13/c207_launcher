$ErrorActionPreference = 'Stop'

$required = @(
    'core-domain',
    'core-ui',
    'feature-cockpit',
    'feature-vehicle',
    'feature-media',
    'feature-journal',
    'infra-can',
    'infra-windowing',
    'infra-system',
    'infra-storage'
)

$missing = @()
foreach ($m in $required) {
    $dir = Join-Path '.' $m
    $build = Join-Path $dir 'build.gradle.kts'
    if (!(Test-Path $dir)) {
        $missing += "missing directory: $m"
    } elseif (!(Test-Path $build)) {
        $missing += "missing build file: $m/build.gradle.kts"
    }
}

$settingsPath = 'settings.gradle.kts'
if (!(Test-Path $settingsPath)) {
    $missing += "missing settings.gradle.kts"
} else {
    $settings = Get-Content -Raw $settingsPath
    foreach ($m in $required) {
        $needle = '":' + $m + '"'
        if ($settings -notlike "*$needle*") {
            $missing += "settings.gradle.kts missing include: $needle"
        }
    }
}

$architecturePath = 'docs/ARCHITECTURE.md'
if (!(Test-Path $architecturePath)) {
    $missing += "missing docs/ARCHITECTURE.md"
} else {
    $architecture = Get-Content -Raw $architecturePath
    foreach ($m in $required) {
        if ($architecture -notmatch [regex]::Escape($m)) {
            $missing += "docs/ARCHITECTURE.md missing module name: $m"
        }
    }
}

$releaseChecklistPath = 'docs/RELEASE_CHECKLIST.md'
if (!(Test-Path $releaseChecklistPath)) {
    $missing += "missing docs/RELEASE_CHECKLIST.md"
}

if ($missing.Count -gt 0) {
    Write-Host "FAIL: module skeleton check failed:"
    $missing | ForEach-Object { Write-Host " - $_" }
    exit 1
}

Write-Host "OK: all required modules present and included"
