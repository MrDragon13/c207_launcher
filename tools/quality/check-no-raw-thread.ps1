$ErrorActionPreference = 'Stop'
$roots = @(
    "app/src/main/java",
    "core-domain/src/main/java",
    "core-ui/src/main/java",
    "feature-cockpit/src/main/java",
    "feature-vehicle/src/main/java",
    "feature-media/src/main/java",
    "feature-journal/src/main/java",
    "infra-can/src/main/java",
    "infra-windowing/src/main/java",
    "infra-system/src/main/java",
    "infra-storage/src/main/java"
) | Where-Object { Test-Path $_ }
if ($roots.Count -eq 0) { Write-Host "check-no-raw-thread: no source roots, skipping"; exit 0 }
$pattern = '\b(Thread|HandlerThread)\s*\('
$hits = @()
$rg = Get-Command rg -ErrorAction SilentlyContinue
if ($rg) {
    foreach ($root in $roots) {
        $rgOut = & rg -n --glob "*.kt" -e $pattern $root 2>$null
        if ($LASTEXITCODE -eq 0 -and $rgOut) { $hits = @($hits) + @($rgOut) }
    }
} else {
    foreach ($root in $roots) {
        Get-ChildItem -Recurse -File $root -Include *.kt | ForEach-Object {
            $file = $_
            Select-String -Path $file.FullName -Pattern $pattern | ForEach-Object {
                $rel = $file.FullName
                $cwd = (Get-Location).Path
                if ($rel.StartsWith($cwd)) { $rel = $rel.Substring($cwd.Length).TrimStart('\','/') }
                $hits += "${rel}:$($_.LineNumber): $($_.Line.Trim())"
            }
        }
    }
}
if ($hits.Count -gt 0) {
    Write-Host "FAIL: raw Thread/HandlerThread usage found:"
    $hits | ForEach-Object { Write-Host $_ }
    exit 1
}
Write-Host "OK: no raw Thread/HandlerThread in scanned main sources"
