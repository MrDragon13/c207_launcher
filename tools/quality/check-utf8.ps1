$ErrorActionPreference = 'Stop'
$modules = @(
    "app",
    "core-domain",
    "core-ui",
    "feature-cockpit",
    "feature-vehicle",
    "feature-media",
    "feature-journal",
    "infra-can",
    "infra-windowing",
    "infra-system",
    "infra-storage"
)
$files = @()
foreach ($m in $modules) {
    $valuesDir = "$m/src/main/res/values"
    if (Test-Path $valuesDir) {
        $files += Get-ChildItem -Recurse -File $valuesDir -Include *.xml
    }
    $layoutDir = "$m/src/main/res/layout"
    if (Test-Path $layoutDir) {
        $files += Get-ChildItem -Recurse -File $layoutDir -Include *.xml
    }
    foreach ($srcDir in @("$m/src/main/java", "$m/src/main/kotlin")) {
        if (Test-Path $srcDir) {
            $files += Get-ChildItem -Recurse -File $srcDir -Include *.kt, *.java
        }
    }
}
$bad = @()
$utf8Strict = [System.Text.UTF8Encoding]::new($false, $true)
$mojibakeEnDash = ([char]0x0442) + ([char]0x0410) + ([char]0x0423)
foreach ($file in $files) {
    $bytes = [System.IO.File]::ReadAllBytes($file.FullName)
    $rel = $file.FullName
    $cwd = (Get-Location).Path
    if ($rel.StartsWith($cwd)) { $rel = $rel.Substring($cwd.Length).TrimStart('\','/') }

    if ($bytes.Length -ge 3 -and $bytes[0] -eq 0xEF -and $bytes[1] -eq 0xBB -and $bytes[2] -eq 0xBF) {
        $bad += "${rel}:1: UTF8_BOM"
        continue
    }

    $text = $null
    try {
        $text = $utf8Strict.GetString($bytes)
    } catch {
        $bad += "${rel}:1: INVALID_UTF8"
        continue
    }

    $lineNo = 0
    foreach ($line in $text -split "`n") {
        $lineNo++
        if ($line.Contains([char]0xFFFD)) {
            $bad += "${rel}:${lineNo}: REPLACEMENT_CHAR"
            break
        }
        if ($line -match '\?{2,}(?!:)') {
            $bad += "${rel}:${lineNo}: COLLAPSED_QUESTION_MARKS"
            break
        }
        if ($line.Contains($mojibakeEnDash)) {
            $bad += "${rel}:${lineNo}: MOJIBAKE_EN_DASH"
            break
        }
    }
}
if ($bad.Count -gt 0) {
    Write-Host "FAIL: UTF-8/encoding issues found:"
    $bad | ForEach-Object { Write-Host $_ }
    exit 1
}
Write-Host "OK: UTF-8 clean ($($files.Count) files checked)"
