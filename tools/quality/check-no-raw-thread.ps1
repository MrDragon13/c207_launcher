$ErrorActionPreference = 'Stop'
$root = "app/src/main/java"
if (!(Test-Path $root)) { Write-Host "check-no-raw-thread: no $root, skipping"; exit 0 }
$pattern = '\b(Thread|HandlerThread)\s*\('
$hits = @()
$rg = Get-Command rg -ErrorAction SilentlyContinue
if ($rg) {
    $rgOut = & rg -n --glob "*.kt" -e $pattern $root 2>$null
    if ($LASTEXITCODE -eq 0 -and $rgOut) { $hits = @($rgOut) }
} else {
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
if ($hits.Count -gt 0) {
    Write-Host "FAIL: raw Thread/HandlerThread usage found:"
    $hits | ForEach-Object { Write-Host $_ }
    exit 1
}
Write-Host "OK: no raw Thread/HandlerThread in $root"
