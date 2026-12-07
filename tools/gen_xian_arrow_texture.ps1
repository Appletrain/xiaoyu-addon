# Recolour vanilla arrow sprites into the changhong-bow palette -> xiaoyu spirit arrow textures.
# Role of each pixel is inferred GEOMETRICALLY (not guessed by colour):
#   t = normalised (x - y) inside the sprite bbox : high => head (top-right), low => fletching (bottom-left)
#   very dark pixels => outline (kept as a dark violet silhouette, independent of position)
# Shading inside each family is preserved by mapping luminance thirds.
# Also writes an 8x nearest-neighbour PREVIEW png so a human can eyeball the result.
# ASCII only.
Add-Type -AssemblyName System.Drawing
Add-Type -AssemblyName System.IO.Compression.FileSystem
$vanillaDir = Join-Path $env:TEMP 'vanilla_arrow_tex'
New-Item -ItemType Directory -Force -Path $vanillaDir | Out-Null
# NOTE: extract with DISTINCT file names - the item and entity sprites are both called arrow.png,
# so extracting by file name alone silently overwrites one with the other.
$clientJar = "$env:USERPROFILE\.gradle\caches\fabric-loom\1.21.1\minecraft-client.jar"
$z = [IO.Compression.ZipFile]::OpenRead($clientJar)
foreach ($pair in @(@('assets/minecraft/textures/item/arrow.png', 'arrow_item.png'),
                    @('assets/minecraft/textures/entity/projectiles/arrow.png', 'arrow_entity.png'))) {
  $e = $z.GetEntry($pair[0])
  if (-not $e) { Write-Host ("FAIL missing vanilla entry " + $pair[0]); $z.Dispose(); exit 2 }
  [IO.Compression.ZipFileExtensions]::ExtractToFile($e, (Join-Path $vanillaDir $pair[1]), $true)
}
$z.Dispose()
$root = 'E:\yuanma\xiaoyu\src\main\resources\assets\xiaoyu\textures'
$previewDir = Join-Path $env:TEMP 'xian_arrow_preview'
New-Item -ItemType Directory -Force -Path $previewDir | Out-Null

# families: dark -> mid -> light
$outline   = @(0x1A1428, 0x241C38, 0x2E2448)
$head      = @(0x46C8E6, 0x7DF3FF, 0xB8F8FF)   # cyan crystal (bow glow)
$shaft     = @(0x262040, 0x322A52, 0x4A3E75)   # deep violet (bow body)
$fletching = @(0x962D23, 0xA8324A, 0xC2452E)   # crimson (bow limb)

function Get-Lum($c) { return (0.2126 * $c.R + 0.7152 * $c.G + 0.0722 * $c.B) / 255.0 }
function Shade($family, $lum) {
  if ($lum -lt 0.34) { return $family[0] }
  if ($lum -lt 0.68) { return $family[1] }
  return $family[2]
}

function Convert-Sprite($srcPng, $dstPng, $previewPng) {
  $src = [System.Drawing.Bitmap]::FromFile($srcPng)
  $w = $src.Width; $h = $src.Height
  # bbox of non-transparent pixels
  $minX = $w; $maxX = -1; $minY = $h; $maxY = -1
  for ($y = 0; $y -lt $h; $y++) {
    for ($x = 0; $x -lt $w; $x++) {
      if ($src.GetPixel($x, $y).A -gt 0) {
        if ($x -lt $minX) { $minX = $x }; if ($x -gt $maxX) { $maxX = $x }
        if ($y -lt $minY) { $minY = $y }; if ($y -gt $maxY) { $maxY = $y }
      }
    }
  }
  $dMin = ($minX - $maxY); $dMax = ($maxX - $minY)
  $span = [double]($dMax - $dMin); if ($span -le 0) { $span = 1.0 }

  $dst = New-Object System.Drawing.Bitmap($w, $h, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
  $stats = @{ outline = 0; head = 0; shaft = 0; fletching = 0 }
  for ($y = 0; $y -lt $h; $y++) {
    for ($x = 0; $x -lt $w; $x++) {
      $c = $src.GetPixel($x, $y)
      if ($c.A -eq 0) { continue }
      $lum = Get-Lum $c
      if ($lum -lt 0.22) {
        $rgb = Shade $outline $lum; $stats.outline++
      } else {
        $t = ((($x - $y) - $dMin) / $span)
        # tip = head (cyan), tail = fletching (crimson), the long middle = shaft (violet).
        # Thresholds at 0.80/0.20 on purpose: a diagonal arrow's shaft runs along the whole diagonal,
        # so narrow bands (0.38/0.62) would colour most of the shaft as head/fletching (seen for real).
        if ($t -gt 0.80) { $rgb = Shade $head $lum; $stats.head++ }
        elseif ($t -lt 0.20) { $rgb = Shade $fletching $lum; $stats.fletching++ }
        else { $rgb = Shade $shaft $lum; $stats.shaft++ }
      }
      $col = [System.Drawing.Color]::FromArgb($c.A, (($rgb -shr 16) -band 0xFF), (($rgb -shr 8) -band 0xFF), ($rgb -band 0xFF))
      $dst.SetPixel($x, $y, $col)
    }
  }
  $src.Dispose()
  $dst.Save($dstPng, [System.Drawing.Imaging.ImageFormat]::Png)

  # 8x nearest-neighbour preview
  $scale = 8
  $pv = New-Object System.Drawing.Bitmap(($w * $scale), ($h * $scale), [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
  $g = [System.Drawing.Graphics]::FromImage($pv)
  $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::NearestNeighbor
  $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::Half
  $g.DrawImage($dst, 0, 0, ($w * $scale), ($h * $scale))
  $g.Dispose()
  $pv.Save($previewPng, [System.Drawing.Imaging.ImageFormat]::Png)
  $pv.Dispose()

  Write-Host ("{0}: {1}x{2}  bbox=({3},{4})-({5},{6})  outline={7} head={8} shaft={9} fletching={10}" -f `
      [IO.Path]::GetFileName($dstPng), $w, $h, $minX, $minY, $maxX, $maxY, `
      $stats.outline, $stats.head, $stats.shaft, $stats.fletching)
  $dst.Dispose()
}

New-Item -ItemType Directory -Force -Path (Join-Path $root 'item'), (Join-Path $root 'entity\projectiles') | Out-Null

Convert-Sprite (Join-Path $vanillaDir 'arrow_item.png') `
               (Join-Path $root 'item\xian_arrow.png') `
               (Join-Path $previewDir 'xian_arrow_item_preview.png')
# entity sprite (32x32, ArrowRenderer UV layout)
Convert-Sprite (Join-Path $vanillaDir 'arrow_entity.png') `
               (Join-Path $root 'entity\projectiles\xian_arrow.png') `
               (Join-Path $previewDir 'xian_arrow_entity_preview.png')
