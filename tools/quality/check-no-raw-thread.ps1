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
$roots = @()
foreach ($m in $modules) {
    foreach ($srcDir in @("$m/src/main/java", "$m/src/main/kotlin")) {
        if (Test-Path $srcDir) { $roots += $srcDir }
    }
}
if ($roots.Count -eq 0) { Write-Host "check-no-raw-thread: no source roots, skipping"; exit 0 }

$rawThreadPattern = '\b(Thread|HandlerThread)\s*\('
$executorPattern = '\bExecutors\.new(Single|Fixed|Cached)ThreadExecutor\b'
$hits = @()
$executorWarnings = @()
$cwd = (Get-Location).Path

foreach ($root in $roots) {
    Get-ChildItem -Recurse -File $root -Include *.kt, *.java | ForEach-Object {
        $file = $_
        $rel = $file.FullName
        if ($rel.StartsWith($cwd)) { $rel = $rel.Substring($cwd.Length).TrimStart('\','/') }
        Select-String -Path $file.FullName -Pattern $rawThreadPattern | ForEach-Object {
            $hits += "${rel}:$($_.LineNumber): $($_.Line.Trim())"
        }
        Select-String -Path $file.FullName -Pattern $executorPattern | ForEach-Object {
            $executorWarnings += "${rel}:$($_.LineNumber): $($_.Line.Trim())"
        }
    }
}

if ($executorWarnings.Count -gt 0) {
    Write-Host "WARN: ad-hoc Executors.new*ThreadExecutor usage found (non-blocking):"
    $executorWarnings | ForEach-Object { Write-Host "  $_" }
}
if ($hits.Count -gt 0) {
    Write-Host "FAIL: raw Thread/HandlerThread usage found:"
    $hits | ForEach-Object { Write-Host $_ }
    exit 1
}
Write-Host "OK: no raw Thread/HandlerThread in scanned main sources ($($roots.Count) roots)"
