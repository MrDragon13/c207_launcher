$ErrorActionPreference = 'Stop'
$roots = @(
    "app/src/main/java/com/c207/drive/windowing",
    "app/src/main/java/com/c207/drive/vehicle",
    "app/src/main/java/com/c207/drive/journal",
    "infra-windowing/src/main/java",
    "feature-vehicle/src/main/java",
    "feature-journal/src/main/java",
    "infra-can/src/main/java"
) | Where-Object { Test-Path $_ }
if ($roots.Count -eq 0) { Write-Host "check-no-double-bang: no target roots found, skipping"; exit 0 }
$hits = @()
$rg = Get-Command rg -ErrorAction SilentlyContinue
if ($rg) {
    foreach ($root in $roots) {
        $rgOut = & rg -n --glob "*.kt" -F "!!" $root 2>$null
        if ($LASTEXITCODE -eq 0 -and $rgOut) { $hits += @($rgOut) }
    }
} else {
    foreach ($root in $roots) {
        Get-ChildItem -Recurse -File $root -Include *.kt | ForEach-Object {
            $file = $_
            $lineNo = 0
            foreach ($line in Get-Content -LiteralPath $file.FullName) {
                $lineNo++
                if ($line.Contains('!!')) {
                    $rel = $file.FullName
                    $cwd = (Get-Location).Path
                    if ($rel.StartsWith($cwd)) { $rel = $rel.Substring($cwd.Length).TrimStart('\','/') }
                    $hits += "${rel}:${lineNo}: $($line.Trim())"
                }
            }
        }
    }
}
if ($hits.Count -gt 0) {
    Write-Host "FAIL: double-bang (!!) found in critical packages:"
    $hits | ForEach-Object { Write-Host $_ }
    exit 1
}
Write-Host "OK: no double-bang in critical packages"
