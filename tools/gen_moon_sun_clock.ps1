# Generate the Moon-Sun Wheel clock face texture (GUI): assets/xiaoyu/textures/gui/moon_sun_clock.png
#
# 2026-09-15 (author): redrawn from the user's reference photo of an ornate wall clock:
#   gold beaded bezel / ivory dial / black Roman numerals I-XII / watermark damask medallion /
#   black minute track just inside the bezel. 192x192 (the HUD blits it at 64 GUI px, so the
#   numerals stay legible at high GUI scales; the old 48x48 face could not carry numerals at all).
# The clock HANDS are NOT part of this texture: XiaoyuHudRenderer draws the moving hand itself
# (black leaf-shaped blade + gold hub cap, same visual language as the reference photo).
# ASCII only, no external assets: everything is drawn with System.Drawing.
Add-Type -AssemblyName System.Drawing
$dir = 'E:\yuanma\xiaoyu\src\main\resources\assets\xiaoyu\textures\gui'
New-Item -ItemType Directory -Force -Path $dir | Out-Null
$path = Join-Path $dir 'moon_sun_clock.png'

$S = 192
$cx = $S / 2.0
$cy = $S / 2.0
$R  = $S / 2.0                      # outer bezel radius
$dialR = $R * 0.84                  # ivory dial radius (inside the bezel)

# palette (kept in one place: the verifier asserts these markers)
$goldLight = [System.Drawing.Color]::FromArgb(255, 0xF6, 0xE3, 0xA8)
$goldMain  = [System.Drawing.Color]::FromArgb(255, 0xE8, 0xB9, 0x3B)
$goldDeep  = [System.Drawing.Color]::FromArgb(255, 0xB8, 0x86, 0x0B)
$bronze    = [System.Drawing.Color]::FromArgb(255, 0x5A, 0x3E, 0x12)
$ivoryHigh = [System.Drawing.Color]::FromArgb(255, 0xFF, 0xFC, 0xF3)
$ivoryLow  = [System.Drawing.Color]::FromArgb(255, 0xED, 0xE2, 0xCC)
$damask    = [System.Drawing.Color]::FromArgb(150, 0xE3, 0xD2, 0xAC)
$ink       = [System.Drawing.Color]::FromArgb(255, 0x14, 0x12, 0x0E)

$bmp = New-Object System.Drawing.Bitmap($S, $S, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAlias
$g.Clear([System.Drawing.Color]::Transparent)

function New-EllipseAt($x, $y, $w, $h) {
  $p = New-Object System.Drawing.Drawing2D.GraphicsPath
  $p.AddEllipse([float]$x, [float]$y, [float]$w, [float]$h)
  return $p
}

# 1) gold bezel: solid gold disc, then a light/dark beaded rim on top
$g.FillEllipse((New-Object System.Drawing.SolidBrush($goldMain)), 0, 0, $S, $S)
$bezelInner = $dialR * 2.0
$g.FillEllipse((New-Object System.Drawing.SolidBrush($bronze)), 0, 0, $S, $S)
$g.FillEllipse((New-Object System.Drawing.SolidBrush($goldMain)), 2, 2, ($S - 4), ($S - 4))
$g.FillEllipse((New-Object System.Drawing.SolidBrush($goldDeep)), ($cx - $R + 6), ($cy - $R + 6), ($R - 6) * 2, ($R - 6) * 2)
$g.FillEllipse((New-Object System.Drawing.SolidBrush($goldLight)), ($cx - $R + 9), ($cy - $R + 9), ($R - 9) * 2, ($R - 9) * 2)
$g.FillEllipse((New-Object System.Drawing.SolidBrush($goldMain)), ($cx - $R + 12), ($cy - $R + 12), ($R - 12) * 2, ($R - 12) * 2)

# beaded rope ornament: alternating light/dark beads around the rim (the reference has filigree)
# NOTE: PowerShell variable names are case-INsensitive, so a loop variable called $r would clobber
# $R (the radius) and shrink it away; every radius helper here has a distinct name on purpose.
for ($i = 0; $i -lt 96; $i++) {
  $ang = ($i * 3.75 - 90) * [Math]::PI / 180.0
  $beadR = $R * 0.945
  $x = $cx + [Math]::Cos($ang) * $beadR
  $y = $cy + [Math]::Sin($ang) * $beadR
  $bra = New-Object System.Drawing.SolidBrush($(if ($i % 2 -eq 0) { $goldLight } else { $bronze }))
  $size = if ($i % 2 -eq 0) { 4.0 } else { 2.5 }
  $g.FillEllipse($bra, [float]($x - $size / 2), [float]($y - $size / 2), [float]$size, [float]$size)
}
$g.DrawEllipse((New-Object System.Drawing.Pen($bronze, 2)), [float]($cx - $R * 0.9), [float]($cy - $R * 0.9), [float]($R * 1.8), [float]($R * 1.8))

# 2) ivory dial with a soft radial falloff (bright centre -> warm cream edge)
$dialPath = New-EllipseAt ($cx - $dialR) ($cy - $dialR) ($dialR * 2) ($dialR * 2)
$pgb = New-Object System.Drawing.Drawing2D.PathGradientBrush($dialPath)
$pgb.CenterColor = $ivoryHigh
$pgb.SurroundColors = @($ivoryLow)
$g.FillPath($pgb, $dialPath)
$g.DrawEllipse((New-Object System.Drawing.Pen($goldDeep, 2)), [float]($cx - $dialR), [float]($cy - $dialR), [float]($dialR * 2), [float]($dialR * 2))

# 3) minute track: 60 thin ticks, longer at every 5th (the reference has a black railway track)
for ($i = 0; $i -lt 60; $i++) {
  $cardinal = ($i % 5 -eq 0)
  $inner = if ($cardinal) { 0.845 } else { 0.865 }
  $outer = 0.925
  $ang = ($i * 6 - 90) * [Math]::PI / 180.0
  $pen = New-Object System.Drawing.Pen($ink, $(if ($cardinal) { 2.0 } else { 1.0 }))
  $g.DrawLine($pen,
    [float]($cx + [Math]::Cos($ang) * $R * $inner), [float]($cy + [Math]::Sin($ang) * $R * $inner),
    [float]($cx + [Math]::Cos($ang) * $R * $outer), [float]($cy + [Math]::Sin($ang) * $R * $outer))
}
$g.DrawEllipse((New-Object System.Drawing.Pen($ink, 1)), [float]($cx - $R * 0.845), [float]($cy - $R * 0.845), [float]($R * 1.69), [float]($R * 1.69))

# 4) watermark damask medallion (soft cream flourish behind the numerals, as in the reference)
$damaskBrush = New-Object System.Drawing.SolidBrush($damask)
for ($i = 0; $i -lt 8; $i++) {
  $ang = ($i * 45) * [Math]::PI / 180.0
  $px = $cx + [Math]::Cos($ang) * $R * 0.30
  $py = $cy + [Math]::Sin($ang) * $R * 0.30
  $g.FillEllipse($damaskBrush, [float]($px - 13), [float]($py - 8), 26, 16)
  $rx = $cx + [Math]::Cos($ang) * $R * 0.52
  $ry = $cy + [Math]::Sin($ang) * $R * 0.52
  $g.FillEllipse($damaskBrush, [float]($rx - 9), [float]($ry - 6), 18, 12)
}
$g.FillEllipse($damaskBrush, [float]($cx - 22), [float]($cy - 22), 44, 44)
$g.DrawEllipse((New-Object System.Drawing.Pen($damask, 2)), [float]($cx - $R * 0.60), [float]($cy - $R * 0.60), [float]($R * 1.2), [float]($R * 1.2))
$g.DrawEllipse((New-Object System.Drawing.Pen($damask, 1)), [float]($cx - $R * 0.44), [float]($cy - $R * 0.44), [float]($R * 0.88), [float]($R * 0.88))

# 5) black Roman numerals, radially oriented (glyph top faces the centre, like the reference)
$romans = @('XII', 'I', 'II', 'III', 'IV', 'V', 'VI', 'VII', 'VIII', 'IX', 'X', 'XI')
$font = New-Object System.Drawing.Font('Times New Roman', 21, [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$fmt = New-Object System.Drawing.StringFormat
$fmt.Alignment = [System.Drawing.StringAlignment]::Center
$fmt.LineAlignment = [System.Drawing.StringAlignment]::Center
$inkBrush = New-Object System.Drawing.SolidBrush($ink)
$numR = $R * 0.70
for ($i = 0; $i -lt 12; $i++) {
  $deg = $i * 30.0
  $ang = ($deg - 90) * [Math]::PI / 180.0
  $x = $cx + [Math]::Cos($ang) * $numR
  $y = $cy + [Math]::Sin($ang) * $numR
  $state = $g.Save()
  $g.TranslateTransform([float]$x, [float]$y)
  $g.RotateTransform([float]$deg)
  $g.DrawString($romans[$i], $font, $inkBrush, 0, 0, $fmt)
  $g.Restore($state)
}

# 6) centre: dark pinhole under the (renderer-drawn) gold hand cap
$g.FillEllipse((New-Object System.Drawing.SolidBrush($bronze)), [float]($cx - 4), [float]($cy - 4), 8, 8)

$g.Dispose()
$bmp.Save($path, [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()

$img = [System.Drawing.Image]::FromFile($path)
Write-Host ("clock face written: {0}  {1}x{2}  {3} bytes" -f $path, $img.Width, $img.Height, (Get-Item $path).Length)
$img.Dispose()

# ASCII proof (4x downsample so the pattern is printable): ' ' clear, '#' ink, '+' bezel gold,
# '.' ivory dial, '~' damask, 'G' bright gold
$b = New-Object System.Drawing.Bitmap($path)
for ($y = 0; $y -lt $b.Height; $y += 4) {
  $row = ''
  for ($x = 0; $x -lt $b.Width; $x += 4) {
    $px = @()
    for ($dy = 0; $dy -lt 4; $dy++) { for ($dx = 0; $dx -lt 4; $dx++) { $px += $b.GetPixel(($x + $dx), ($y + $dy)) } }
    $solid = @($px | Where-Object { $_.A -gt 128 })
    if ($solid.Count -eq 0) { $row += ' '; continue }
    $dark  = @($solid | Where-Object { $_.R -lt 90 -and $_.G -lt 90 }).Count
    $gold  = @($solid | Where-Object { $_.R -gt 190 -and $_.G -gt 140 -and $_.B -lt 140 }).Count
    $cream = @($solid | Where-Object { $_.R -gt 220 -and $_.G -gt 205 -and $_.B -gt 170 }).Count
    if ($dark -gt 6) { $row += '#' }
    elseif ($gold -gt 8) { $row += 'G' }
    elseif ($gold -gt 3) { $row += '+' }
    elseif ($cream -gt 10) { $row += '.' }
    else { $row += '~' }
  }
  Write-Host $row
}
$b.Dispose()
