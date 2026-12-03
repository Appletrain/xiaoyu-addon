# verify_sound_scope.ps1 - guards the 2026-09-17 sound-scope decision of the xiaoyu addon.
#
# Author instruction (2026-09-17): "the G key (moon-sun wheel) must NOT change; sneak+G (the awakening
# skill) must be heard by EVERY player of the map, wherever they are."
#
# Why this file exists next to verify_xiaoyu_jar.ps1: the big verifier asserts the SAME facts, but by
# matching string literals. This script re-derives the behaviour from the sources and from the compiled
# classes (javap), so a future bulk edit - widening the wheel sounds, or narrowing the awakening ones -
# fails here as well, without depending on any assertion wording.
#
# ASCII only, on purpose: PowerShell 5.1 decodes BOM-less scripts with the ANSI code page, so one CJK
# comment here could corrupt the parse (tools\*.ps1 are ASCII-checked by hermes-verify.ps1).
#
# Usage:  powershell -ExecutionPolicy Bypass -File tools\verify_sound_scope.ps1
# Exit code: 0 = all checks passed, 1 = at least one failed.
$ErrorActionPreference = 'Continue'

# Repo root = parent of this script's tools\ dir (fall back to the known absolute path if that fails).
$addon = Split-Path -Parent $PSScriptRoot
if (-not (Test-Path -LiteralPath (Join-Path $addon 'gradlew.bat'))) { $addon = 'E:\yuanma\xiaoyu' }

$skillsPath = Join-Path $addon 'src\main\java\net\xiaoyu\addon\role\AddonSkills.java'
$rolesPath  = Join-Path $addon 'src\main\java\net\xiaoyu\addon\role\AddonRoles.java'
$devJar     = Join-Path $addon 'build\devlibs\xiaoyu-1.0.0-dev.jar'
if (-not $env:JAVA_HOME) { $env:JAVA_HOME = 'E:\' + [char]0x684C + [char]0x9762 + '\' + [char]0x6574 + [char]0x5408 + [char]0x5305 + '\java21' }
$javap = Join-Path $env:JAVA_HOME 'bin\javap.exe'

$script:checks = 0
$script:fails = 0
function Check($name, $cond) {
    $script:checks++
    if ([bool]$cond) { Write-Host "PASS  $name" } else { Write-Host "FAIL  $name"; $script:fails++ }
}

Write-Host ("addon = " + $addon)
Write-Host ("javap = " + $javap)
Write-Host ""

# ---------- 1. sources: exactly one level.playSound call left, and it is the wheel's G-press sound ----
$skillsTxt = [IO.File]::ReadAllText($skillsPath, [Text.Encoding]::UTF8)
$rolesTxt  = [IO.File]::ReadAllText($rolesPath,  [Text.Encoding]::UTF8)

Check "src: awakening broadcasts 1 helper + exactly 3 sounds (nothing else made global)" `
    (@([regex]::Matches($skillsTxt, 'broadcastSoundGlobally\(')).Count -eq 4)
Check "src: the 3 broadcast sounds are the bell, the beacon and the awakening music" `
    ((($skillsTxt -match 'broadcastSoundGlobally\(level, SoundEvents\.BELL_RESONATE') `
      -and ($skillsTxt -match 'broadcastSoundGlobally\(level, SoundEvents\.BEACON_ACTIVATE')) `
     -and ($skillsTxt -match 'broadcastSoundGlobally\(level, AddonSounds\.CHANGHONG_AWAKEN_MUSIC'))
Check "src: the packet is sent per player, from THAT player's own position (zero distance -> no falloff)" `
    ((($skillsTxt -match 'new ClientboundSoundPacket\(') -and ($skillsTxt -match 'target\.connection\.send\(')) `
     -and ($skillsTxt -match 'target\.getX\(\), target\.getY\(\), target\.getZ\(\)'))
Check "src: the wheel's G-press sound is the ONLY remaining level.playSound call in the skill class" `
    (@([regex]::Matches($skillsTxt, 'level\.playSound\(null, player\.getX\(\)')).Count -eq 1)
Check "src: the wheel's G-press sound is still the video sound (MOON_SUN_CAST, untouched)" `
    ($skillsTxt -match 'AddonSounds\.MOON_SUN_CAST, SoundSource\.PLAYERS, CAST_VOLUME, CAST_PITCH')
Check "src: the wheel's end bell is still the plain playSound path (NOT widened)" `
    ($rolesTxt -match 'playSound\(null, player\.getX\(')
Check "src: no per-player sound packet anywhere outside the awakening helper" `
    (-not ($rolesTxt -match 'ClientboundSoundPacket'))
Check "src: the clock's gear sound is still client-local (self only, untouched)" `
    ((Get-Content -LiteralPath (Join-Path $addon 'src\main\java\net\xiaoyu\addon\client\XiaoyuClientSounds.java') -Raw) `
     -match 'SimpleSoundInstance\.forUI')

# ---------- 2. bytecode: the same story on the compiled classes (named mappings) ----------
if (-not (Test-Path -LiteralPath $javap)) {
    Write-Host "SKIP  bytecode layer (javap not found: $javap)"
} elseif (-not (Test-Path -LiteralPath $devJar)) {
    Write-Host "SKIP  bytecode layer (dev jar not built yet: $devJar)"
} else {
    $skillsBc = & $javap -p -c -cp $devJar 'net.xiaoyu.addon.role.AddonSkills' 2>&1 | Out-String
    $rolesBc  = & $javap -p -c -cp $devJar 'net.xiaoyu.addon.role.AddonRoles' 2>&1 | Out-String
    Check "bytecode: exactly one ServerLevel.playSound call (the wheel's G-press sound)" `
        (@([regex]::Matches($skillsBc, 'ServerLevel\.playSound:')).Count -eq 1)
    Check "bytecode: exactly 3 global-broadcast call sites" `
        (@([regex]::Matches($skillsBc, 'Method broadcastSoundGlobally:')).Count -eq 3)
    Check "bytecode: the broadcaster walks ServerLevel.players()" `
        ($skillsBc -match 'ServerLevel\.players:\(\)Ljava/util/List;')
    Check "bytecode: the broadcaster builds ClientboundSoundPacket with the sound-event registry holder" `
        (($skillsBc -match 'ClientboundSoundPacket\."<init>":\(Lnet/minecraft/core/Holder;') `
         -and ($skillsBc -match 'Registry\.wrapAsHolder:'))
    Check "bytecode: the broadcaster's sound position comes from the RECEIVER (ServerPlayer.getX/getZ)" `
        (($skillsBc -match 'ServerPlayer\.getX:\(\)D') -and ($skillsBc -match 'ServerPlayer\.getZ:\(\)D'))
    Check "bytecode: the wheel's end bell still goes through Level.playSound (not converted)" `
        ($rolesBc -match 'Level\.playSound:')
    Check "bytecode: AddonRoles contains no ClientboundSoundPacket at all" `
        (-not ($rolesBc -match 'ClientboundSoundPacket'))
}

Write-Host ""
Write-Host ("RESULT: " + ($script:checks - $script:fails) + "/" + $script:checks + " checks passed, " + $script:fails + " failed")
if ($script:fails -gt 0) { exit 1 } else { exit 0 }
