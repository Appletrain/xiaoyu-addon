# tools/set_bow_display.ps1 - read or write a display slot of the Changhong bow model set.
#
# Why: tuning the in-hand pose used to mean hand-rolling a throwaway regex script per attempt (three near
# identical ones were written in a single session). This is the single reusable entry point: it edits the four
# SOURCE models, validates that the JSON still parses, is idempotent (re-applying the same values is a no-op),
# and can hand off to the pose-variant generator so the change reaches all 28 shipped model files.
#
# ASCII only (repo rule: every tools/*.ps1 must be pure ASCII; PS 5.1 reads BOM-less files as ANSI).
#
# Usage - inspect what is in the models right now:
#   powershell -File tools\set_bow_display.ps1 -Perspective thirdperson_righthand -Show
# Usage - apply the author's values and propagate to every pose variant:
#   powershell -File tools\set_bow_display.ps1 -Perspective thirdperson_righthand `
#       -Rotation "0,100,-90" -Translation "19,-1.2,3.25" -Scale "0.78,0.78,0.78" -Run
# Triples are STRINGS on purpose: `powershell -File` passes `0,100,-90` through as one token and
# PowerShell then tries to bind it to a single Double, so a [double[]] parameter fails at binding time
# (ParameterArgumentTransformationError). Parsing the string with the invariant culture is unambiguous.
[CmdletBinding()]
param(
    [string] $Perspective = 'thirdperson_righthand',
    [string] $Rotation,
    [string] $Translation,
    [string] $Scale,
    [switch] $Show,
    [switch] $Run
)

$ErrorActionPreference = 'Stop'
$addon = Split-Path $PSScriptRoot -Parent
$modelDir = Join-Path $addon 'src\main\resources\assets\xiaoyu\models\item'
$sources = @('changhong_bow.json', 'changhong_bow_pulling_0.json', 'changhong_bow_pulling_1.json',
             'changhong_bow_pulling_2.json')
$utf8 = New-Object System.Text.UTF8Encoding($false)
$indent = "`n        "          # array item indent used by these model files

function Get-Block($Text, $Block) {
    $pattern = '"' + [regex]::Escape($Perspective) + '"\s*:\s*\{[^{}]*?"' + $Block + '"\s*:\s*\[\s*([^\]]*?)\s*\]'
    $m = [regex]::Match($Text, $pattern)
    if (-not $m.Success) { return $null }
    return (($m.Groups[1].Value -split ',') | ForEach-Object { $_.Trim() })
}

function Set-Block($Text, $Block, $Values) {
    $pattern = '("' + [regex]::Escape($Perspective) + '"\s*:\s*\{[^{}]*?"' + $Block + '"\s*:\s*\[\s*)([^\]]*?)(\s*\])'
    $joined = ($Values | ForEach-Object { $_.ToString([Globalization.CultureInfo]::InvariantCulture) }) -join (',' + $indent)
    return (New-Object regex($pattern)).Replace($Text, ('${1}' + $joined + '${3}'), 1)
}

function Format-Triple($Values) {
    if ($null -eq $Values) { return '<absent>' }
    return '[' + ($Values -join ', ') + ']'
}

function ConvertTo-Triple($Text) {
    if ([string]::IsNullOrWhiteSpace($Text)) { return $null }
    $parts = @($Text -split ',' | ForEach-Object { $_.Trim() } | Where-Object { $_ -ne '' })
    if ($parts.Count -ne 3) { throw ("expected three comma-separated numbers, got: '" + $Text + "'") }
    return @($parts | ForEach-Object { [double]::Parse($_, [Globalization.CultureInfo]::InvariantCulture) })
}

if ($Show -or (-not $Rotation -and -not $Translation -and -not $Scale)) {
    Write-Host ("perspective: " + $Perspective)
    foreach ($name in $sources) {
        $text = [IO.File]::ReadAllText((Join-Path $modelDir $name), [Text.Encoding]::UTF8)
        Write-Host ("  {0,-32} rot={1,-22} tra={2,-22} scl={3}" -f `
            $name, (Format-Triple (Get-Block $text 'rotation')), (Format-Triple (Get-Block $text 'translation')), (Format-Triple (Get-Block $text 'scale')))
    }
    $poses = Get-ChildItem -LiteralPath $modelDir -Filter 'changhong_bow_o*.json' -File | Sort-Object Name
    foreach ($p in $poses) {
        $text = [IO.File]::ReadAllText($p.FullName, [Text.Encoding]::UTF8)
        Write-Host ("  {0,-32} rot={1,-22} tra={2}" -f $p.Name, (Format-Triple (Get-Block $text 'rotation')), (Format-Triple (Get-Block $text 'translation')))
    }
    if (-not ($Rotation -or $Translation -or $Scale)) { return }
}

foreach ($name in $sources) {
    $path = Join-Path $modelDir $name
    $before = [IO.File]::ReadAllText($path, [Text.Encoding]::UTF8)
    $hashBefore = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash
    $text = $before
    if ($Rotation) { $text = Set-Block $text 'rotation' (ConvertTo-Triple $Rotation) }
    if ($Translation) { $text = Set-Block $text 'translation' (ConvertTo-Triple $Translation) }
    if ($Scale) { $text = Set-Block $text 'scale' (ConvertTo-Triple $Scale) }
    if ($text -eq $before) {
        Write-Host ("  {0,-32} unchanged (idempotent)" -f $name)
        continue
    }
    $null = ($text | ConvertFrom-Json)                     # refuse to write invalid JSON
    [IO.File]::WriteAllText($path, $text, $utf8)
    Write-Host ("  {0,-32} rot={1,-22} tra={2,-22} scl={3}" -f `
        $name, (Format-Triple (Get-Block $text 'rotation')), (Format-Triple (Get-Block $text 'translation')), (Format-Triple (Get-Block $text 'scale')))
    Write-Host ("       sha256 {0} -> {1}" -f $hashBefore.Substring(0, 12), (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.Substring(0, 12))
}

if ($Run) {
    Write-Host 'running tools\gen_bow_orientation_variants.ps1 ...'
    # NOTE: never gate on $LASTEXITCODE for a PowerShell script call - it keeps the previous NATIVE
    # command's code, so a successful generator can still "fail" the check. Gate on its output marker.
    # NOTE 2: the generator rewrites all 24 variants (and re-bakes the base), so after -Run the jar is
    # stale by mtime - always finish with a build (tools\hermes-verify.ps1 does build + record).
    # Capture ALL streams: Write-Host goes to the information stream (6), so `2>&1` alone sees none of the
    # generator's output on PS 5.1. `*>&1` is what actually captures its markers.
    $gen = (& (Join-Path $PSScriptRoot 'gen_bow_orientation_variants.ps1') *>&1 | Out-String)
    Write-Host $gen
    if ($gen -notmatch 'GEN_ORIENT_DONE') { throw 'variant generator did not finish' }
    if ($gen -match 'files with problems: [1-9]') { throw 'variant generator reported problems' }
}
Write-Host 'SET_BOW_DISPLAY_DONE'
