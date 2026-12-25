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
if ($roots.Count -eq 0) { Write-Host "check-no-double-bang: no target roots found, skipping"; exit 0 }

$hits = @()
$cwd = (Get-Location).Path
foreach ($root in $roots) {
    Get-ChildItem -Recurse -File $root -Include *.kt, *.java | ForEach-Object {
        $file = $_
        $lineNo = 0
        foreach ($line in Get-Content -LiteralPath $file.FullName) {
            $lineNo++
            if ($line.Contains('!!')) {
                $rel = $file.FullName
                if ($rel.StartsWith($cwd)) { $rel = $rel.Substring($cwd.Length).TrimStart('\','/') }
                $hits += "${rel}:${lineNo}: $($line.Trim())"
            }
        }
    }
}
if ($hits.Count -gt 0) {
    Write-Host "FAIL: double-bang (!!) found in main sources:"
    $hits | ForEach-Object { Write-Host $_ }
    exit 1
}
Write-Host "OK: no double-bang in main sources ($($roots.Count) roots)"
