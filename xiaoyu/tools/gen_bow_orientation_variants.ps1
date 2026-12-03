# Generate the SIX bow-orientation model variants + rewire the base model's overrides.
#
# WHY: the ported model reads as "held backwards" to the author, and offline math cannot settle which
# flip is right - only their eyes can. So we ship the candidates and switch between them AT RUNTIME with a
# client-side item property predicate: MC re-evaluates override predicates every frame (that is exactly how
# vanilla swaps its own bow's pulling states), so `/xiaoyu bow 0..5` switches live, with no restart.
#
# The first four poses flip ALL eight perspectives together. Poses 4 and 5 exist because the author reported
# the INVENTORY and the INHAND/THIRD-PERSON views separately ("others see it reversed while it is held"),
# which means the two groups may need DIFFERENT flips - a single global flip cannot express that.
#   group "handheld" = firstperson_righthand / firstperson_lefthand / thirdperson_righthand / thirdperson_lefthand
#   group "flat"     = gui / ground / head / fixed
#
# Baseline: the base model already carries a Y+180 flip on ALL EIGHT perspectives (pose 1 - it was baked in
# as the default), so v0 is derived by subtracting 180 from the Y component of every perspective. The
# printed v0 must show the original vanilla values (firstperson_righthand `[0,-90,25]`) - that is the check
# that the baseline is what we think it is.
#
# ASCII only. Explicit UTF-8 reads/writes (Get-Content -Raw is ANSI on PS 5.1 and corrupts CJK fields).
# NOTE ON STYLE: rotations are kept in three named scalars (never arrays) - PS array unrolling plus the
# `[double]$x.y[0]` parse (which binds as `([double]$x.y)[0]`) has bitten this project three times.
$ErrorActionPreference = 'Stop'
$dir = 'E:\yuanma\xiaoyu\src\main\resources\assets\xiaoyu\models\item'
$utf8 = New-Object System.Text.UTF8Encoding($false)
$inv = [Globalization.CultureInfo]::InvariantCulture

$states = [ordered]@{
  '' = 'changhong_bow.json'
  '_pulling_0' = 'changhong_bow_pulling_0.json'
  '_pulling_1' = 'changhong_bow_pulling_1.json'
  '_pulling_2' = 'changhong_bow_pulling_2.json'
}
$perspectives = @('thirdperson_lefthand', 'thirdperson_righthand', 'firstperson_lefthand',
                  'firstperson_righthand', 'head', 'gui', 'ground', 'fixed')
$handheld = @('firstperson_righthand', 'firstperson_lefthand', 'thirdperson_righthand', 'thirdperson_lefthand')

# pose table: axis to add 180 on, per group ('' = leave that group at the original values)
$poses = @(
  [pscustomobject]@{ n = 0; hand = '';  flat = '';  note = 'identity - original vanilla values everywhere' },
  [pscustomobject]@{ n = 1; hand = 'Y'; flat = 'Y'; note = 'Y+180 everywhere (baked-in default)' },
  [pscustomobject]@{ n = 2; hand = 'X'; flat = 'X'; note = 'X+180 everywhere (upside down)' },
  [pscustomobject]@{ n = 3; hand = 'Z'; flat = 'Z'; note = 'Z+180 everywhere (mirror + upside down)' },
  [pscustomobject]@{ n = 4; hand = '';  flat = 'Y'; note = 'inventory mirrored, HELD VIEW UNTOUCHED' },
  [pscustomobject]@{ n = 5; hand = 'Y'; flat = '';  note = 'held view mirrored, inventory untouched' }
)
$poseCount = @($poses).Count

function GetRotX($text, $key) {
  $pat = '"' + [regex]::Escape($key) + '"\s*:\s*\{[^}]*?"rotation"\s*:\s*\[\s*(-?[\d.]+)\s*,\s*(-?[\d.]+)\s*,\s*(-?[\d.]+)\s*\]'
  $m = [regex]::Match($text, $pat)
  if (-not $m.Success) { return $null }
  return [pscustomobject]@{
    x = [double]::Parse($m.Groups[1].Value, $inv)
    y = [double]::Parse($m.Groups[2].Value, $inv)
    z = [double]::Parse($m.Groups[3].Value, $inv)
  }
}

function SetRotX($text, $key, $nx, $ny, $nz) {
  $pat = '("' + [regex]::Escape($key) + '"\s*:\s*\{[^}]*?"rotation"\s*:\s*\[\s*)(-?[\d.]+)(\s*,\s*)(-?[\d.]+)(\s*,\s*)(-?[\d.]+)(\s*\])'
  $repl = '${1}' + $nx + '${3}' + $ny + '${5}' + $nz + '${7}'
  return (New-Object regex($pat)).Replace($text, $repl, 1)
}

function Normalize180($v) {
  while ($v -le -180.0) { $v += 360.0 }
  while ($v -gt 180.0) { $v -= 360.0 }
  return $v
}

# ---- read the four current models (geometry source + current display) ----
$src = @{}
foreach ($k in $states.Keys) { $src[$k] = [IO.File]::ReadAllText((Join-Path $dir $states[$k]), [Text.Encoding]::UTF8) }
$baseText = [string]$src['']

# ---- v0 = the ORIGINAL display values, recovered from whatever the base model is currently baked to ----
# The bake changes over time (it was pose 1, then pose 4 = "held view flipped back"), so instead of
# hard-coding which perspectives were flipped we try both hypotheses and keep the one that reproduces the
# KNOWN vanilla-bow values. A wrong guess fails the sanity check loudly instead of silently generating a
# whole family of wrong variants.
function DeriveV0($text, $mode) {
  $map = @{}
  foreach ($p in $perspectives) {
    $t = GetRotX $text $p
    if ($null -eq $t) { throw "rotation not found for perspective $p" }
    $y = $t.y
    if ($mode -eq 'all' -or (($mode -eq 'flat') -and ($handheld -notcontains $p))) { $y = $y - 180.0 }
    $map[$p] = [pscustomobject]@{ x = $t.x; y = (Normalize180 $y); z = $t.z }
  }
  return $map
}
function V0LooksRight($map) {
  $fp = $map['firstperson_righthand']
  $gui = $map['gui']
  # ONLY X and Y are anchored: the flip that separates the two bake hypotheses is on Y, so Z carries no
  # information for the detection - and the author tunes first-person Z by hand (25 -> 44 on 2026-09-14).
  # Pinning their Z here made the generator refuse to run the moment they touched it.
  return (($fp.x -eq 0.0) -and ($fp.y -eq -90.0) -and ($gui.x -eq 0.0) -and ($gui.y -eq 0.0))
}
$v0 = DeriveV0 $baseText 'all'
if (V0LooksRight $v0) { Write-Host 'baseline detected: base model was baked with Y+180 on ALL perspectives' }
else {
  $v0 = DeriveV0 $baseText 'flat'
  if (V0LooksRight $v0) { Write-Host 'baseline detected: base model was baked with Y+180 on the FLAT group only' }
  else { throw 'cannot recover the original display values from the base model (bake unknown - fix the bake or the v0 derivation)' }
}
Write-Host 'v0 (must be the original display values):'
foreach ($p in $perspectives) { Write-Host ("  {0,-24} = [{1}, {2}, {3}]" -f $p, $v0[$p].x, $v0[$p].y, $v0[$p].z) }

$written = 0
$bakedBaseText = ''
foreach ($o in $poses) {
  foreach ($k in $states.Keys) {
    $text = [string]$src[$k]
    foreach ($p in $perspectives) {
      $axis = $o.flat
      if ($handheld -contains $p) { $axis = $o.hand }
      $dx = 0.0; $dy = 0.0; $dz = 0.0
      if ($axis -eq 'X') { $dx = 180.0 }
      if ($axis -eq 'Y') { $dy = 180.0 }
      if ($axis -eq 'Z') { $dz = 180.0 }
      $t = $v0[$p]
      $text = SetRotX $text $p (Normalize180 ($t.x + $dx)) (Normalize180 ($t.y + $dy)) (Normalize180 ($t.z + $dz))
    }
    # a variant is a leaf model: it must not carry overrides, else resolution recurses
    $text = (New-Object regex(',?\s*"overrides"\s*:\s*\[.*?\]\s*', 'Singleline')).Replace($text, '', 1)
    $name = 'changhong_bow_o' + $o.n + $k + '.json'
    [IO.File]::WriteAllText((Join-Path $dir $name), $text, $utf8)
    if (($o.n -eq 4) -and ($k -eq '')) { $bakedBaseText = $text }
    $written++
  }
  Write-Host ("variant {0}: hand={1,-2} flat={2,-2}  {3}" -f $o.n, $o.hand, $o.flat, $o.note)
}
Write-Host ("written variant files: " + $written)

# ---- rewire the base model: N overrides (poses x 4 pull states) ----
# Order matters: MC keeps the LAST override whose predicates all pass, so the pose groups run 0..N-1 and
# inside each group the pull states follow the non-pulling entry.
$lines = New-Object System.Collections.ArrayList   # ENTRY lines only - the header is added afterwards
for ($o = 0; $o -lt $poseCount; $o++) {
  $grp = @(
    [pscustomobject]@{ suffix = '';          pull = -1.0; pulling = -1.0 },
    [pscustomobject]@{ suffix = '_pulling_0'; pull = 0.65; pulling = 1.0 },
    [pscustomobject]@{ suffix = '_pulling_1'; pull = 0.90; pulling = 1.0 },
    [pscustomobject]@{ suffix = '_pulling_2'; pull = 1.00; pulling = 1.0 }
  )
  foreach ($s in $grp) {
    $pred = '{"xiaoyu:bow_orient": ' + ("{0:N1}" -f [double]$o)
    if ($s.pulling -ge 0.0) {
      $pred += ', "pulling": ' + ("{0:N1}" -f $s.pulling) + ', "pull": ' + ("{0:N2}" -f $s.pull)
    }
    $pred += '}'
    $null = $lines.Add('    { "predicate": ' + $pred + ', "model": "xiaoyu:item/changhong_bow_o' + $o + $s.suffix + '" }')
  }
}
# Build the block explicitly: joining ALL lines with a comma inserted one right after "[" (invalid JSON).
$ov = '  "overrides": [' + "`r`n" + ($lines -join ",`r`n") + "`r`n  ]"
# NOTE: match the KEY + array only (never the preceding comma): an earlier version matched
# `,\s*"overrides"...` and swallowed the comma that separates "display" from "overrides", producing
# `"overrides": [,` - invalid JSON, model silently refused to load. Also note the variant writer above must
# strip the comma TOO (`,?\s*"overrides"...`), or a leaf model ends up with a dangling comma before `}`.
# The base model's own display is baked to pose 4 (the author's pick: inventory mirrored, HELD VIEW at the
# original values) so the fallback render - used when the orientation predicate is not registered - is right
# too. Everything else in the base file (elements, textures) is untouched.
if ($bakedBaseText -eq '') { throw 'pose 4 base text was not captured' }
# The captured text is a LEAF model (its overrides array was stripped), so append the pose table to the end
# of the object instead of replacing an existing block: drop the final brace, add the comma + block, re-close.
$baked = $bakedBaseText.TrimEnd()
$close = $baked.LastIndexOf('}')
if ($close -lt 0) { throw 'baked base text has no closing brace' }
$newBase = $baked.Substring(0, $close).TrimEnd() + ',' + "`r`n" + $ov + "`r`n}" + "`r`n"
if (-not ($newBase -match 'xiaoyu:bow_orient')) { throw 'baked base text lost its overrides' }
$null = ($newBase | ConvertFrom-Json)   # must still parse
[IO.File]::WriteAllText((Join-Path $dir 'changhong_bow.json'), $newBase, $utf8)

Write-Host ''
Write-Host '=== verify: every model parses, angles legal, variant count ==='
$legal = @(-45.0, -22.5, 0.0, 22.5, 45.0)
$bad = 0; $variants = 0
$expectModels = $poseCount * @($states.Keys).Count
foreach ($f in (Get-ChildItem -LiteralPath $dir -Filter 'changhong_bow*.json' -File | Sort-Object Name)) {
  $t = [IO.File]::ReadAllText($f.FullName, [Text.Encoding]::UTF8)
  if ($f.Name -match '_o\d') { $variants++ }
  $ok = $true; $j = $null; $nEl = 0; $nOv = 0
  try { $j = $t | ConvertFrom-Json; $nEl = @($j.elements).Count } catch { $ok = $false }
  if ($ok -and ($j.PSObject.Properties.Name -contains 'overrides')) { $nOv = @($j.overrides).Count }
  $angles = @([regex]::Matches($t, '"angle"\s*:\s*(-?[\d.]+)') | ForEach-Object { [double]::Parse($_.Groups[1].Value, $inv) })
  $illegal = @($angles | Where-Object { $legal -notcontains $_ })
  $flag = ''
  if (-not $ok) { $flag += ' PARSE-FAIL' }
  if ($illegal.Count -gt 0) { $flag += ' ILLEGAL:' + ($illegal -join ',') }
  if ($flag -ne '') { $bad++ }
  Write-Host ("  {0,-44} elems={1,2} overrides={2,-2} angles={3,-2}{4}" -f $f.Name, $nEl, $nOv, $angles.Count, $flag)
}
Write-Host ("variant files: " + $variants + " (expected " + $expectModels + ")   files with problems: " + $bad)
if ($variants -ne $expectModels) { throw "expected $expectModels variant files, found $variants" }
if ($bad -ne 0) { throw "$bad model file(s) failed validation" }
Write-Host 'GEN_ORIENT_DONE'
