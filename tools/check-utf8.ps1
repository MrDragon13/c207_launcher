$ErrorActionPreference = 'Stop'
$paths = @('app/src/main/java','app/src/main/res/values','app/src/test/java','docs/superpowers/specs','docs/superpowers/plans')
$bad = @()
foreach ($p in $paths) {
  if (!(Test-Path $p)) { continue }
  Get-ChildItem -Recurse -File $p -Include *.kt,*.xml,*.md | ForEach-Object {
    $bytes = [IO.File]::ReadAllBytes($_.FullName)
    if ($bytes.Length -ge 3 -and $bytes[0] -eq 0xEF -and $bytes[1] -eq 0xBB -and $bytes[2] -eq 0xBF) { $bad += "BOM: $($_.FullName)"; return }
    $utf8 = [Text.UTF8Encoding]::new($false, $true)
    try { $text = $utf8.GetString($bytes) } catch { $bad += "INVALID_UTF8: $($_.FullName)"; return }
    if ($text.Contains([char]0xFFFD)) { $bad += "REPLACEMENT_CHAR: $($_.FullName)" }
  }
}
if ($bad.Count -gt 0) { $bad | ForEach-Object { Write-Error $_ }; exit 1 }
Write-Host "UTF-8 OK"
