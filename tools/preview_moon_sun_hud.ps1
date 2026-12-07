# Preview the Moon-Sun Wheel HUD exactly as XiaoyuHudRenderer draws it.
#
# Dev aid (never shipped): it mirrors the Java constants in
# src/main/java/net/xiaoyu/addon/client/XiaoyuHudRenderer.java so the art can be reviewed WITHOUT
# launching Minecraft. Keep the numbers below in sync with that file - if they drift, the preview lies.
#   SIZE = 64   TOP_MARGIN = 8   RING_RADIUS = 19   GLOW_RADIUS = 30   TICKS = 24
#   HAND_LENGTH = SIZE/2 - 8   HAND_INK = 0xFF17140F   HAND_CAP = 0xFFFFD75E
#   ARC_NEAR_RGB = 0x7DF3FF (cyan)   ARC_FAR_RGB = 0xC2452E (crimson)   TICK_IDLE = 0x33FFD75E
#   START_ANGLE_DEG = -90
# ASCII only.
param([double]$Progress = 0.35, [int]$Scale = 4, [string]$Out = 'E:\yuanma\xiaoyu\build\preview_moon_sun_hud.png')
Add-Type -AssemblyName System.Drawing

$SIZE = 64
$RING_RADIUS = 19.0
$GLOW_RADIUS = 30.0
$TICKS = 24
$HAND_LENGTH = [int]($SIZE / 2 - 8)
$START_ANGLE_DEG = -90.0
$HAND_INK = [System.Drawing.Color]::FromArgb(255, 0x17, 0x14, 0x0F)
$HAND_CAP = [System.Drawing.Color]::FromArgb(255, 0xFF, 0xD7, 0x5E)

function Lerp-Colour($fromRgb, $toRgb, $t, $alpha) {
  $f = [Math]::Max(0.0, [Math]::Min(1.0, $t))
  $r = [int][Math]::Round((($fromRgb -shr 16) -band 0xFF) * (1 - $f) + (($toRgb -shr 16) -band 0xFF) * $f)
  $gr = [int][Math]::Round((($fromRgb -shr 8) -band 0xFF) * (1 - $f) + (($toRgb -shr 8) -band 0xFF) * $f)
  $b = [int][Math]::Round(($fromRgb -band 0xFF) * (1 - $f) + ($toRgb -band 0xFF) * $f)
  return [System.Drawing.Color]::FromArgb($alpha, $r, $gr, $b)
}

$dial = [System.Drawing.Image]::FromFile('E:\yuanma\xiaoyu\src\main\resources\assets\xiaoyu\textures\gui\moon_sun_clock.png')
$canvasW = ($SIZE + 24) * $Scale
$canvasH = ($SIZE + 40) * $Scale
$bmp = New-Object System.Drawing.Bitmap($canvasW, $canvasH, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
$g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAlias
$g.Clear([System.Drawing.Color]::FromArgb(255, 0x2E, 0x33, 0x3B))   # stand-in for the world behind the HUD

$cx = $canvasW / 2.0
$cy = (8 + $SIZE / 2) * $Scale

# (1) dial texture, scaled like blit(..., SIZE, SIZE)
$g.DrawImage($dial, [float]($cx - $SIZE / 2 * $Scale), [float]($cy - $SIZE / 2 * $Scale),
  [float]($SIZE * $Scale), [float]($SIZE * $Scale))

# (2) outer pulse ring: 24 dots, alpha 30..110 by progress, colour cyan -> crimson
$glowColour = Lerp-Colour 0x7DF3FF 0xC2452E $Progress (30 + 60 * $Progress)
for ($i = 0; $i -lt $TICKS; $i++) {
  $a = ($START_ANGLE_DEG + 360.0 * $i / $TICKS) * [Math]::PI / 180.0
  $x = $cx + [Math]::Cos($a) * $GLOW_RADIUS * $Scale
  $y = $cy + [Math]::Sin($a) * $GLOW_RADIUS * $Scale
  $hb = 1.0 * $Scale
  $g.FillRectangle((New-Object System.Drawing.SolidBrush($glowColour)), [float]($x - $hb), [float]($y - $hb), [float]($hb * 2 + 1), [float]($hb * 2 + 1))
}

# (3) 24-step progress ring: lit steps take the cyan->crimson ramp, unlit stay dim gold
$litTicks = [Math]::Ceiling($Progress * $TICKS)
for ($i = 0; $i -lt $TICKS; $i++) {
  $lit = ($i -lt $litTicks)
  $a = ($START_ANGLE_DEG + 360.0 * $i / $TICKS) * [Math]::PI / 180.0
  $x = $cx + [Math]::Cos($a) * $RING_RADIUS * $Scale
  $y = $cy + [Math]::Sin($a) * $RING_RADIUS * $Scale
  $colour = Lerp-Colour 0x7DF3FF 0xC2452E ($i / $TICKS) $(if ($lit) { 240 } else { 51 })
  $hb = ($(if ($lit) { 2 } else { 1 })) * $Scale
  $g.FillRectangle((New-Object System.Drawing.SolidBrush($colour)), [float]($x - $hb), [float]($y - $hb), [float]($hb * 2 + 1), [float]($hb * 2 + 1))
}

# (4) the hand: black leaf blade + counterweight tail + gold hub cap (same segment widths as Java).
#     Segments are held in an array on purpose: calling a helper with bare negative positional
#     arguments trips PowerShell's argument parsing (and the shell wrapper re-parses the line).
$state = $g.Save()
$g.TranslateTransform([float]$cx, [float]$cy)
$g.RotateTransform([float]($Progress * 360.0))
$inkBrush = New-Object System.Drawing.SolidBrush($HAND_INK)
$handSegments = @(
  @(-3, 1, 3, 5),                                                            # tail
  @(-2, [int](-$HAND_LENGTH / 3), 3, 2),                                     # leaf base
  @(-1, [int](-$HAND_LENGTH * 2 / 3), 2, ([int](-$HAND_LENGTH / 3) + 1)),    # shaft
  @(-1, (-$HAND_LENGTH), 2, ([int](-$HAND_LENGTH * 2 / 3) + 1)),             # blade
  @(0, (-$HAND_LENGTH - 2), 1, (-$HAND_LENGTH + 1))                          # tip
)
foreach ($seg in $handSegments) {
  $rx = [double]$seg[0] * $Scale
  $ry = [double]$seg[1] * $Scale
  $rw = ([double]$seg[2] - [double]$seg[0]) * $Scale
  $rh = ([double]$seg[3] - [double]$seg[1]) * $Scale
  $g.FillRectangle($inkBrush, [float]$rx, [float]$ry, [float]$rw, [float]$rh)
}
$capBrush = New-Object System.Drawing.SolidBrush($HAND_CAP)
$g.FillRectangle($capBrush, [float](-2 * $Scale), [float](-1 * $Scale), [float](5 * $Scale), [float](3 * $Scale))
$g.FillRectangle($capBrush, [float](-1 * $Scale), [float](-2 * $Scale), [float](3 * $Scale), [float](5 * $Scale))
$g.Restore($state)

# (5) remaining seconds, drawn under the dial in the same ramped colour
$seconds = [Math]::Ceiling((1.0 - $Progress) * 20.0)
$font = New-Object System.Drawing.Font('Consolas', (10 * $Scale), [System.Drawing.FontStyle]::Bold, [System.Drawing.GraphicsUnit]::Pixel)
$fmt = New-Object System.Drawing.StringFormat
$fmt.Alignment = [System.Drawing.StringAlignment]::Center
$secColour = Lerp-Colour 0x7DF3FF 0xC2452E $Progress 255
$g.DrawString(('' + $seconds + 's'), $font, (New-Object System.Drawing.SolidBrush($secColour)), [float]$cx, [float]($cy + ($SIZE / 2 + 2) * $Scale), $fmt)
$g.Dispose()
$bmp.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()
$dial.Dispose()
$img = [System.Drawing.Image]::FromFile($Out)
Write-Host ("preview written: {0}  {1}x{2}  progress={3}  scale={4}x" -f $Out, $img.Width, $img.Height, $Progress, $Scale)
$img.Dispose()
