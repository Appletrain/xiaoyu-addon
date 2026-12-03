# One-off fix: flip the bow's handheld orientation by adding 180 degrees to the Y component of the
# four handheld display rotations, in ALL four model files (base + 3 pull stages).
#
# Why: the generator builds the bow with local +X = the OUTER side (dragon head, gem) and pulls the
# string toward local -X ("toward the shooter"). Vanilla's handheld display uses Y = -90 (first person) / 260
# (third person), which maps local +X to world +Z = toward the holder, so the model renders backwards
# (dragon head + gem facing the player, string facing away). +180 on Y reverses that.
#
# Y values:  260 -> 80   |   -280 -> -100   |   -90 -> 90   |   90 -> 270   (all +180 mod 360)
# ASCII only. Writes UTF-8 without BOM (same as the originals).
$dir = 'E:\yuanma\xiaoyu\src\main\resources\assets\xiaoyu\models\item'
$files = @('changhong_bow.json', 'changhong_bow_pulling_0.json', 'changhong_bow_pulling_1.json', 'changhong_bow_pulling_2.json')
$map = [ordered]@{
  'thirdperson_righthand' = @{ old = '260';  new = '80'   }
  'thirdperson_lefthand'  = @{ old = '-280'; new = '-100' }
  'firstperson_righthand' = @{ old = '-90';  new = '90'   }
  'firstperson_lefthand'  = @{ old = '90';   new = '270'  }
}
$utf8NoBom = New-Object System.Text.UTF8Encoding($false)

foreach ($f in $files) {
  $p = Join-Path $dir $f
  $t = Get-Content -LiteralPath $p -Raw
  $changed = 0
  foreach ($key in $map.Keys) {
    $old = $map[$key].old
    $new = $map[$key].new
    # match: "key": { "rotation": [ a, <old>, c ],
    $pattern = '("' + [regex]::Escape($key) + '"\s*:\s*\{\s*"rotation"\s*:\s*\[\s*-?[0-9.]+,\s*)' + [regex]::Escape($old) + '(\s*,)'
    $before = $t
    $t = [regex]::Replace($t, $pattern, ('${1}' + $new + '${2}'))
    if ($t -ne $before) { $changed++ } else { Write-Host "  !! no match for $key in $f" }
  }
  [IO.File]::WriteAllText($p, $t, $utf8NoBom)
  Write-Host ("{0}: replaced {1}/4 perspective rotations" -f $f, $changed)
}

# verify by re-reading the JSON
Write-Host ''
foreach ($f in $files) {
  $j = Get-Content -LiteralPath (Join-Path $dir $f) -Raw | ConvertFrom-Json
  Write-Host ("{0,-32} 1stR={1,4} 1stL={2,5} 3rdR={3,4} 3rdL={4,5}" -f `
    $f, $j.display.firstperson_righthand.rotation[1], $j.display.firstperson_lefthand.rotation[1], `
    $j.display.thirdperson_righthand.rotation[1], $j.display.thirdperson_lefthand.rotation[1])
}
