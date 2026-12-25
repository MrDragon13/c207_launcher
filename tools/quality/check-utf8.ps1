$ErrorActionPreference = 'Stop'
$files = @()
$strings = "app/src/main/res/values/strings.xml"
if (Test-Path $strings) { $files += Get-Item -LiteralPath $strings }
$javaRoot = "app/src/main/java"
if (Test-Path $javaRoot) {
    $files += Get-ChildItem -Recurse -File $javaRoot -Include *.kt
}
$bad = @()
$utf8Strict = [System.Text.UTF8Encoding]::new($false, $true)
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

    if ($text.Contains([char]0xFFFD)) {
        $lineNo = 0
        foreach ($line in $text -split "`n") {
            $lineNo++
            if ($line.Contains([char]0xFFFD)) {
                $bad += "${rel}:${lineNo}: REPLACEMENT_CHAR"
                break
            }
        }
    }
}
if ($bad.Count -gt 0) {
    Write-Host "FAIL: UTF-8/encoding issues found:"
    $bad | ForEach-Object { Write-Host $_ }
    exit 1
}
Write-Host "OK: UTF-8 clean ($($files.Count) files checked)"
