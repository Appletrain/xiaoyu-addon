# verify_xiaoyu_jar.ps1 - delivery verifier for the xiaoyu addon (ASCII-ONLY on purpose:
# PowerShell 5.1 reads no-BOM files as ANSI, so any CJK literal here would garble the parser).
#
# Env vars:
#   V_JAR     final shipped jar   (build\libs\xiaoyu-1.0.0.jar, remapped)
#   V_DEVJAR  dev jar             (build\devlibs\xiaoyu-1.0.0-dev.jar, named -> javap readable)
#   V_JAVA21  JDK21 bin dir (javap.exe / jar.exe)
# Optional: V_TMP (extract dir), V_SRC (source mod root for the untouched check)
$ErrorActionPreference = 'Continue'
$script:fails = 0
$script:checks = 0
$script:started = Get-Date
$script:results = New-Object System.Collections.ArrayList
# Each assertion is recorded as a JUnit testcase (see the XML report at the end of this file).
function Check($n, $c) {
    $script:checks++
    $ok = [bool]$c
    $null = $script:results.Add([pscustomobject]@{ name = $n; ok = $ok })
    if ($ok) { Write-Host "PASS  $n" } else { Write-Host "FAIL  $n"; $script:fails++ }
}

# Read a text file as UTF-8 regardless of BOM. Windows PowerShell 5.1's Get-Content -Raw assumes
# the ANSI code page for BOM-less files, which mangles every CJK comment in this project's sources
# (and can corrupt multibyte sequences into stray '/' bytes, which then confuses comment stripping).
$utf8 = New-Object System.Text.UTF8Encoding($false)
function Read-Utf8([string] $path) {
    return [IO.File]::ReadAllText($path, $utf8)
}

# Strip Java comments so source assertions only ever match ACTIONABLE code, never prose.
# A regex Replace for block comments is NOT safe here: this project's Javadoc legitimately quotes
# `/* ... */`-looking fragments and `*/` sequences, and a non-greedy match then pairs the wrong
# delimiters and swallows real code (observed: it ate the .setRoleData(...) chain). A character
# scanner also knows about string/char literals, so `"http://..."` and `'/'` are not misread.
function Get-JavaCodeOnly([string] $text) {
    $sb = New-Object System.Text.StringBuilder
    $n = $text.Length
    $i = 0
    while ($i -lt $n) {
        $c = $text[$i]
        # line comment
        if ($c -eq '/' -and ($i + 1) -lt $n -and $text[$i + 1] -eq '/') {
            $i += 2
            while ($i -lt $n -and $text[$i] -ne "`n" -and $text[$i] -ne "`r") { $i++ }
            continue
        }
        # block comment / Javadoc
        if ($c -eq '/' -and ($i + 1) -lt $n -and $text[$i + 1] -eq '*') {
            $i += 2
            while ($i -lt $n) {
                if ($text[$i] -eq '*' -and ($i + 1) -lt $n -and $text[$i + 1] -eq '/') { $i += 2; break }
                $i++
            }
            continue
        }
        # string literal (keep its content so char-index progress stays honest)
        if ($c -eq '"') {
            $null = $sb.Append($c); $i++
            while ($i -lt $n) {
                if ($text[$i] -eq '`\') { $null = $sb.Append($text[$i]); $i++; if ($i -lt $n) { $null = $sb.Append($text[$i]); $i++ }; continue }
                $null = $sb.Append($text[$i])
                if ($text[$i] -eq '"') { $i++; break }
                $i++
            }
            continue
        }
        # char literal
        if ($c -eq "'") {
            $null = $sb.Append($c); $i++
            while ($i -lt $n) {
                if ($text[$i] -eq '`\') { $null = $sb.Append($text[$i]); $i++; if ($i -lt $n) { $null = $sb.Append($text[$i]); $i++ }; continue }
                $null = $sb.Append($text[$i])
                if ($text[$i] -eq "'") { $i++; break }
                $i++
            }
            continue
        }
        $null = $sb.Append($c)
        $i++
    }
    return $sb.ToString()
}

$jar = $env:V_JAR
$dev = $env:V_DEVJAR
$tmp = if ($env:V_TMP) { $env:V_TMP } else { $env:TEMP }
$javap = Join-Path $env:V_JAVA21 'javap.exe'
$jartool = Join-Path $env:V_JAVA21 'jar.exe'
# JDK tools may be missing on another machine -> SKIP the bytecode layer instead of failing every check,
# so plain `gradlew build` (which now runs this verifier) stays robust outside this workstation.
$jdTools = (Test-Path -LiteralPath $javap) -and (Test-Path -LiteralPath $jartool)

Write-Host "JAR     = $jar"
Write-Host "DEVJAR  = $dev"
Write-Host ""

# ---------- 1. shipped jar: integrity / metadata / resources ----------
Check "delivery jar exists" (Test-Path -LiteralPath $jar)
Check "dev jar exists" (Test-Path -LiteralPath $dev)
Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [IO.Compression.ZipFile]::OpenRead($jar)
$names = @($zip.Entries | ForEach-Object { $_.FullName })

Check "zip opens (not corrupt)" ($names.Count -gt 0)
Check "fabric.mod.json present" ($names -contains 'fabric.mod.json')
Check "zh_cn.json present" ($names -contains 'assets/xiaoyu/lang/zh_cn.json')
Check "en_us.json present" ($names -contains 'assets/xiaoyu/lang/en_us.json')
Check "main class packaged" ($names -contains 'net/xiaoyu/addon/XiaoyuAddon.class')
Check "client class packaged" ($names -contains 'net/xiaoyu/addon/client/XiaoyuAddonClient.class')
Check "AddonItems packaged" ($names -contains 'net/xiaoyu/addon/item/AddonItems.class')
Check "AddonRoles packaged" ($names -contains 'net/xiaoyu/addon/role/catalog/AddonRoles.class')
Check "AddonRoles anon subclass packaged (getDefaultItems override)" ($names -contains 'net/xiaoyu/addon/role/catalog/AddonRoles$1.class')
Check "AddonSkills packaged" ($names -contains 'net/xiaoyu/addon/role/action/AddonSkills.class')
Check "ChanghongXianRoleData packaged" ($names -contains 'net/xiaoyu/addon/role/state/ChanghongXianRoleData.class')
Check "AddonEvents packaged" ($names -contains 'net/xiaoyu/addon/event/AddonEvents.class')
Check "bow model shipped (rest pose)" ($names -contains 'assets/xiaoyu/models/item/changhong_bow.json')
Check "bow model shipped (pulling_0)" ($names -contains 'assets/xiaoyu/models/item/changhong_bow_pulling_0.json')
Check "bow model shipped (pulling_1)" ($names -contains 'assets/xiaoyu/models/item/changhong_bow_pulling_1.json')
Check "bow model shipped (pulling_2)" ($names -contains 'assets/xiaoyu/models/item/changhong_bow_pulling_2.json')
Check "XiaoyuInstincts packaged" ($names -contains 'net/xiaoyu/addon/client/XiaoyuInstincts.class')
Check "XiaoyuItemTooltips packaged" ($names -contains 'net/xiaoyu/addon/client/XiaoyuItemTooltips.class')
Check "AddonEntities packaged" ($names -contains 'net/xiaoyu/addon/entity/AddonEntities.class')
Check "XianArrowEntity packaged" ($names -contains 'net/xiaoyu/addon/entity/XianArrowEntity.class')
Check "ChanghongBowItem packaged" ($names -contains 'net/xiaoyu/addon/item/ChanghongBowItem.class')
Check "XianArrowRenderer packaged" ($names -contains 'net/xiaoyu/addon/client/XianArrowRenderer.class')
Check "XiaoyuHudRenderer packaged" ($names -contains 'net/xiaoyu/addon/client/XiaoyuHudRenderer.class')
Check "moon-sun clock face texture shipped" ($names -contains 'assets/xiaoyu/textures/gui/moon_sun_clock.png')
# 2026-09-15 (author): the face was redrawn from the user's reference photo and needs the extra room,
# so prove the SHIPPED png really is 192x192 by reading the PNG IHDR out of the jar itself.
$clockEntry = $zip.GetEntry('assets/xiaoyu/textures/gui/moon_sun_clock.png')
$clockW = 0; $clockH = 0
if ($clockEntry) {
    $clockMs = New-Object IO.MemoryStream
    $clockSt = $clockEntry.Open(); $clockSt.CopyTo($clockMs); $clockSt.Close()
    $clockBytes = $clockMs.ToArray(); $clockMs.Dispose()
    if ($clockBytes.Length -gt 24) {
        $clockW = ($clockBytes[16] -shl 24) + ($clockBytes[17] -shl 16) + ($clockBytes[18] -shl 8) + $clockBytes[19]
        $clockH = ($clockBytes[20] -shl 24) + ($clockBytes[21] -shl 16) + ($clockBytes[22] -shl 8) + $clockBytes[23]
    }
}
Check "clock face PNG is 192x192 (IHDR read from the jar)" (($clockW -eq 192) -and ($clockH -eq 192))
Check "plus-bow (Enhanced) model shipped" ($names -contains 'assets/xiaoyu/models/item/changhong_bow_plus.json')
Check "sounds.json shipped" ($names -contains 'assets/xiaoyu/sounds.json')
Check "sound: moon_sun_end_bell.ogg shipped" ($names -contains 'assets/xiaoyu/sounds/moon_sun_end_bell.ogg')
Check "sound: moon_sun_tick.ogg shipped" ($names -contains 'assets/xiaoyu/sounds/moon_sun_tick.ogg')
Check "sound: changhong_bow_shot.ogg shipped" ($names -contains 'assets/xiaoyu/sounds/changhong_bow_shot.ogg')
# 2026-09-16 (author): the sound played the moment the G skill is pressed is now the background audio of a
# new video they supplied. The clock's GEAR sound (moon_sun_tick) and BELL (moon_sun_end_bell) must not move.
Check "sound: moon_sun_cast.ogg shipped (new G-press sound)" ($names -contains 'assets/xiaoyu/sounds/moon_sun_cast.ogg')
$castEntry = $zip.GetEntry('assets/xiaoyu/sounds/moon_sun_cast.ogg')
$castMagic = ''
if ($castEntry) {
    $castStream = $castEntry.Open()
    $castHead = New-Object byte[] 4
    $null = $castStream.Read($castHead, 0, 4)
    $castStream.Close()
    $castMagic = [Text.Encoding]::ASCII.GetString($castHead)
}
Check "sound: moon_sun_cast.ogg is a real Ogg stream (magic 'OggS', > 8 KB)" `
    (($castMagic -eq 'OggS') -and ($castEntry.Length -gt 8000))
Check "AddonSounds packaged" ($names -contains 'net/xiaoyu/addon/sound/AddonSounds.class')
Check "XiaoyuClientSounds packaged" ($names -contains 'net/xiaoyu/addon/client/XiaoyuClientSounds.class')
Check "XiaoyuBowOrientation packaged" ($names -contains 'net/xiaoyu/addon/client/XiaoyuBowOrientation.class')
Check "XiaoyuBowAdjust packaged (live in-hand pose adjuster)" ($names -contains 'net/xiaoyu/addon/client/XiaoyuBowAdjust.class')
Check "XiaoyuBowModel packaged (baked-model wrapper)" ($names -contains 'net/xiaoyu/addon/client/XiaoyuBowModel.class')
$bowVariantModels = @($names | Where-Object { $_ -match '^assets/xiaoyu/models/item/changhong_bow_o[0-5](_pulling_[012])?\.json$' })
Check "models: 24 orientation variants shipped (6 poses x 4 draw states)" ($bowVariantModels.Count -eq 24)
Check "AddonSpawnInfoConfig packaged" ($names -contains 'net/xiaoyu/addon/role/config/AddonSpawnInfoConfig.class')
Check "AddonEggGate removed from jar (egg identity dropped)" (-not ($names -contains 'net/xiaoyu/addon/role/AddonEggGate.class'))
Check "bow texture shipped (png)" ($names -contains 'assets/xiaoyu/textures/item/changhong_bow.png')
Check "jar: awakening music file shipped (ogg)" ($names -contains 'assets/xiaoyu/sounds/changhong_awaken_music.ogg')
$sjEntry = $zip.GetEntry('assets/xiaoyu/sounds.json')
$sj = ''
if ($sjEntry) { $srj = New-Object IO.StreamReader($sjEntry.Open(), [Text.Encoding]::UTF8); $sj = $srj.ReadToEnd(); $srj.Close() }
Check "sounds.json: awakening music event is registered namespace-qualified" ($sj -match '"xiaoyu:changhong_awaken_music"')
# 2026-10-21: Taiyuan round-start music, copied from the source mod's DIO pattern
# (NRGameStateEvents: if the role exists, 8s later play to every player).
$spawnMusicSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\action\TaiyuanSpawnMusic.java')
Check "sound: taiyuan_spawn_music event registered" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\sound\AddonSounds.java')) `
        -match 'TAIYUAN_SPAWN_MUSIC')
Check "sound: taiyuan_spawn_music listed in sounds.json" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\assets\xiaoyu\sounds.json')) `
        -match 'taiyuan_spawn_music')
Check "sound: ogg asset shipped" `
    (Test-Path (Join-Path $env:V_ADDON 'src\main\resources\assets\xiaoyu\sounds\taiyuan_spawn_music.ogg'))
Check "sound: played at round start after an 8s delay (DIO parity)" `
    (($spawnMusicSrc -match 'OnGameTrueStarted') -and `
     ($spawnMusicSrc -match '20 \* 8') -and `
     ($spawnMusicSrc -match 'playNotifySound'))
Check "sound: taiyuan_realm_enter event registered" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\sound\AddonSounds.java')) `
        -match 'TAIYUAN_REALM_ENTER')
Check "sound: taiyuan_realm_enter listed in sounds.json" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\assets\xiaoyu\sounds.json')) `
        -match 'taiyuan_realm_enter')
Check "sound: realm enter ogg shipped" `
    (Test-Path (Join-Path $env:V_ADDON 'src\main\resources\assets\xiaoyu\sounds\taiyuan_realm_enter.ogg'))
$realmSoundSrc = Get-JavaCodeOnly (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java'))
$frenzySrc = Get-JavaCodeOnly (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\action\TaiyuanSkills.java'))
Check "sound: taiyuan_frenzy event registered" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\sound\AddonSounds.java')) `
        -match 'TAIYUAN_FRENZY')
Check "sound: taiyuan_frenzy ogg shipped and streamed" `
    ((Test-Path (Join-Path $env:V_ADDON 'src\main\resources\assets\xiaoyu\sounds\taiyuan_frenzy.ogg')) -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\assets\xiaoyu\sounds.json')) -match 'taiyuan_frenzy'))
# 2026-10-21 (option B): mute the source mod's global psycho drone while the local player is
# a frenzied taiyuan, so the new taiyuan_frenzy sound is not layered with it.
$droneMixin = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\client\MutePsychoDroneMixin.java')
Check "sound: psycho drone muted for a frenzied taiyuan" `
    (($droneMixin -match 'ambient\.psycho_drone') -and `
     ($droneMixin -match 'isLocalPlayerTaiyuan') -and `
     ($droneMixin -match 'getPsychoTicks\(\) > 0'))
Check "sound: drone mute mixin registered (optional config, cannot crash the client)" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\xiaoyu.client.optional.mixins.json')) `
        -match 'MutePsychoDroneMixin') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\fabric.mod.json')) `
        -match 'xiaoyu\.client\.optional\.mixins\.json'))
# 2026-10-22: Taiyuan voice during possession only reaches the possessed host (pelican pattern).
$voiceMixin = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\VoiceIsolationMixin.java')
# 2026-10-22: two root causes found from the server log
#  (1) skin only synced to the owner: RoleComponent#shouldSyncWith defaults to owner-only and
#      SkinSplitPersonalityComponent does not override it -> we override it to true (like morphling).
#  (2) some deaths bypass GameUtils.killPlayer entirely (duel / external plugin) -> Player#die guard.
$skinBroadcastMixin = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\SkinBroadcastMixin.java')
$deathGuardMixin = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\TaiyuanDeathGuardMixin.java')
Check "skin: component now syncs to every player (overrides shouldSyncWith)" `
    (($skinBroadcastMixin -match 'shouldSyncWith') -and `
     ($skinBroadcastMixin -match 'return true'))
Check "death: bypassing death paths still turn taiyuan into a wraith" `
    (($deathGuardMixin -match 'ServerPlayer\.class') -and `
     ($deathGuardMixin -match 'enterGhost') -and `
     ($deathGuardMixin -match 'isReallyDying'))
Check "death: the first bypassed lethal hit is eaten by the shield" `
    (($deathGuardMixin -match 'hasActiveShield') -and `
     ($deathGuardMixin -match 'consumeOneShield'))
Check "death: real-death flow is never intercepted" `
    ($deathGuardMixin -match 'isReallyDying\(self\)')# 2026-10-23: mirror the pelican - cancel the default broadcast in paranoidEvent and re-send a
# locational packet whose source is the RECEIVER's own position, so the host always hears it.
# 2026-10-24: remove realm trail / wraith black particles (too visible), realm Speed III,
# 15s possess cooldown after realm, Y exits realm early, blackout moves last in shop.
# 2026-10-24: a possessed host must not be able to type in chat (otherwise the puppet owner is
# exposed / can ask for help). CHAT_BAN is the official effect the pelican uses for swallowed players.
Check "taiyuan/youhun: possessed host is chat-banned (and restored on release)" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match 'reconcileHostChat') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match '(?s)muteHost\(host\)') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\YouhunMechanics.java')) -match 'isHeldHost') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\AddonEvents.java')) -match 'reconcileHostChat'))
Check "taiyuan: realm trail + wraith black particles are REMOVED" `
    ((-not ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match 'realmTrail\(player')) -and `
     (-not ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\YouhunMechanics.java')) -match 'drawBlackParticles')))
# 2026-10-24: frenzy (ultimate) is gated by ENERGY ONLY - the old 30s skill cooldown after the
# otherworld ended is gone (user request). Possess cooldown (15s) stays.
Check "taiyuan: no skill cooldown after the otherworld (frenzy = energy only)" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match '(?s)endRealm.{0,900}?setSkillCooldownTicks\(0\)') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\state\TaiyuanRoleData.java')) -match '(?s)canUseUltimate.{0,200}?energy >= ULT_COST'))
Check "taiyuan: realm grants Speed III and applies a 15s possess cooldown" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match 'MOVEMENT_SPEED, ticks, 2') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match 'setPossessCooldownTicks\(Math\.max\(data\.getPossessCooldownTicks\(\), 15 \* 20\)\)'))
Check "taiyuan: Y key leaves the otherworld early" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\TaiyuanControlKeys.java')) -match 'GLFW_KEY_Y') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\TaiyuanEvents.java')) -match '(?s)State\.REALM\) \{.{0,200}?endRealm'))
Check "taiyuan: blackout item is the LAST shop entry" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\action\TaiyuanShop.java')) -match '(?s)LOCKPICK\.getDefaultInstance\(\).{0,200}?BLACKOUT')
Check "voice: possessed voice is rerouted to the host like the pelican" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\VoiceIsolationMixin.java')) -match 'paranoidEvent') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\VoiceIsolationMixin.java')) -match 'sendLocationalSoundPacketTo'))
Check "voice: possession keeps the pair connected (partner traffic allowed)" `
    ($voiceMixin -match '(?s)boolean partners = .{0,200}?cir\.setReturnValue\(false\)')
Check "voice: speaking inside a possession pair stays private to the partner" `
    ($voiceMixin -match '(?s)if \(senderPartner != null\) \{.{0,160}?cir\.setReturnValue\(true\)')
# 2026-11-07: a possessed hearer could still hear dead players' mics, because the
# source mod's dead<->spectator rule is bypassed by PossessingAliveCheckMixin.
# Both directions are now hard-banned; only the paired host is still allowed.
Check "voice: possessed hearer bans dead speakers (and the reverse)" `
    (($voiceMixin -match 'listen\(open\)') -and `
     ($voiceMixin -match 'ban\(dead->possessor\)') -and `
     ($voiceMixin -match 'ban\(possessor->dead\)'))
Check "voice: common mixin config registered" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\fabric.mod.json')) -match 'xiaoyu\.mixins\.json') -and `
     (Test-Path (Join-Path $env:V_ADDON 'src\main\resources\xiaoyu.mixins.json')))
# 2026-10-22: possession body must be untargetable. Client side = isPickable false (crosshair pick),
# server side = interact/attack guard (covers other mods / hacked clients / late sync).
Check "taiyuan: untargetable mixin is packaged + registered in the COMMON config" `
    (($names -contains 'net/xiaoyu/addon/mixin/UntargetableWhileHeldMixin.class') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\xiaoyu.mixins.json')) -match 'UntargetableWhileHeldMixin'))
$tyMechEarly = Get-JavaCodeOnly (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java'))
Check "taiyuan: possession shrinks the hitbox like Amon (SCALE x0.45, restored)" `
    ((($tyMechEarly -match 'Attributes\.SCALE') -and ($tyMechEarly -match '0\.45D')) -and `
     ($tyMechEarly -match 'restorePossessionScale'))
$tyEvtEarly = Get-JavaCodeOnly (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\TaiyuanEvents.java'))
Check "taiyuan: possession body is rejected server-side (use + attack events)" `
    ((([regex]::Matches($tyEvtEarly, 'isUntouchableTaiyuan')).Count -ge 3) -and `
     ($tyEvtEarly -match 'UseEntityCallback') -and ($tyEvtEarly -match 'AttackEntityCallback'))
Check "voice: possessed voice always leaves the hidden spectators voice group" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match 'VoiceGroupCompat\.leaveGroup') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\compat\VoiceGroupCompat.java')) -match 'TrainVoicePlugin'))Check "sound: drone mute only targets SoundManager#play" `
    (($droneMixin -match '@Mixin\(SoundManager\.class\)') -and ($droneMixin -match 'method = "play"'))Check "sound: frenzy sound only fires from the taiyuan ultimate path" `
    (($frenzySrc -match 'startPsycho\(\)') -and ($frenzySrc -match 'broadcastFrenzySound\(player\)'))Check "sound: entering the otherworld plays it for everyone" `
    (($realmSoundSrc -match 'broadcastRealmEnter') -and `
     ($realmSoundSrc -match 'ClientboundSoundPacket'))
Check "sound: played for every player, not just the role owner" `
    ($spawnMusicSrc -match 'getPlayerList\(\)\.getPlayers\(\)')Check "sounds.json: awakening music event carries a subtitle key" ($sj -match '"subtitles\.xiaoyu\.changhong_awaken_music"')
Check "sounds.json: cast event is registered namespace-qualified" ($sj -match '"xiaoyu:moon_sun_cast"')
Check "sounds.json: cast event carries a subtitle key" ($sj -match '"subtitles\.xiaoyu\.moon_sun_cast"')
Check "sounds.json: the clock's gear + end bell events are untouched" `
    (($sj -match '"xiaoyu:moon_sun_tick"') -and ($sj -match '"xiaoyu:moon_sun_end_bell"'))
Check "xian arrow item model shipped" ($names -contains 'assets/xiaoyu/models/item/xian_arrow.json')
Check "xian arrow item texture shipped" ($names -contains 'assets/xiaoyu/textures/item/xian_arrow.png')
Check "xian arrow ENTITY texture shipped" ($names -contains 'assets/xiaoyu/textures/entity/projectiles/xian_arrow.png')

# Yaoji's mixin config CONTENTS (assert the three mixins are actually registered, not just "file present")
$fmjExtraMixins = ''
$mixinsEntry = $zip.GetEntry('xiaoyu.client.mixins.json')
if ($mixinsEntry) {
  $mr = New-Object IO.StreamReader($mixinsEntry.Open()); $fmjExtraMixins = $mr.ReadToEnd(); $mr.Close()
}

# ---- Yaoji (second role, 2026-10-16) ----
Check "yaoji: role class packaged" ($names -contains 'net/xiaoyu/addon/role/catalog/YaqiRoles.class')
Check "yaoji: shop class packaged" ($names -contains 'net/xiaoyu/addon/role/action/YaqiShop.class')
Check "yaoji: role data packaged" ($names -contains 'net/xiaoyu/addon/role/state/YaqiRoleData.class')
Check "yaoji: animal state table packaged" ($names -contains 'net/xiaoyu/addon/role/state/YaqiAnimalState.class')
Check "yaoji: animal form enum packaged" ($names -contains 'net/xiaoyu/addon/role/state/AnimalForm.class')
Check "yaoji: events packaged" ($names -contains 'net/xiaoyu/addon/event/YaqiEvents.class')
Check "yaoji: animal sync payload packaged" ($names -contains 'net/xiaoyu/addon/network/YaqiAnimalSyncPayload.class')
Check "yaoji: transform request payload packaged" ($names -contains 'net/xiaoyu/addon/network/YaqiTransformC2SPacket.class')
Check "yaoji: animal disguise renderer packaged" ($names -contains 'net/xiaoyu/addon/client/AnimalDisguiseRenderer.class')
Check "yaoji: player head widget packaged" ($names -contains 'net/xiaoyu/addon/client/YaqiPlayerHeadWidget.class')
# The two (and only two) client mixins this project allows, plus the accessor they need.
Check "yaoji: PlayerRenderer mixin packaged" ($names -contains 'net/xiaoyu/addon/mixin/client/AnimalDisguiseRenderMixin.class')
# lether_pig (source mod) injects at the SAME point (PlayerRenderer.render @ HEAD, cancellable) and its
# pig form is PASSIVE (role-based), so it stays active while yaoji temporarily animalises that player.
# Whoever runs first and cancels wins => we must sit ABOVE it (source mod uses the default 1000).
$disguiseMixin = & $javap -v -p -cp $jar 'net.xiaoyu.addon.mixin.client.AnimalDisguiseRenderMixin' 2>&1 | Out-String
Check "yaoji: animal render mixin has priority=1500 (wins the render race vs leather_pig)" `
    ($disguiseMixin -match 'priority=1500')
Check "yaoji: inventory grid mixin packaged" ($names -contains 'net/xiaoyu/addon/mixin/client/InventoryPlayerGridMixin.class')
Check "yaoji: addRenderableWidget accessor mixin packaged" ($names -contains 'net/xiaoyu/addon/mixin/client/ScreenInvoker.class')
Check "yaoji: client mixin config shipped" ($names -contains 'xiaoyu.client.mixins.json')
Check "yaoji: mixin config lists both mixins + accessor" `
    (($fmjExtraMixins -match 'AnimalDisguiseRenderMixin') -and ($fmjExtraMixins -match 'InventoryPlayerGridMixin') -and ($fmjExtraMixins -match 'ScreenInvoker'))
# 2026-10-22: the frenzy drone mute was written but NEVER registered in the client config,
# so taiyuan_frenzy stacked on top of the official ambient.psycho_drone (two tracks at once).
Check "taiyuan: frenzy drone mute mixin is REGISTERED in the client config" `
    ($fmjExtraMixins -match 'MutePsychoDroneMixin')
Check "taiyuan: drone mute targets SoundManager.play (the official ambience route)" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\client\MutePsychoDroneMixin.java')) -match '(?s)Mixin\(SoundManager\.class\).{0,400}?method = "play"')
# 2026-10-25: the mark box never showed on ghost / candle bearer / prankster / gambler.
# Root cause is NOT the target-side beSeenInstinctType: the official mod's own common-before listener
# (RoleInstinctRegister#registerNormalLogic) returns disallow() for those four roles, and the event
# dispatcher honours the FIRST non-pass result, so a later-registered listener never runs.
# The event API has no priority knob => we answer at getCommonAliveInstinct's HEAD instead.
Check "taiyuan: marked-highlight mixin is REGISTERED in the client config" `
    ($fmjExtraMixins -match 'MarkedHighlightMixin')
Check "taiyuan: marked-highlight mixin cancels getCommonAliveInstinct at HEAD" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\client\MarkedHighlightMixin.java')) -match '(?s)getCommonAliveInstinct.{0,160}?HEAD.{0,80}?cancellable')
# 2026-10-24: possession runs in GameType.SPECTATOR, so the client helper
# SREClient.isPlayerSpectatingOrCreative() returned true and every spectator-only render
# (role name above the head, body name/killer, magician disguise, instinct) leaked identities
# to the possessing taiyuan. The mixin must be registered AND must gate on possession.
$spectatorMixin = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\client\SpectatorVisionWhilePossessingMixin.java')
Check "taiyuan: spectator identity leak mixin packaged" ($names -contains 'net/xiaoyu/addon/mixin/client/SpectatorVisionWhilePossessingMixin.class')
Check "taiyuan: spectator identity leak mixin is REGISTERED in the client config" `
    ($fmjExtraMixins -match 'SpectatorVisionWhilePossessingMixin')
Check "taiyuan: spectator leak mixin targets SREClient.isPlayerSpectatingOrCreative and gates on possession" `
    (($spectatorMixin -match 'Mixin\(SREClient\.class\)') -and `
     ($spectatorMixin -match 'method = "isPlayerSpectatingOrCreative"') -and `
     ($spectatorMixin -match 'isPossessingLocal\(\)') -and `
     ($spectatorMixin -match 'setReturnValue\(false\)'))
# 2026-10-25: PossessingAliveCheckMixin is a COMMON mixin and gates on isPossessingBody(Entity),
# which requires ServerPlayer => always false on the client (LocalPlayer). So GameUtils'
# spectator checks still said "spectator" while possessing, leaking the 8-block crosshair name
# range and the target's modifier tags in RoleNameRenderer. A CLIENT-ONLY mixin patches the
# GameUtils path (server-side death/win/voice logic stays untouched).
$gameUtilsSpectatorMixin = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\client\PossessingNotSpectatorClientMixin.java')
Check "taiyuan: client-side GameUtils spectator gate packaged" `
    ($names -contains 'net/xiaoyu/addon/mixin/client/PossessingNotSpectatorClientMixin.class')
Check "taiyuan: client-side GameUtils spectator gate is REGISTERED in the client config" `
    ($fmjExtraMixins -match 'PossessingNotSpectatorClientMixin')
Check "taiyuan: client-side GameUtils spectator gate targets the IgnoreShitSplit check" `
    (($gameUtilsSpectatorMixin -match 'Mixin\(GameUtils\.class\)') -and `
     ($gameUtilsSpectatorMixin -match 'method = "isPlayerSpectatingOrCreativeIgnoreShitSplit"') -and `
     ($gameUtilsSpectatorMixin -match 'client\.player == player') -and `
     ($gameUtilsSpectatorMixin -match 'isPossessingLocal\(\)'))

# ---- "new item, never a vanilla override" guarantees (user explicitly requires a NEW item) ----
Check "item: NO vanilla resource overrides (0 entries under assets/minecraft/)" (@($names | Where-Object { $_ -like 'assets/minecraft/*' }).Count -eq 0)
# 4 source models (base + 3 draw states) + 24 orientation variants (6 poses x 4 draw states)
# + 1 copy for the shop's "Enhanced" bow (changhong_bow_plus.json) = 29
Check "item: bow models all live in the addon namespace (29 files)" (@($names | Where-Object { $_ -like 'assets/xiaoyu/models/item/changhong_bow*.json' }).Count -eq 29)
$bowEntry = $zip.GetEntry('assets/xiaoyu/models/item/changhong_bow.json')
$bowModel = ''
if ($bowEntry) { $br = New-Object IO.StreamReader($bowEntry.Open()); $bowModel = $br.ReadToEnd(); $br.Close() }
Check "capture non-empty: changhong_bow model json" ($bowModel.Length -gt 1000)
Check "item: model texture is the addon texture (not minecraft:item/bow)" ($bowModel -match '"xiaoyu:item/changhong_bow"')
# the base model now dispatches to the orientation variants instead of the old plain pulling models
# (count first, assert second: chained parens around @(...).Count is how a one-char slip kills the file)
$ovDispatch = @([regex]::Matches($bowModel, '"xiaoyu:item/changhong_bow_o[0-5]_pulling_2"')).Count
Check "item: model draw-state overrides dispatch to all 6 poses (6 x pulling_2)" ($ovDispatch -eq 6)
Check "item: overrides reference the first and the LAST pose (o0 and o5)" `
    (($bowModel -match '"xiaoyu:item/changhong_bow_o0"') -and ($bowModel -match '"xiaoyu:item/changhong_bow_o5"'))

$e = $zip.GetEntry('fabric.mod.json'); $r = New-Object IO.StreamReader($e.Open()); $fmj = $r.ReadToEnd(); $r.Close()
Check "mod id = xiaoyu" ($fmj -match '"id"\s*:\s*"xiaoyu"')
Check "version = 1.0.0" ($fmj -match '"version"\s*:\s*"1\.0\.0"')
Check "minecraft = 1.21.1 expanded" ($fmj -match '"minecraft"\s*:\s*"1\.21\.1"')
Check "loader gate matches habitrain_core (>=0.18.2)" ($fmj -match '"fabricloader"\s*:\s*">=0\.18\.2"')
Check "depends starrailexpress" ($fmj -match '"starrailexpress"\s*:\s*"~4\.3\.0"')
Check "depends habitrain_core (role extension API v2 host, >=2.0.39)" ($fmj -match '"habitrain_core"\s*:\s*">=2\.0\.39"')
Check "no unresolved template" (-not ($fmj -match '\$\{'))
Check "main entrypoint wired" ($fmj -match 'net\.xiaoyu\.addon\.XiaoyuAddon')
Check "client entrypoint wired" ($fmj -match 'net\.xiaoyu\.addon\.client\.XiaoyuAddonClient')
# Managed registration: the role is declared through habitrain_core's role-extension entrypoint,
# NOT through a direct TMMRoles.registerRole() call in the mod initializer.
Check "habitrain:role_extensions entrypoint wired" `
    ($fmj -match '"habitrain:role_extensions"\s*:\s*\[\s*"net\.xiaoyu\.addon\.role\.catalog\.HabitrainRoleProvider"')

$zh = $zip.GetEntry('assets/xiaoyu/lang/zh_cn.json'); $r2 = New-Object IO.StreamReader($zh.Open()); $zhText = $r2.ReadToEnd(); $r2.Close()
$en = $zip.GetEntry('assets/xiaoyu/lang/en_us.json'); $r3 = New-Object IO.StreamReader($en.Open()); $enText = $r3.ReadToEnd(); $r3.Close()
$zhOk = $false; $enOk = $false
try { $null = $zhText | ConvertFrom-Json; $zhOk = $true } catch {}
try { $null = $enText | ConvertFrom-Json; $enOk = $true } catch {}
Check "zh_cn.json parses" $zhOk
Check "en_us.json parses" $enOk

$expectedKeys = @(
  'announcement.star.role.changhong_xian',
  'announcement.star.goals.changhong_xian',
  'info.screen.roleid.changhong_xian',
  'info.screen.roleid.changhong_xian.simple',
  'skill.xiaoyu.changhong.moon_sun_wheel',
  'item.xiaoyu.changhong_bow',
  'item.xiaoyu.changhong_bow.desc',
  'item.xiaoyu.xian_arrow',
  'item.xiaoyu.poison_arrow',
  'item_group.xiaoyu.changhong_tab',
  'message.xiaoyu.changhong.moon_sun_wheel',
  'message.xiaoyu.changhong.awaken_unlocked',
  'message.xiaoyu.changhong.awaken_locked'
)
foreach ($k in $expectedKeys) {
  $inZh = ($zhText -match [regex]::Escape($k)); $inEn = ($enText -match [regex]::Escape($k))
  Check "lang key in BOTH files: $k" ($inZh -and $inEn)
}
Check "stale demo keys removed from zh_cn" (-not ($zhText -match 'xiaoyu_demo'))
Check "stale demo keys removed from en_us" (-not ($enText -match 'xiaoyu_demo'))

# ---- i18n completeness: every translation-key-looking string literal in the sources must exist in BOTH lang files ----
# So "wrote new code but forgot the lang file" turns red immediately - no manual cross-checking needed.
# NOTE: matching key-shaped literals (not only Component.translatable(...)) matters, because skill name
# keys are passed as the 2nd arg of RoleSkill.skill(id, "skill....", handler) and never reach translatable().
if ($env:V_ADDON) {
  $srcJava = Get-ChildItem -LiteralPath (Join-Path $env:V_ADDON 'src\main\java') -Recurse -File -Filter '*.java'
  $keys = @{}
  $keyPattern = '"((?:skill|item|item_group|message|info|announcement|entity|effect|death_reason)\.[a-zA-Z0-9_.]+)"'
  foreach ($f in $srcJava) {
    $txt = Read-Utf8 $f.FullName
    foreach ($m in [regex]::Matches($txt, $keyPattern)) { $keys[$m.Groups[1].Value] = $true }
  }
  Check "i18n: extracted key-shaped literals from sources (>= 8)" ($keys.Count -ge 8)
  # Some keys are built at runtime as "<prefix>" + <suffix>, so the extractor sees the PREFIX as if it
  # were a whole key (e.g. "message.xiaoyu.yaqi.animal." + form.key()). For those we must not demand an
  # exact literal match; instead demand that BOTH langs actually define at least one key under it
  # (and, for the animal forms, all four of them).
  $yaqiAnimalPrefix = 'message.xiaoyu.yaoji.animal.'
  foreach ($k in ($keys.Keys | Sort-Object)) {
    if ($k -eq $yaqiAnimalPrefix) {
      foreach ($suffix in @('chicken', 'pig', 'cat', 'dog')) {
        $needle = [regex]::Escape('"' + $yaqiAnimalPrefix + $suffix + '"')
        Check "i18n: both langs have: $($yaqiAnimalPrefix)$suffix" `
            (($zhText -match $needle) -and ($enText -match $needle))
      }
      continue
    }
    $needle = [regex]::Escape('"' + $k + '"')
    Check "i18n: both langs have: $k" (($zhText -match $needle) -and ($enText -match $needle))
  }

  # ---- lore text supplied by the author (role intro / settings panel / story panel) ----
  # The source mod renders these three panels only when the key exists, and builds the key as
  #   "star.story." + type + "." + path      (RoleIntroduceScreen.java:1461)
  #   "star.settings." + type + "." + path   (RoleIntroduceScreen.java:1485)
  #   "info.screen.roleid." + path           (SRERole.getDescription(), SRERole.java:1640-1647)
  foreach ($k in @('star.settings.role.changhong_xian', 'star.story.role.changhong_xian')) {
    $needle = [regex]::Escape('"' + $k + '"')
    Check "i18n: both langs have: $k" (($zhText -match $needle) -and ($enText -match $needle))
  }
  # Yaoji's three lore panels must ALSO exist in both languages - these keys are what make the
  # settings / story tabs render at all (RoleIntroduceScreen uses Language.has(key) as the switch),
  # and they must be substantive, not a one-word placeholder.
  foreach ($k in @('star.settings.role.yaoji', 'star.story.role.yaoji', 'info.screen.roleid.yaoji',
                   'info.screen.roleid.yaoji.simple', 'announcement.star.role.yaoji',
                   'announcement.star.goals.yaoji')) {
    $needle = [regex]::Escape('"' + $k + '"')
    Check "i18n: both langs have: $k" (($zhText -match $needle) -and ($enText -match $needle))
  }
  # The settings panel is a plain text dump; a 2-character value means "wrote the name and stopped".
  # NOTE: escape sequences, not CJK literals - this file must stay pure ASCII (PS 5.1 parses a
  # BOM-less file as ANSI, and a stray CJK byte corrupts the whole script).
  $cjkFaction = '\u9635\u8425'            # the faction label that precedes the colon
  $cjkIntro = '\u3010\u4ecb\u7ecd\u3011'  # [Introduction]
  $cjkSummary = '\u3010\u7b80\u4ecb\u3011' # [Summary]
  $cjkStory = '\u3010\u6545\u4e8b\u80cc\u666f\u3011' # [Background]
  $cjkSuccubusStory = '\u6ca1\u6709\u4eba\u89c1\u8fc7\u5996\u59ec\u771f\u6b63\u7684\u6a21\u6837' # opening line of the story
  $yaojiSettings = [regex]::Match($zhText, '"star\.settings\.role\.yaoji"\s*:\s*"((?:[^"\\]|\\.)*)"')
  Check "lore: yaoji settings panel is substantive (>= 100 chars, has faction line)" `
      ($yaojiSettings.Success -and $yaojiSettings.Groups[1].Value.Length -ge 100 -and ($yaojiSettings.Groups[1].Value -match $cjkFaction))
  $yaojiIntro = [regex]::Match($zhText, '"info\.screen\.roleid\.yaoji"\s*:\s*"((?:[^"\\]|\\.)*)"')
  Check "lore: yaoji intro mirrors the source-mod 3-part layout (introduction/summary/background)" `
      ($yaojiIntro.Success -and ($yaojiIntro.Groups[1].Value -match $cjkIntro) -and ($yaojiIntro.Groups[1].Value -match $cjkSummary) -and ($yaojiIntro.Groups[1].Value -match $cjkStory))
  Check "lore: yaoji story panel carries the black-mist narrative" `
      ($zhText -match $cjkSuccubusStory)
  Check "lore: role intro embeds the story-background section (zh)" ($zhText -match '\u3010\u6545\u4e8b\u80cc\u666f\u3011')
  Check "lore: story panel carries the submitted text (zh)" `
      (($zhText -match '\u4e39\u9752\u5b97') -and ($zhText -match '\u5b88\u4e16\u95f4\u6b63\u9053\u6e05\u660e'))
  # The author wants the credit in the SUMMARY too, not only in the story panel -> it must appear
  # three times per role: role intro + settings-panel + story panel.
  # changhong_xian's submitter is Xu Changsheng; yaoji's is Aka (author, 2026-10-16).
  # (count first, assert second - keeps the parenthesis nesting trivial)
  $creditZh = @([regex]::Matches($zhText, '\uff08\u8bb8\u957f\u751f\s\u6295\u7a3f\uff09')).Count
  $creditEn = @([regex]::Matches($enText, [regex]::Escape('(Submitted by Xu Changsheng)'))).Count
  Check "capture: credit scan found something in both langs" (($creditZh -ge 1) -and ($creditEn -ge 1))
  Check "lore: changhong_xian credit in all three panels (zh, expect 3)" ($creditZh -eq 3)
  Check "lore: English credit mirrored in the same three places (expect 3)" ($creditEn -eq 3)
  # yaoji's submitter is Aka - also expected in all three panels, in both languages.
  $akaZh = @([regex]::Matches($zhText, '\uff08\u963f\u5361\s\u6295\u7a3f\uff09')).Count
  $akaEn = @([regex]::Matches($enText, [regex]::Escape('(Submitted by Aka)'))).Count
  Check "lore: yaoji credit (aka) in all three panels (zh, expect 3)" ($akaZh -eq 3)
  Check "lore: yaoji English credit mirrored in three places (expect 3)" ($akaEn -eq 3)
  # Guard against leftover escape literals: PowerShell's ConvertTo-Json turns CJK/apostrophes into
  # "\uXXXX" INSIDE the stored value, which the game renders literally. Both files must stay clean.
  Check "i18n: no literal backslash-u escapes left in either lang" `
      ((-not ($zhText -match '\\\\u[0-9a-fA-F]{4}')) -and (-not ($enText -match '\\\\u[0-9a-fA-F]{4}')))
  Check "lore: settings panel follows the source-mod layout (title/name/team)" `
      (($zhText -match '\u5de1\u4e16\u4ed9\u8005') -and ($zhText -match '\u9635\u8425\uff1a\u8b66\u957f'))
  Check "lore: English side fully translated (no CJK left in en_us)" (-not ($enText -match '[\u4e00-\u9fff]'))
} else {
  Write-Host "SKIP  i18n completeness (V_ADDON not set)"
}

# ---- every script under tools/ must stay pure ASCII (PS 5.1 decodes BOM-less files as ANSI; a stray CJK
# character in a comment can corrupt the parse). The wrapper pre-checks this too, because a script that
# fails to PARSE can never report it about itself.
if ($env:V_ADDON) {
  foreach ($f in (Get-ChildItem -LiteralPath (Join-Path $env:V_ADDON 'tools') -Filter '*.ps1' -File)) {
    $bytes = [IO.File]::ReadAllBytes($f.FullName)
    Check "tools script is pure ASCII: $($f.Name)" (@($bytes | Where-Object { $_ -gt 0x7F }).Count -eq 0)
  }
}
$zip.Dispose()

# ---------- 2. semantic assertions on the dev jar (named mappings -> readable javap) ----------
if (-not $jdTools) { Write-Host "SKIP  bytecode layer (javap/jar not found under $($env:V_JAVA21))" }
if ($jdTools) {
$extract = Join-Path $tmp ('xd_' + [guid]::NewGuid().ToString('N').Substring(0, 8))
New-Item -ItemType Directory -Force -Path $extract | Out-Null
Set-Location -LiteralPath $extract
& $jartool xf $dev 2>&1 | Out-Null

$roles = & $javap -p -c -cp $extract 'net.xiaoyu.addon.role.catalog.AddonRoles' 2>&1 | Out-String
Check "role: no special-map gate (it would bypass the egg gate)" (-not ($roles -match 'CAN_JUMP'))
Check "role: vigilante team (setVigilanteTeam)" ($roles -match 'setVigilanteTeam')
Check "role: revolver-pickup setter is CALLED (value not asserted by bytecode)" ($roles -match 'setCanPickUpRevolver')
Check "role: role data bound (setRoleData)" ($roles -match 'setRoleData')
Check "role: passive uses MobEffects.JUMP (NOT JUMP_BOOST)" (($roles -match 'MobEffects') -and ($roles -match '\.JUMP') -and (-not ($roles -match 'JUMP_BOOST')))
Check "role: passive duration 60s (sipush 1200)" ($roles -match 'sipush\s+1200')
Check "role: passive refresh threshold 100 ticks (bipush 100)" ($roles -match 'bipush\s+100')
Check "role: server tick hook (setServerGameTickEvent)" ($roles -match 'setServerGameTickEvent')
Check "role: special map role setter NOT called" (-not ($roles -match 'setSpecialMapRole'))
Check "role: bow/crossbow kill allowed (setCanKillWithBowAndCrossbow)" ($roles -match 'setCanKillWithBowAndCrossbow')
Check "role: auto money enabled (setCanAutoAddMoney)" ($roles -match 'setCanAutoAddMoney')
Check "role: not randomable by other roles" ($roles -match 'setCanBeRandomedByOtherRoles')

$roles1 = & $javap -p -c -cp $extract 'net.xiaoyu.addon.role.catalog.AddonRoles$1' 2>&1 | Out-String
Check "role: getDefaultItems overridden" ($roles1 -match 'getDefaultItems')
Check "role: initial item references AddonItems" ($roles1 -match 'AddonItems')
Check "role: shop override present (getShopEntries)" ($roles1 -match 'getShopEntries')
Check "role: poison-arrow price literal 75 (bipush 75)" ($roles1 -match 'bipush\s+75')
Check "role: shop entry built from AddonItems.poisonArrow" ($roles1 -match 'poisonArrow')

$shop = & $javap -p -c -cp $extract 'net.xiaoyu.addon.role.catalog.AddonRoles$1$1' 2>&1 | Out-String
Check "shop: onBuy overridden" ($shop -match 'onBuy')
Check "shop: hold-limit check via countItem" ($shop -match 'countItem')
Check "shop: grants item via insertStackInFreeSlot" ($shop -match 'insertStackInFreeSlot')

$skills = & $javap -p -c -cp $extract 'net.xiaoyu.addon.role.action.AddonSkills' 2>&1 | Out-String
Check "skill: unified RoleSkill used" ($skills -match 'RoleSkill')
# Two cooldowns now differ on purpose: the moon-sun wheel stays 80s (bipush), the awakening skill is 240s
# (user 2026-09-14) - and 240 does NOT fit in bipush, so it must show up as sipush. Asserting the wrong
# opcode would silently pass while the cooldown was never changed.
Check "skill: moon-sun wheel cooldown 80s (bipush 80)" ($skills -match 'bipush\s+80')
Check "skill: awakening cooldown 240s (sipush 240)" ($skills -match 'sipush\s+240')
Check "skill: bell broadcast (SoundEvents.BELL_RESONATE)" ($skills -match 'BELL_RESONATE')
# The wheel's reveal is the AUTHOR'S ORIGINAL behaviour: nearby targets glow and EVERYONE can see it
# (a "self-only green outline" version was rejected explicitly - do not change that).
# 2026-09-15 (author): it is now a FOLLOW AURA (10s, refreshed 5s per target), so the glow is applied
# from the per-role server tick hook in AddonRoles - the skill class no longer applies it itself.
Check "skill: aura glow effect lives in the role tick hook (MobEffects.GLOWING)" `
    (($roles -match 'GLOWING') -and ($roles -match 'addEffect'))
Check "skill: the skill class no longer applies the reveal (no GLOWING in its bytecode)" `
    (-not ($skills -match 'GLOWING'))
Check "skill: awakening plays the new music event (bytecode field reference)" ($skills -match 'CHANGHONG_AWAKEN_MUSIC')
# 2026-09-17 (author): "the awakening's sound effects must be heard by EVERY player, wherever they are".
# The three awakening sounds are now pushed per player (ClientboundSoundPacket) instead of riding the
# volume-limited playSound broadcast; the helper walks the level's players and wraps the SoundEvent
# into a registry Holder for the packet.
Check "skill: awakening sounds are per-player packets (ClientboundSoundPacket in bytecode)" ($skills -match 'ClientboundSoundPacket')
Check "skill: the packet holder is resolved from the sound-event registry (wrapAsHolder)" ($skills -match 'wrapAsHolder')
Check "skill: the global broadcaster iterates the level's players (ServerLevel.players)" ($skills -match 'ServerLevel\.players')
Check "skill: awakening title uses vanilla title packets (no custom packet needed)" `
    (($skills -match 'ClientboundSetTitleTextPacket') -and ($skills -match 'ClientboundSetTitlesAnimationPacket'))
$bowAdjust = & $javap -p -c -cp $dev 'net.xiaoyu.addon.client.XiaoyuBowAdjust' 2>&1 | Out-String
$bowWrapper = & $javap -p -c -cp $dev 'net.xiaoyu.addon.client.XiaoyuBowModel' 2>&1 | Out-String
Check "capture non-empty: XiaoyuBowAdjust javap" ($bowAdjust.Length -gt 500)
Check "bowpos: wraps the baked model via the model-loading plugin" `
    (($bowAdjust -match 'ModelLoadingPlugin') -and ($bowAdjust -match 'modifyModelAfterBake'))
Check "bowpos: builds a live ItemTransforms (applied every frame, no resource reload)" `
    (($bowAdjust -match 'ItemTransforms') -and ($bowAdjust -match 'ItemTransform'))
Check "bowpos: command surface (bowpos + target/dump + axis handling)" `
    (($bowAdjust -match 'bowpos') -and ($bowAdjust -match 'dump') -and ($bowAdjust -match 'axis'))
Check "bowpos: all four held contexts are addressable (1st/3rd x left/right)" `
    ((@([regex]::Matches($bowAdjust, 'FIRST_PERSON_|THIRD_PERSON_')).Count -ge 4))
Check "bowpos: persists to config/xiaoyu-bow-offset.txt" ($bowAdjust -match 'xiaoyu-bow-offset')
Check "bow wrapper: delegates every BakedModel abstract method (count >= 8)" `
    ((@([regex]::Matches($bowWrapper, '(getQuads|useAmbientOcclusion|isGui3d|usesBlockLight|isCustomRenderer|getParticleIcon|getOverrides|getTransforms)\(')).Count) -ge 8)
Check "bow wrapper: getOverrides survives the wrap (draw-state dispatch)" ($bowWrapper -match 'getOverrides')
Check "bow wrapper: getTransforms routes into the adjuster" ($bowWrapper -match 'XiaoyuBowAdjust')
$agentText = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuBowAdjust.java')
$clientInitTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuAddonClient.java')
Check "src: adjuster is wired into the client initializer" ($clientInitTxt -match 'XiaoyuBowAdjust\.register\(\)')
Check "src: offsets are ADDED to the model's own transform (never a replacement)" `
    (($agentText -match 'base\.rotation\.[xy] \+') -and ($agentText -match 'base\.translation\.[xy] \+') -and ($agentText -match 'base\.scale\.[xy] \*'))
Check "src: zero offset short-circuits (no allocation per frame while unused)" ($agentText -match 'if \(isNoop\(\)\)')
Check "skill: reads role data (RoleData.getNullable)" ($skills -match 'getNullable')
Check "skill: cast counter (addMoonSunCast)" ($skills -match 'addMoonSunCast')
Check "skill: skill id string shipped (moon_sun_wheel)" ($skills -match 'moon_sun_wheel')
Check "skill: the wheel's press sound still uses the level playSound path" ($skills -match 'playSound')
Check "skill: aura iterates the level players (role tick hook)" ($roles -match 'ServerLevel\.players')

$items = & $javap -p -c -cp $extract 'net.xiaoyu.addon.item.AddonItems' 2>&1 | Out-String
Check "item: own creative tab (FabricItemGroup/CreativeModeTab)" (($items -match 'FabricItemGroup') -or ($items -match 'CreativeModeTab'))
Check "item: tab entries injected (ItemGroupEvents)" ($items -match 'ItemGroupEvents')
Check "item: changhong bow is a BowItem" ($items -match 'BowItem')
Check "item: xian arrow registered" ($items -match 'xian_arrow')
Check "item: registered into BuiltInRegistries.ITEM" ($items -match 'BuiltInRegistries')
Check "item: changhong_bow id present" ($items -match 'changhong_bow')
Check "item: poison arrow factory uses POISON potion" ($items -match 'POISON')
Check "item: poison arrow name key shipped" ($items -match 'item\.xiaoyu\.poison_arrow')
Check "item: isPoisonArrow helper present" ($items -match 'isPoisonArrow')
Check "item: poison arrow max stack component set" ($items -match 'MAX_STACK_SIZE')

$data = & $javap -p -cp $extract 'net.xiaoyu.addon.role.state.ChanghongXianRoleData' 2>&1 | Out-String
Check "roledata: writeToSyncNbt overridden" ($data -match 'writeToSyncNbt')
Check "roledata: readFromSyncNbt overridden" ($data -match 'readFromSyncNbt')

# ---- yaoji skill cooldown must live in the SKILL DEFINITION, not in RoleData ----
# Bug fixed 2026-10-16: the mist skill was declared with cooldownSeconds(1) while a separate 100s timer
# lived in YaqiRoleData. The skill HUD reads SREAbilityPlayerComponent (fed by definition.cooldownTicks),
# so it showed "ready" the whole time even though the ability was unusable.
$yaqiData = & $javap -p -cp $extract 'net.xiaoyu.addon.role.state.YaqiRoleData' 2>&1 | Out-String
Check "yaoji: RoleData has NO mist cooldown field (single source of truth)" `
    (-not ($yaqiData -match 'MistCooldown|getMistCooldownTicks'))
Check "yaoji: RoleData still owns the transform cooldown" ($yaqiData -match 'getTransformCooldownTicks')

# Check the SOURCE + the DELIVERABLE jar, not $extract: the dev jar is a stale hand-made artifact in this
# project (see README), so bytecode-level source assertions must not rely on it.
$yaqiSkillsSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\action\YaqiSkills.java')
$yaqiSkillsCode = Get-JavaCodeOnly $yaqiSkillsSrc
Check "yaoji: mist skill declares cooldownSeconds(MIST_COOLDOWN_SECONDS)" `
    ($yaqiSkillsCode -match '\.cooldownSeconds\(MIST_COOLDOWN_SECONDS\)')
Check "yaoji: mist cooldown seconds = 100 (not a placeholder like 1)" `
    ($yaqiSkillsCode -match 'MIST_COOLDOWN_SECONDS\s*=\s*YaqiRoleData\.MIST_COOLDOWN_TICKS\s*/\s*20')
Check "yaoji: no leftover 1-second placeholder cooldown" `
    (-not ($yaqiSkillsCode -match '\.cooldownSeconds\(1\)'))
# Bytecode cross-check on the shipped jar: cooldownSeconds must receive 100 (bipush 100 right before it).
$yaqiSkillsJar = & $javap -p -c -cp $jar 'net.xiaoyu.addon.role.action.YaqiSkills' 2>&1 | Out-String
Check "yaoji: shipped jar passes 100 into RoleSkill.Builder.cooldownSeconds" `
    ($yaqiSkillsJar -match 'bipush\s+100\s*\r?\n\s*\d+:\s+invokevirtual.*cooldownSeconds')

# ---- yaoji avatar picker UI must reuse the SOURCE MOD's own pagination/appearance ----
# 2026-10-16: user asked for the exact Morphling look, plus killer-teammate marking. Asserting we
# delegate to the official helper (rather than hand-rolling a grid) is the only way to keep them
# from drifting apart, because that helper owns the 8-per-page layout and the pagination buttons.
$pickGridSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\client\InventoryPlayerGridMixin.java')
$pickGridCode = Get-JavaCodeOnly $pickGridSrc
Check "ui: player grid reuses the source mod's PlayerPaginationHelper" `
    ($pickGridCode -match 'PlayerPaginationHelper')
Check "ui: mixin implements ScreenWithChildren (how the official helper adds widgets)" `
    ($pickGridCode -match 'PlayerPaginationHelper\.ScreenWithChildren')
Check "ui: pagination text uses the official language keys" `
    (($pickGridCode -match '"hud\.pagination\.page"') -and ($pickGridCode -match '"hud\.pagination\.prev"') -and ($pickGridCode -match '"hud\.pagination\.next"'))

$headSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\YaqiPlayerHeadWidget.java')
$headCode = Get-JavaCodeOnly $headSrc
Check "ui: head widget uses the same POISON sprite backing as Morphling" `
    ($headCode -match 'ShopEntry\.Type\.POISON\.getTexture')
Check "ui: head widget draws the face at 16px like Morphling" `
    ($headCode -match 'PlayerFaceRenderer\.draw')
Check "ui: killer teammates are marked (source-mod visibility rule)" `
    (($headCode -match 'isVisibleKillerTeammate') -and ($headCode -match 'hud\.general\.killer_friend'))
Check "ui: dead players are marked" ($headCode -match 'hud\.general\.dead')
Check "ui: skin lookup is null-guarded (a null skin would crash the whole inventory screen)" `
    ($headCode -match 'DefaultPlayerSkin')
# Transform cooldown is drawn ON the avatar (2026-10-19), replacing the old chat message.
Check "ui: avatar reads the synced transform cooldown" `
    (($headCode -match 'getTransformCooldownTicks') -and ($headCode -match 'RoleData\.getNullable'))
Check "ui: cooldown state greys the avatar out (source-mod pattern)" `
    ($headCode -match 'setColor\(0\.25f,\s*0\.25f,\s*0\.25f,\s*0\.5f\)')
Check "ui: cooldown renders a grey-white progress bar" `
    ($headCode -match '0xFFE8E8E8')
Check "ui: fill colour is restored after greying (else the whole UI stays tinted)" `
    ($headCode -match 'setColor\(1f,\s*1f,\s*1f,\s*1f\)')
# The server must no longer spam a chat hint on cooldown - the avatar readout replaces it.
$eventsSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\YaqiEvents.java')
$eventsCode = Get-JavaCodeOnly $eventsSrc
Check "events: no chat message on transform cooldown (avatar readout replaced it)" `
    (-not ($eventsCode -match 'transform_cooling'))

$main = & $javap -p -c -cp $extract 'net.xiaoyu.addon.XiaoyuAddon' 2>&1 | Out-String
Check "main: registers items" ($main -match 'AddonItems')
Check "main: builds role skill definitions" ($main -match 'AddonSkills')
Check "main: registers events" ($main -match 'AddonEvents')
# The role itself is declared by the habitrain provider, which Core calls after this initializer.
# Guard against someone re-adding a direct TMMRoles.registerRole() call here.
Check "main: no direct TMMRoles.registerRole call" (-not ($main -match 'registerRole'))

$provider = & $javap -p -c -cp $extract 'net.xiaoyu.addon.role.catalog.HabitrainRoleProvider' 2>&1 | Out-String
Check "provider: implements RoleExtensionEntrypoint" ($provider -match 'RoleExtensionEntrypoint')
Check "provider: delegates to AddonRoles.registerViaHabitrain" ($provider -match 'registerViaHabitrain')
Check "provider: requiresClient() returns false (no managed client declarations)" ($provider -match 'requiresClient')

# ---- Yaoji source-level switches that bytecode alone cannot prove ----
$yaqiRolesPath = Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\catalog\YaqiRoles.java'
if (Test-Path -LiteralPath $yaqiRolesPath) {
  $yaqiRolesCode = Get-JavaCodeOnly (Read-Utf8 $yaqiRolesPath)
  # -1 means "no probability gate": SRERole.getRoundMaxCount() only rolls when chance >= 0,
  # so the role is simply handed to normal random assignment (author's choice 2026-10-16).
  Check "yaoji: spawn chance = -1 (no probability gate, normally randomised)" `
      ($yaqiRolesCode -match 'SPAWN_CHANCE_PER_TEN_THOUSAND\s*=\s*-1')
  Check "yaoji: chance wired to setDefaultEnableChance" `
      ($yaqiRolesCode -match '\.setDefaultEnableChance\(SPAWN_CHANCE_PER_TEN_THOUSAND\)')
  # NOTE: $yaqiRolesCode has comments stripped, so match the ARGUMENT ORDER of the NormalRole ctor
  # instead of the trailing comments: (id, color, isInnocent, canUseKiller, mood, sprint, seeTime)
  Check "yaoji: killer faction (isInnocent=false, canUseKiller=true)" `
      ($yaqiRolesCode -match 'new NormalRole\(\s*YAQI_ID,\s*ROLE_COLOR,\s*false,\s*true,')
  Check "yaoji: one spawn per round (setDefaultMax(1))" ($yaqiRolesCode -match '\.setDefaultMax\(1\)')
  # Stamina bar policy (user, 2026-10-19): killers NEVER show a stamina bar.
  # StaminaRenderer.java:79 only draws the bar when maxSprintTime > 0 AND < Integer.MAX_VALUE,
  # so "no bar" == Integer.MAX_VALUE (also means unlimited sprint, same as the source mod's killers).
  Check "yaoji: no stamina bar (maxSprintTime = Integer.MAX_VALUE, killer rule)" `
      (($yaqiRolesCode -match '\.maxSprintTime\(Integer\.MAX_VALUE\)') -and `
       ($yaqiRolesCode -match 'Integer\.MAX_VALUE,\s*//|Integer\.MAX_VALUE,'))
  Check "yaoji: does NOT use a finite sprint time (would draw the bar)" `
      (-not ($yaqiRolesCode -match 'CIVILIAN_MAX_SPRINT_TICKS'))
  # --- Source-mod killer perks (2026-10-20) ---
  # Blackout immunity and death-in-darkness immunity are AUTOMATIC for killers
  # (SREWorldBlackoutComponent:173 checks canUseKiller; SREGameWorldComponent:987 checks
  # isKillerTeam), so they must NOT be hardcoded here - we only assert the role stays a killer.
  Check "yaoji: blackout/darkness immunity relies on killer faction (no per-role hack)" `
      ((-not ($yaqiRolesCode -match 'setCanIgnoreBlackout')) -and `
       (-not ($yaqiRolesCode -match 'setDarknessImmune')))
  # Instinct night vision (36 source roles use it) + round timer visibility (every killer role has it).
  Check "yaoji: instinct night vision enabled (v2 visibility profile)" `
      ($yaqiRolesCode -match '\.instinctNightVision\(\)')
  Check "yaoji: instinct night vision applied on the SRE role too (playerFactory path)" `
      ($yaqiRolesCode -match '\.setCanUseInstinctAndNightVision\(true\)')
  Check "yaoji: can see the round timer (v2 profile)" `
      ($yaqiRolesCode -match '\.canSeeTime\(true\)')
  Check "yaoji: timer visibility applied on the SRE role too (playerFactory path)" `
      ($yaqiRolesCode -match '\.setCanSeeTime\(true\)')
  Check "yaoji: no specialMapRole -> not map limited" (-not ($yaqiRolesCode -match 'setSpecialMapRole'))
  Check "yaoji: NOT specialVigilante (so chance is not double-rolled)" `
      (-not ($yaqiRolesCode -match 'setSpecialVigilante'))
  # The transform cooldown lives in YaqiRoleData, not in a key-bound skill (it is triggered by clicking
  # an avatar in the inventory), so assert the tick constants there: 75s*20 = 1500 / 100s*20 = 2000.
  $yaqiDataSrc2 = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\state\YaqiRoleData.java')
  $yaqiDataCode2 = Get-JavaCodeOnly $yaqiDataSrc2
  Check "yaoji: transform cooldown = 75s (1500 ticks)" `
      ($yaqiDataCode2 -match 'TRANSFORM_COOLDOWN_TICKS\s*=\s*75\s*\*\s*20')
  Check "yaoji: mist cooldown unchanged at 100s (2000 ticks)" `
      ($yaqiDataCode2 -match 'MIST_COOLDOWN_TICKS\s*=\s*100\s*\*\s*20')
  # Domain price (user changed 400 -> 150 on 2026-10-17).
  $yaqiShopSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\action\YaqiShop.java')
  $yaqiShopCode = Get-JavaCodeOnly $yaqiShopSrc
  Check "yaoji: domain price = 150" ($yaqiShopCode -match 'DOMAIN_PRICE\s*=\s*150')
  Check "yaoji: domain entry charges DOMAIN_PRICE (not a hardcoded number)" `
      ($yaqiShopCode -match 'new io\.wifi\.starrailexpress\.util\.ShopEntry\(icon,\s*DOMAIN_PRICE')
} else {
  Write-Host "SKIP  yaoji source-level assertions (YaqiRoles.java not found)"
}

# ---- core 2.0.26 changed the inventory / player-selection UI ----
# InventoryShopLayoutAccess.centerY(screen) is the new anchor; PlayerPaginationHelper grids are
# shifted by core, so our hand-drawn hint text and the Taiyuan head row must use the same anchor.
$pickGrid = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\client\InventoryPlayerGridMixin.java')
Check "ui: head grid follows core 2.0.26 shop layout (InventoryShopLayoutAccess.centerY)" `
    ($pickGrid -match 'InventoryShopLayoutAccess\.centerY')
Check "ui: layout call is failure-guarded (older core still works)" `
    (($pickGrid -match 'catch \(Throwable') -and ($pickGrid -match 'this\.height - 32\) / 2'))
Check "ui: no hardcoded vanilla anchor left for the grid" `
    (-not ($pickGrid -match 'xiaoyu\$gridY\(int screenHeight\)'))
# ---- 2026-10-20: animal form is no longer invincible; item use is blocked without breaking doors ----
$yaqiEvtSrc2 = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\YaqiEvents.java')
$yaqiEvtCode2 = Get-JavaCodeOnly $yaqiEvtSrc2
Check "yaoji: animal form NO LONGER blocks death (invincibility removed)" `
    (-not ($yaqiEvtCode2 -match 'YaqiAnimalState\.isTransformed\(victim\)'))
# 2026-10-20: item use must be blocked ON THE CLIENT (no phantom cooldown, and attacks too),
# while block/entity interaction (doors, ghost possession) stays intact.
$gateSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuActionGate.java')
$actMixinSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\client\BlockedActionMixin.java')
Check "ui: client blocks useItem + attack (source-level, no phantom cooldown)" `
    (($actMixinSrc -match 'method = "useItem"') -and ($actMixinSrc -match 'method = "attack"'))
Check "ui: client gate covers animal form and all Taiyuan busy states" `
    (($gateSrc -match 'AnimalDisguiseRenderer\.isAnimal') -and `
     ($gateSrc -match 'POSSESSING, GHOST, GHOST_HOLD') -and ($gateSrc -match 'case REALM'))
Check "ui: smoke grenade stays usable in the otherworld" `
    (($gateSrc -match 'SMOKE_GRENADE') -and ($gateSrc -match 'case REALM -> !isSmoke'))
Check "ui: client action mixin registered" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\xiaoyu.client.mixins.json')) -match 'BlockedActionMixin')
Check "ui: does NOT block useItemOn / interact (doors + ghost possession preserved)" `
    (($actMixinSrc -notmatch 'method = "useItemOn"') -and ($actMixinSrc -notmatch 'method = "interact"'))Check "yaoji: animal form still blocks item use (UseItemCallback)" `
    (($yaqiEvtCode2 -match 'UseItemCallback') -and `
     ($yaqiEvtCode2 -match 'YaqiAnimalState\.isTransformed\(player\)'))
Check "yaoji: item ban does NOT rely on USED_BANED (that would also block doors)" `
    (-not ($yaqiEvtCode2 -match 'ModEffects\.USED_BANED'))
# ================= taiyuan shangqing (killer / possess) =================
$tyRolesSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\catalog\TaiyuanRoles.java')
$tyRolesCode = Get-JavaCodeOnly $tyRolesSrc
$tyDataSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\state\TaiyuanRoleData.java')
$tyDataCode = Get-JavaCodeOnly $tyDataSrc
$tyMechSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')
$tyMechCode = Get-JavaCodeOnly $tyMechSrc
$tyShopSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\action\TaiyuanShop.java')
$tyShopCode = Get-JavaCodeOnly $tyShopSrc
$tyEvtSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\TaiyuanEvents.java')
$tyEvtCode = Get-JavaCodeOnly $tyEvtSrc

Check "taiyuan: registered from AddonRoles" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\catalog\AddonRoles.java')) -match 'TaiyuanRoles\.register\(registrar\)')
Check "taiyuan: killer faction (isInnocent=false, canUseKiller=true)" `
    ($tyRolesCode -match 'new NormalRole\(\s*TAIYUAN_ID,\s*ROLE_COLOR,\s*false,\s*true,')
Check "taiyuan: no stamina bar (Integer.MAX_VALUE)" `
    ($tyRolesCode -match 'Integer\.MAX_VALUE')
Check "taiyuan: spawn chance -1 (no probability gate)" `
    ($tyRolesCode -match 'SPAWN_CHANCE_PER_TEN_THOUSAND\s*=\s*-1')
Check "taiyuan: one spawn per round" ($tyRolesCode -match '\.setDefaultMax\(1\)')
Check "taiyuan: mark limit = 3" ($tyDataCode -match 'MARK_LIMIT\s*=\s*3')
Check "taiyuan: mark range = 2 blocks" ($tyDataCode -match 'MARK_RANGE\s*=\s*2\.0D')
# 2026-10-25: marking now behaves like the monitor role's crosshair pick (aim at a player and
# press G). The pick itself is replayed SERVER-side instead of trusting a client UUID packet:
# a forged UUID would let a cheater mark anyone anywhere, and a mark unlocks a long-range possess.
$tySkillsSrc = Get-JavaCodeOnly (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\action\TaiyuanSkills.java'))
Check "taiyuan: mark pick is a server-side crosshair ray from the eye" `
    (($tySkillsSrc -match 'getEyePosition\(\)') -and ($tySkillsSrc -match 'getViewVector\(1\.0f\)\s*\.scale\(reach\)'))
Check "taiyuan: mark reach follows the entity interaction range (crosshair parity)" `
    ($tySkillsSrc -match 'entityInteractionRange\(\)')
Check "taiyuan: mark ray is clipped by block occlusion like the crosshair" `
    (($tySkillsSrc -match 'ClipContext\.Block\.COLLIDER') -and ($tySkillsSrc -match 'blockHit\.getLocation\(\)'))
Check "taiyuan: mark pick tests the target hitbox against the ray" `
    (($tySkillsSrc -match 'getBoundingBox\(\)\.inflate\(') -and ($tySkillsSrc -match '\.clip\(eye, end\)'))
Check "taiyuan: mark pick skips spectators (a possessing taiyuan is invisible to the crosshair)" `
    ($tySkillsSrc -match 'other\.isSpectator\(\)')
# 2026-10-25: the mark colour must be decided BEFORE the target's own beSeenInstinctType gate,
# otherwise ghost-like roles (InstinctType.NONE while instinct is on) never get a box.
$tyInstinctSrc = Get-JavaCodeOnly (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\TaiyuanInstincts.java'))
Check "taiyuan: mark colour hooks ALIVE_COMMON_BEFORE_EVENT (before the target hide gate)" `
    ($tyInstinctSrc -match 'CommonInstinctEvents\.ALIVE_COMMON_BEFORE_EVENT\.register')
Check "taiyuan: mark colour still registered on OBSERVER_HIGHLIGHT_EVENT as fallback" `
    ($tyInstinctSrc -match 'RoleInstinctEvents\.OBSERVER_HIGHLIGHT_EVENT\.register')
Check "taiyuan: mark colour callback is shared by both hooks (one predicate)" `
    (([regex]::Matches($tyInstinctSrc, 'markColorResult\(')).Count -ge 3)
Check "taiyuan: switch cooldown = 15s" ($tyDataCode -match 'SWITCH_COOLDOWN_TICKS\s*=\s*15\s*\*\s*20')
Check "taiyuan: ghost = 15s" ($tyDataCode -match 'GHOST_TICKS\s*=\s*15\s*\*\s*20')
Check "taiyuan: ghost-hold = 30s" ($tyDataCode -match 'GHOST_HOLD_TICKS\s*=\s*30\s*\*\s*20')
Check "taiyuan: otherworld = 15s" ($tyDataCode -match 'REALM_TICKS\s*=\s*15\s*\*\s*20')
Check "taiyuan: otherworld aftermath = 25s" ($tyDataCode -match 'REALM_LOCK_TICKS\s*=\s*25\s*\*\s*20')
Check "taiyuan: eye contact = 10s" ($tyDataCode -match 'EYE_CONTACT_TICKS\s*=\s*10\s*\*\s*20')
# Spec: the HOST and ANOTHER player must look at each other - not the ghost and the host
# (the ghost is invisible, so that variant could never trigger).
Check "taiyuan: eye contact is host vs a THIRD player" `
    (($tyMechCode -match 'other == ghost') -and ($tyMechCode -match 'mutualLook\(host, other\)'))
Check "taiyuan: ghost target is cached (no per-tick full-world entity scan)" `
    (($tyMechCode -match 'GHOST_TARGET_CACHE') -and ($tyMechCode -match 'time % 20 == 0'))Check "taiyuan: eye radius 3.0 / dot 0.8 (same as look_my_eyes)" `
    (($tyDataCode -match 'EYE_RADIUS\s*=\s*3\.0D') -and ($tyDataCode -match 'EYE_DOT\s*=\s*0\.8D'))
Check "taiyuan: crouch watch = 10s within 3 blocks" `
    (($tyDataCode -match 'CROUCH_WATCH_TICKS\s*=\s*10\s*\*\s*20') -and ($tyDataCode -match 'CROUCH_RADIUS\s*=\s*3\.0D'))
Check "taiyuan: ultimate cost = 300 energy" ($tyDataCode -match 'ULT_COST\s*=\s*300')
# 2026-10-24: gate must use isKiller(), NOT canUseKiller()/isNeutralForKiller() - armed civilians
# and the vigilante also have canUseKiller()=true and were wrongly denied the +50.
Check "taiyuan: kill energy uses isKiller (armed civilians/vigilante still count)" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match '(?s)onKill.{0,1800}?if \(role\.isKiller\(\)\)') -and `
     (-not ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match '(?s)onKill.{0,1800}?isKillerSide')))
Check "taiyuan: knife kill grants 50 energy" `
    ($tyDataCode -match 'ENERGY_PER_KNIFE_KILL\s*=\s*50')
Check "taiyuan: possession grants 1 energy per second" `
    ($tyDataCode -match 'ENERGY_PER_SECOND\s*=\s*1')
# 2026-10-22: frenzy must not feed energy (knife kills during frenzy used to refund 50 -> chain ultimates).
Check "taiyuan: NO energy gain while frenzied (both sources guarded)" `
    (([regex]::Matches($tyMechCode, 'isPsycho\(')).Count -ge 4)
Check "taiyuan: shop has EXACTLY the 5 agreed items" `
    (([regex]::Matches($tyShopCode, 'result\.add\(')).Count -eq 5)
Check "taiyuan: shop drops the default grenade / shotgun / psycho entries" `
    (($tyShopCode -notmatch 'TMMItems\.GRENADE') -and ($tyShopCode -notmatch 'PSYCHO_MODE') -and `
     ($tyShopCode -notmatch 'SHORT_SHOTGUN'))
Check "ui: taiyuan HUD shows a countdown for realm/wraith" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\TaiyuanHud.java')) -match 'taiyuan\.countdown')Check "taiyuan: shop knife = 105" ($tyShopCode -match 'PRICE_KNIFE\s*=\s*105')
Check "taiyuan: shop blackout = 100" ($tyShopCode -match 'PRICE_BLACKOUT\s*=\s*100')
Check "taiyuan: shop revolver = 285" ($tyShopCode -match 'PRICE_REVOLVER\s*=\s*285')
Check "taiyuan: shop lockpick = 50" `
    ($tyShopCode -match 'PRICE_LOCKPICK\s*=\s*50')Check "taiyuan: shop smoke = 35" ($tyShopCode -match 'PRICE_SMOKE\s*=\s*35')
Check "taiyuan: knife entry keeps KillerKnifeShopEntry behaviour" `
    ($tyShopCode -match 'new KillerKnifeShopEntry\(PRICE_KNIFE\)')
Check "taiyuan: lethal damage -> wraith (death intercepted)" `
    (($tyEvtCode -match 'AllowPlayerDeath') -and ($tyEvtCode -match 'enterGhost'))
Check "taiyuan: otherworld makes it untouchable" `
    (($tyMechCode -match 'State\.REALM') -and ($tyEvtCode -match 'return false'))
# 2026-10-21 rule: only TRUE killers bypass the tank (host dies -> otherworld).
# Innocent OR neutral attackers get tanked -> host survives, taiyuan becomes a wraith.
Check "taiyuan: absorb is gated by attacker faction (isTrueKiller)" `
    (($tyEvtCode -match 'isTrueKiller') -and ($tyEvtCode -match 'absorbForHost'))
# 2026-10-21: "not a killer" is the criterion - innocents, vigilantes and neutrals all get tanked.
# The death-event path also covers kills that bypass normal damage (e.g. vigilante execution).
Check "taiyuan: death event tanks non-killer kills on the possessed host" `
    (($tyEvtCode -match '(?s)isPossessed\(hostSp\).{0,1600}?isTrueKiller\(killerSp\)') -and `
     ($tyEvtCode -match '(?s)isTrueKiller\(killerSp\)\) \{.{0,600}?absorbForHost'))
Check "taiyuan: innocence check is not used as the tank gate (would miss vigilantes)" `
    (-not ($tyEvtCode -match 'isInnocent\(\)[\s\S]{0,120}?absorbForHost'))Check "taiyuan: isTrueKiller uses role.isKiller() (neutrals do NOT count)" `
    ($tyMechCode -match '(?s)public static boolean isTrueKiller.{0,700}?role\.isKiller\(\)')
Check "taiyuan: attacker resolved from projectiles too (owner, not just direct entity)" `
    (($tyMechCode -match 'getOwner\(\)') -and ($tyMechCode -match 'Projectile'))
Check "taiyuan: dead host leads to otherworld (detachToRealm on host death)" `
    ($tyMechCode -match '(?s)tickPossessing.{0,600}?detachToRealm')Check "taiyuan: host takes the hit, taiyuan is knocked out" `
    (($tyEvtCode -match 'absorbForHost') -and ($tyMechCode -match 'absorbForHost'))
# Regression guard for the 2026-10-20 death loop: realDeath() -> killPlayer() -> death event must
# NOT be intercepted again (it used to re-enter wraith forever).
# 2026-10-21: wraith is now a REAL role (xiaoyu:youhun), Taiyuan switches into it.
$youhunRoles = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\catalog\YouhunRoles.java')
$youhunMech = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\YouhunMechanics.java')
Check "youhun: role registered through the habitrain registrar" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\catalog\AddonRoles.java')) `
        -match 'YouhunRoles\.register\(registrar\)')
Check "youhun: never random-spawns (official flags)" `
    (($youhunRoles -match 'setHiddenForRoleRotation\(true\)') -and `
     ($youhunRoles -match 'setDefaultMax\(0\)') -and `
     ($youhunRoles -match 'setCanBeRandomedByOtherRoles\(false\)'))
# 2026-10-21: becoming a wraith strips the whole inventory and all coins; usurping grants one knife.
Check "youhun: becoming a wraith clears inventory and coins" `
    ($youhunMech -match 'clearContent\(\)')
Check "youhun: usurp still grants exactly one knife" `
    ($youhunMech -match 'TMMItems\.KNIFE')
# Description must lead with the agreed line and end with the contributor line (official format).
$zhLang = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\assets\xiaoyu\lang\zh_cn.json')
$descLead = [string]::new([char[]]@(0x9644, 0x8EAB, 0x4ED6, 0x4EBA, 0x593A, 0x53D6, 0x8EAB, 0x4F53))
$credit = [string]::new([char[]]@(0x6295, 0x7A3F, 0xFF1A, 0x8BB8, 0x957F, 0x751F))
Check "role info: description leads with the agreed tagline" `
    ($zhLang.Contains('"info.screen.roleid.taiyuan_shangqing": "' + $descLead))
Check "role info: contributor line present" `
    ($zhLang.Contains($credit))
# 2026-10-21: the U-key screen's story tab reads "star.story.role.<id>" (RoleIntroduceScreen
# builds star.story.<type>.<path> and hides the tab when the key is missing).
Check "role info: story tab key exists for taiyuan" `
    ($zhLang.Contains('"star.story.role.taiyuan_shangqing"'))
Check "role info: story tab key exists for the wraith" `
    ($zhLang.Contains('"star.story.role.youhun"'))
Check "role info: description mentions the possession cooldowns" `
    ($zhLang.Contains([string]::new([char[]]@(0x51B7, 0x5374))))Check "role info: lore text is NOT in the in-game description" `
    (-not $zhLang.Contains([string]::new([char[]]@(0x5377, 0x5B97, 0x00B7, 0x957F, 0x751F, 0x5B97))))Check "youhun: shop is an empty list (nothing to buy)" `
    (($youhunRoles -match 'getShopEntries') -and ($youhunRoles -match 'new ArrayList<>\(\)'))
Check "youhun: no economy profile registered" `
    (-not ($youhunRoles -match 'RoleEconomyProfile'))Check "youhun: killer faction" `
    ($youhunRoles -match '\.killer\(\)')
# 2026-10-21 final spec: the 15s survival timer FREEZES while possessing (resumes if the host dies);
# usurping a living host kills them WITHOUT leaving a body; the skin comes from the source mod's
# split-personality component, which PlayerResetMixin clears on every resetPlayer (round end).
$youhunRoleDataFile = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\state\YouhunRoleData.java')
Check "youhun: survival timer frozen while possessing (separate hold timer)" `
    (($youhunRoleDataFile -match 'holdTicks') -and ($youhunRoleDataFile -match '(?s)state == State\.HOLD.{0,260}?holdTicks--'))
# 2026-10-21 (revised by the user): if the possessed host dies, the wraith dies with them.
Check "youhun: host death kills the wraith too" `
    ($youhunMech -match 'die\(player, data, null, "hold_host_dead"\)')
Check "youhun: 15s timeout only fires when not possessing" `
    (($youhunMech -match '(?s)case WRAITH.{0,700}?getVoodooSource') -and `
     ($youhunRoleDataFile -match 'setVoodooSource|getVoodooSource'))
Check "youhun: role switch uses the official RoleUtils.changeRole" `
    ($youhunMech -match 'RoleUtils\.changeRole')
# 2026-10-21: while the wraith is possessing, its own husk cannot be damaged or killed - the only
# ways out are eye contact, crouch-watch, host death or the 15s timeout.
Check "youhun: possessing husk is damage-immune" `
    ($tyEvtCode -match '(?s)isYouhun\(game, sp\).{0,400}?State\.HOLD')
Check "youhun: possessing husk cannot be killed by outside sources" `
    ($tyEvtCode -match '(?s)private static Boolean handleWraithDeath.{0,700}?return false')
Check "youhun: non-possessing wraith is still killable" `
    ($tyEvtCode -match '(?s)handleWraithDeath.{0,700}?!= YouhunRoleData\.State\.HOLD')Check "taiyuan: otherworld cancels death in the death handler too" `
    ($tyEvtCode -match '(?s)state == TaiyuanRoleData\.State\.REALM.{0,120}?return false')
Check "youhun: usurping a living host leaves no corpse" `
    ($youhunMech -match 'killPlayer\(host, false,')
# 2026-10-21: other players must be told how to break the possession - vanilla title/subtitle
# packets, so no client mod is required.
# 2026-10-21: each watcher needs to SEE their own break progress (above the hotbar = actionbar),
# because otherwise they cannot tell whether eye contact is actually registered.
Check "youhun: break progress is per-watcher, not global" `
    (($youhunMech -match 'Map<UUID, Map<UUID, Integer>> WATCH') -and `
     ($youhunMech -match 'WATCH.computeIfAbsent'))
Check "youhun: progress is pushed to the watcher as a HUD packet" `
    (($youhunMech -match 'pushWatch\(other, TaiyuanWatchS2C\.EYE') -and `
     ($youhunMech -match 'pushWatch\(other, TaiyuanWatchS2C\.CROUCH') -and `
     ($youhunMech -match 'ServerPlayNetworking\.send'))
Check "youhun: actionbar flag is used (above hotbar, not chat)" `
    ($youhunMech -match 'watch_broken"), true\)')
Check "youhun: decimal formatting is locale independent (client HUD)" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\TaiyuanWatchHud.java')) -match 'Locale\.ROOT')
Check "youhun: watch progress payload is registered as S2C" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\network\AddonNetworking.java')) -match 'TaiyuanWatchS2C')
Check "taiyuan: absorb flash payload is registered as S2C" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\network\AddonNetworking.java')) -match 'TaiyuanFxS2C')
Check "taiyuan: absorbForHost pushes the flash packet" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match 'TaiyuanFxS2C')
Check "taiyuan: energy HUD draws the 3 mark dots" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\TaiyuanHud.java')) -match 'MARK_DOTS') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\TaiyuanHud.java')) -match 'getMarks\(\)\.size\(\)'))
# 2026-10-25: the skill UI is a hand-drawn four-row list (mark / detach / leave realm / frenzy),
# and the official unified skill HUD row must stay off or the list would be duplicated.
$tySkillListSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\TaiyuanSkillListHud.java')
Check "taiyuan: skill list HUD exists on disk" ($tySkillListSrc.Length -gt 0)
Check "taiyuan: skill list declares all four rows" `
    (($tySkillListSrc -match 'skill\.mark') -and ($tySkillListSrc -match 'skill\.detach') -and `
     ($tySkillListSrc -match 'skill\.exit_realm') -and ($tySkillListSrc -match 'skill\.frenzy'))
Check "taiyuan: skill list order is mark -> detach -> leave realm -> frenzy" `
    (([regex]::Matches($tySkillListSrc, 'new Row\(')).Count -eq 4 -and `
     $tySkillListSrc.IndexOf('skill.mark') -lt $tySkillListSrc.IndexOf('skill.detach') -and `
     $tySkillListSrc.IndexOf('skill.detach') -lt $tySkillListSrc.IndexOf('skill.exit_realm') -and `
     $tySkillListSrc.IndexOf('skill.exit_realm') -lt $tySkillListSrc.IndexOf('skill.frenzy'))
Check "taiyuan: skill list uses the real Y binding for leave-realm" `
    ($tySkillListSrc -match 'TaiyuanControlKeys::exitRealmKey')
Check "taiyuan: skill list uses Shift + ability key for frenzy" `
    (($tySkillListSrc -match 'keyShift\.getTranslatedKeyMessage') -and ($tySkillListSrc -match 'abilityBind'))
Check "taiyuan: official skill HUD row is turned off" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\action\TaiyuanSkills.java')) -match '\.showOnHud\(false\)')
Check "taiyuan: skill list HUD is registered on the client" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuAddonClient.java')) -match 'TaiyuanSkillListHud\.register\(\)')
# 2026-10-23: stealth messages must NEVER go to chat (they persist in the chat log and are easy to
# spot; talk-bubble mods can also surface them). Everything private goes through the action bar.
$stealthMsgSrc = @(
    (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')),
    (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\YouhunMechanics.java')),
    (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\action\TaiyuanSkills.java'))
) -join "`n"
Check "taiyuan/youhun: private state messages never use CHAT (action bar only)" `
    (-not ($stealthMsgSrc -match '(?s)displayClientMessage\([^;]*?,\s*false\);'))
# 2026-10-23: hold used to be re-startable while HOLD (infinite 30s refresh + repeated corpse broadcast).
# 2026-10-23: role ticks are dispatched by the CURRENT role, so the old "detect role loss inside
# TaiyuanRoles.tick" never fires after a forced role change (Godfather / Gambler / Puppeteer / Pelican).
# The leftovers were SKILL_BANED + USED_BANED (no knife/skills) and NOSTALGIST_BACKWORLD (realm filter).
Check "taiyuan: forced role change is caught by ModdedRoleRemoved + a per-tick sweep" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\TaiyuanEvents.java')) -match 'ModdedRoleRemoved\.EVENT\.register') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match 'sweepLeakedState') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\AddonEvents.java')) -match 'sweepLeakedState'))
Check "taiyuan: role-lost cleanup clears the bans/filter that broke knife & skills" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match '(?s)cleanupRoleLost.{0,900}?SKILL_BANED.{0,400}?NOSTALGIST_BACKWORLD')
Check "youhun: hold only starts from WRAITH (no refresh, corpse broadcast fires once)" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\YouhunMechanics.java')) -match '(?s)boolean startHold.{0,700}?State\.WRAITH')
Check "youhun: usurp is NOT announced to the lobby (blending in)" `
    (-not ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\YouhunMechanics.java')) -match 'usurp_broadcast') -and `
     -not ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match 'usurp_broadcast'))
Check "taiyuan/youhun: possession success is COMPLETELY silent (no chat, no action bar)" `
    ((-not ($tyMechEarly -match 'possess_start')) -and (-not ($stealthMsgSrc -match 'youhun\.hold_start')))
# 2026-10-23: possession locks the camera onto the host; when the round ends the host entity is
# recreated/removed, handleSetCamera resolves null and the client renders a WHITE screen.
# 2026-10-24: the source mod swaps the vanilla inventory for LimitedInventoryScreen (inventory+shop)
# at the HEAD of handleKeybinds; replacing it later still lets the shop flash/appear.
Check "client: no inventory/shop screen can open while possessing" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\client\NoShopWhilePossessingMixin.java')) -match 'method = "setScreen"') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\xiaoyu.client.mixins.json')) -match 'NoShopWhilePossessingMixin') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\TaiyuanClientSupport.java')) -match 'isPossessingLocal'))
Check "client: camera watchdog resets a broken camera entity" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\CameraWatchdog.java')) -match 'isRemoved\(\)') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\CameraWatchdog.java')) -match 'setCameraEntity') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuAddonClient.java')) -match 'CameraWatchdog\.register'))
Check "taiyuan: watch + flash HUD classes packaged" `
    (($names -contains 'net/xiaoyu/addon/client/TaiyuanWatchHud.class') -and `
     ($names -contains 'net/xiaoyu/addon/client/TaiyuanFxHud.class'))
# The official component encodes null as an EMPTY tag, and readFromSyncNbt ignores empty tags,
# so a "clear" sync never reaches the client. The owner keeps seeing the borrowed skin
# (other players are fine because their entity gets re-created on round reset).
Check "taiyuan: skin clear packet is registered as S2C" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\network\AddonNetworking.java')) -match 'SkinClearS2C')
Check "taiyuan: skin restore broadcasts the explicit clear packet" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\SkinBorrow.java')) -match 'SkinClearS2C')
Check "taiyuan: client clears its LOCAL skin copy on restore" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\SkinBorrowClient.java')) -match 'maybeGet')
Check "youhun: possession broadcasts a vanilla title + subtitle hint" `
    (($youhunMech -match 'ClientboundSetTitleTextPacket') -and `
     ($youhunMech -match 'ClientboundSetSubtitleTextPacket') -and `
     ($youhunMech -match 'ClientboundSetTitlesAnimationPacket'))
# 2026-10-24 user: the held HOST must get NO private prompt (no actionbar notice, no HUD
# progress bar) - only the single global title broadcast fired at possession time.
Check "youhun: held host gets no private prompt (global title only)" `
    ((-not ($youhunMech -match 'translatable\("message\.xiaoyu\.taiyuan\.held_notice"')) -and `
     (-not ($youhunMech -match 'pushWatch\(host,')))
Check "youhun: hint differs for living host vs corpse" `
    (($youhunMech -match 'tip_watch') -and ($youhunMech -match 'tip_crouch'))
$youhunTitlePhrase = [string]::new([char[]]@(0x5929, 0x6881, 0x62F1, 0x6708, 0x0020, 0x5BA2, 0x9B42, 0x593A, 0x8EAF))
Check "youhun: title text is the agreed phrase" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\assets\xiaoyu\lang\zh_cn.json')).Contains($youhunTitlePhrase))
# The host must not lose shield either: cancelling at ALLOW_DAMAGE returns before hurt() applies
# shield absorption, and the death event is separately cancelled for non-killer attackers.
# 2026-10-21: the game kills directly (knife/baton left-click), so the tank/escape decision lives
# ONLY on the death event - damage is no longer cancelled.
Check "taiyuan: possessed host death is resolved on the death event" `
    (($tyEvtCode -match '(?s)isPossessed\(hostSp\).{0,1600}?absorbForHost') -and `
     ($tyEvtCode -match '(?s)isPossessed\(hostSp\).{0,2000}?detachToRealm'))
Check "taiyuan: damage layer no longer cancels host damage" `
    (-not ($tyEvtCode -match '(?s)isPossessed\(sp\).{0,600}?return false;'))Check "youhun: skin taken from the split-personality component (auto-cleared on reset)" `
    ($youhunMech -match 'SkinSplitPersonalityComponent')Check "youhun: 15s timer owned by the role" `
    ($youhunRoles -match '(?s)case WRAITH.{0,400}?die\(player, data, null, "wraith_timeout"\)|YouhunMechanics\.tick')
Check "taiyuan: lethal hit switches role to the wraith instead of a GHOST state" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) `
        -match '(?s)public static void enterGhost.{0,600}?YouhunMechanics\.becomeWraith')
Check "youhun: right-click possession handled on the wraith role" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\TaiyuanEvents.java')) `
        -match '(?s)YouhunRoles\.isYouhun.{0,1200}?YouhunMechanics\.startHold')
# 2026-10-21 compatibility review: once Taiyuan becomes the wraith role, leftover Taiyuan state
# must not be able to act (stale RoleData persists across role switches).
Check "compat: G skill is gated by the current role (wraith cannot cast it)" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\action\TaiyuanSkills.java')) `
        -match '(?s)isTaiyuan\(game, player\)')
Check "compat: death handler only intercepts actual taiyuan" `
    ($tyEvtCode -match '(?s)handleTaiyuanDeath.{0,400}?isTaiyuan\(game, sp\)')
Check "compat: wraith tick stops for dead players (no dead usurp)" `
    ($youhunMech -match '(?s)public static void tick.{0,400}?isPlayerAliveAndSurvival')
Check "compat: stale wraith state is swept every server tick" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\AddonEvents.java')) `
        -match 'XiaoyuEffects\.WRAITH')
Check "compat: wraith sync is throttled (not one packet per tick)" `
    ($youhunMech -match '(?s)tick\(ServerPlayer.{0,900}?time % 10 == 0')Check "youhun: usurp turns into the vanilla killer" `
    ($youhunMech -match 'TMMRoles\.KILLER')# 2026-10-21: shields (psycho armour / bartender armour) must be consumed FIRST; our death hook runs
# before the source mod's armour deduction, so it must bail out while a shield is up.
# 2026-10-21: the shield deferral used to run BEFORE the state checks, so a possessing Taiyuan
# carrying any armour was simply killed by other roles instead of becoming a wraith.
# 2026-10-21: a hit landing on the possessing body counts as a hit on the HOST (the pelican dodges
# this by going SPECTATOR, but spectator breaks our G/E keys). Killer -> forward damage to host,
# non-killer -> tank -> wraith.
Check "taiyuan: hit on the possessing body is redirected to the host" `
    ($tyEvtCode -match 'handleBodyHit')
# 2026-10-22: vanilla damage (left click / HP) must NOT change any state - only the mod's
# "damage / death" (knife right-click, gun) does.
Check "taiyuan: vanilla damage on the possessing body changes no state" `
    (-not ($tyMechCode -match 'host\.hurt\(source, amount\)'))
# 2026-10-23: forceKillPlayer bypasses the cancel -> a SPECTATOR taiyuan kept POSSESSED_BY
# (dead player tanking for the host), a host-locked camera and the 0.45 scale.
# 2026-10-23: the possessed body still behaved like an entity - it picked up dropped items and a
# direct kill turned it into a wraith (players read that as "you can hit him"). Root fix:
# cancel item pickup in the ItemEntity entry point + cancel body kills silently.
# 2026-10-23 (root fix): possession is now a REAL spectator (SPECTATOR). Official code treats spectator as dead,
# so PossessingAliveCheckMixin patches isPlayerAliveAndSurvivalIgnoreShitSplit (exactly what the
# Pelican does for swallowed players). Realm (otherworld) intentionally stays ADVENTURE.
Check "taiyuan: possession switches to SPECTATOR (real no-entity) + alive check patched" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match '(?s)shrinkForPossession\(player\);.{0,600}?GameType\.SPECTATOR') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\PossessingAliveCheckMixin.java')) -match 'isPlayerAliveAndSurvivalIgnoreShitSplit') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\xiaoyu.mixins.json')) -match 'PossessingAliveCheckMixin'))
# 2026-10-23: restoreBody() flips SPECTATOR back to ADVENTURE. For a player who is genuinely DEAD
# (spectator = corpse) that call would revive them, so only granted (possession-owned) spectators
# may be restored.
Check "taiyuan: only granted spectators are restored to ADVENTURE" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match '(?s)SPECTATOR_GRANTED\.add\(player\.getUUID\(\)\)') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match '(?s)GameType\.SPECTATOR\s*\n\s*&&\s*SPECTATOR_GRANTED\.remove') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match '(?s)cleanupAfterDeath.{0,900}?SPECTATOR_GRANTED\.remove'))
Check "taiyuan: realm must NOT become spectator" `
    (-not ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match '(?s)detachToRealm.{0,1200}?GameType\.SPECTATOR'))
# 2026-10-23: the win check uses isPlayerEliminated() (direct isSpectator test), NOT
# isPlayerAliveAndSurvival. Without patching it, the last killer (taiyuan) possessing -> PASSENGERS win.
$aliveMixinSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\PossessingAliveCheckMixin.java')
$elimCount = ([regex]::Matches($aliveMixinSrc, 'isPlayerEliminated')).Count
# 2026-10-23: SRE moves "spectators" into the hidden "Train Spectators" voice group
# (client checks GameUtils.isPlayerSpectator every 30s, server checks it again in joinVoice).
# Possessing taiyuan must not be treated as a spectator there, or he joins the dead voice channel.
Check "taiyuan: possessing taiyuan is not sent to the dead-players voice group" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\PossessingAliveCheckMixin.java')) -match '(?s)isPlayerSpectator.{0,600}?isPossessingBody')
Check "taiyuan: possessing taiyuan is NOT eliminated (killer win not stolen)" `
    (($elimCount -ge 2) -and ($aliveMixinSrc -match 'isPlayerSpectatingOrCreativeIgnoreShitSplit'))
Check "taiyuan: spectator possession keeps a maintenance tick + its own G/E packets" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match 'maintainPossessions') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\network\TaiyuanDetachC2S.java')) -match 'taiyuan_detach') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\TaiyuanEvents.java')) -match 'TaiyuanDetachC2S\.ID') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\TaiyuanControlKeys.java')) -match 'TaiyuanPossessScreen'))
# 2026-10-23: wraith HOLD has the same leak (teleported onto the host -> picks up items) and should
# also be unselectable; only while HOLD, since a free wraith must stay killable.
Check "youhun: held wraith is unpickable + cannot pick up items (HELD marker)" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\XiaoyuEffects.java')) -match 'taiyuan_held') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\YouhunMechanics.java')) -match 'isHoldingBody') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\UntargetableWhileHeldMixin.java')) -match 'hasHeld') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\NoPickupWhilePossessingMixin.java')) -match 'isHoldingBody'))
Check "taiyuan: possessed body cannot pick up items (ItemEntity#playerTouch mixin)" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\NoPickupWhilePossessingMixin.java')) -match 'playerTouch') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\xiaoyu.mixins.json')) -match 'NoPickupWhilePossessingMixin') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match 'isPossessingBody'))
Check "taiyuan: killing the possessed body is silently cancelled (no wraith conversion)" `
    (-not ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\TaiyuanEvents.java')) -match '(?s)State\.POSSESSING\) \{.{0,900}?enterGhost'))
Check "taiyuan: forced death releases possession leftovers" `
    (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) -match 'cleanupAfterDeath') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\TaiyuanEvents.java')) -match 'OnPlayerDeath\.EVENT\.register'))
Check "youhun: post-shield death converts a non-possessing taiyuan into a wraith" `
    ($tyEvtCode -match '(?s)handlePostShieldTaiyuanDeath.{0,1500}?enterGhost\(sp, data, killer\)')
Check "taiyuan: killing the possessing body is silenced (body is not a target)" `
    ($tyEvtCode -match '(?s)State\.POSSESSING\) \{.{0,900}?return false')
Check "taiyuan: wraith conversion is registered on BOTH post-shield hooks" `
    (($tyEvtCode -match 'AfterShieldAllowPlayerDeath\.EVENT\.register') -and `
     ($tyEvtCode -match 'AfterShieldAllowPlayerDeathWithKiller\.EVENT\.register'))
Check "taiyuan: shield deferral is delegated to the mod (no pre-shield prediction)" `
    (-not ($tyEvtCode -match 'hasActiveShield\(sp\)'))
Check "taiyuan: the die-guard path still has a shield escape" `
    ($tyMechCode -match 'hasActiveShield')
# 2026-10-21 (verified): inside the otherworld -> untouchable, cannot kill, cannot cast, smoke only.
# After it ends -> can kill and left-click again, but the G skill enters cooldown.
Check "taiyuan: otherworld attacker deals no damage" `
    ($tyEvtCode -match '(?s)State\.REALM\s*\|\| data\.getState\(\) == TaiyuanRoleData\.State\.REALM_LOCK.{0,200}?return false')
Check "taiyuan: otherworld blocks right-click entity interaction (knife charge kill)" `
    ($tyEvtCode -match '(?s)TaiyuanRoles\.isTaiyuan\(game, sp\).{0,500}?InteractionResult\.FAIL')
Check "taiyuan: otherworld blocks left-click attacks (baton / bone staff)" `
    ($tyEvtCode -match 'AttackEntityCallback')
Check "taiyuan: no 30s skill cooldown after the otherworld (energy-only frenzy)" `
    (-not ($tyMechCode -match 'setSkillCooldownTicks\(Math\.max\(data\.getSkillCooldownTicks\(\), 30 \* 20\)\)'))Check "taiyuan: otherworld bans the ability key" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\TaiyuanMechanics.java')) `
        -match '(?s)applyRealmBans.{0,600}?SKILL_BANED')
Check "taiyuan: otherworld only allows the smoke grenade" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuActionGate.java')) `
        -match 'case REALM -> !isSmoke')
Check "taiyuan: skill cooldown starts when the otherworld ends" `
    ($tyMechCode -match '(?s)public static void endRealm.{0,1400}?setSkillCooldownTicks')
Check "taiyuan: G is rejected while the skill cooldown runs" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\action\TaiyuanSkills.java')) `
        -match '(?s)getSkillCooldownTicks\(\) > 0.{0,300}?return false')Check "taiyuan: 30s possession lock after the otherworld ends" `
    ($tyMechCode -match '(?s)public static void endRealm.{0,900}?setPossessCooldownTicks')Check "taiyuan: 10s possession lock after frenzy ends" `
    (($tyMechCode -match 'PSYCHO_LAST') -and `
     ($tyMechCode -match 'setPossessCooldownTicks\(10 \* 20\)') -and `
     ($tyDataCode -match 'TyPossessCd'))Check "taiyuan: frenzy blocks possession" `
    (($tyMechCode -match '(?s)public static boolean isPsycho.{0,300}?getPsychoTicks') -and `
     ($tyMechCode -match '(?s)public static boolean possess.{0,600}?isPsycho\(player\)'))Check "taiyuan: real-death flag guards the death handler (no wraith loop)" `
    (($tyMechCode -match 'REAL_DEATH') -and ($tyEvtCode -match 'isReallyDying'))
Check "taiyuan: otherworld ends straight back to NORMAL (no post-realm weapon lock)" `
    ($tyMechCode -match '(?s)public static void endRealm.{0,600}?State\.NORMAL')Check "taiyuan: usurp switches to vanilla killer" `
    (($tyMechCode -match 'TMMRoles\.KILLER') -and ($tyMechCode -match 'setRoles'))# Usurp must inherit the host's skin (split-personality "skin appear as" mechanic).
$skinBorrowSrc = Get-JavaCodeOnly (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\SkinBorrow.java'))
Check "taiyuan: usurp inherits host skin via SkinBorrow" `
    (($skinBorrowSrc -match 'setSkinToAppearAs') -and `
     ($skinBorrowSrc -match 'SkinSplitPersonalityComponent') -and `
     ($youhunMech -match 'SkinBorrow\.apply'))
Check "taiyuan: skin is pushed to EVERY player (syncWith), not just sync()" `
    ($skinBorrowSrc -match 'syncWith')
Check "taiyuan: borrowed skin is restored when the round ends" `
    (($skinBorrowSrc -match 'restoreIfRoundOver') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\AddonEvents.java')) `
        -match 'SkinBorrow\.restoreIfRoundOver'))
Check "taiyuan: corpse skin read from PlayerBodyEntity.getPlayerUuid()" `
    ($tyMechCode -match 'getPlayerUuid\(\)')
Check "taiyuan: skin UUID captured BEFORE the corpse is discarded" `
    ($tyMechCode -match '(?s)getPlayerUuid\(\).{0,2000}?target\.discard\(\)')
# 2026-10-24: usurp also inherits the host's NAME, otherwise the kill feed / crosshair HUD
# still says "Taiyuan Shangqing" and everyone knows who took the body.
$disguiseSrc = Get-JavaCodeOnly (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\DisguiseNames.java'))
$disguiseClientSrc = Get-JavaCodeOnly (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\UsurpNameClient.java'))
Check "taiyuan: usurp inherits the host name via DisguiseNames" `
    (($tyMechCode -match 'DisguiseNames\.apply') -and ($youhunMech -match 'DisguiseNames\.apply'))
Check "taiyuan: host name captured BEFORE the host/corpse is removed" `
    (($tyMechCode -match '(?s)displayNameOf\(player, skinFrom\).{0,800}?cleanup\(player, data\)'))
Check "taiyuan: fake name pushed to EVERY player (per-player packet, not one sync)" `
    (($disguiseSrc -match 'DisguiseNameS2C\(') -and `
     ($disguiseSrc -match 'ServerPlayNetworking\.send'))
Check "taiyuan: fake name overrides the crosshair name HUD only (RENDER_PLAYER_NAME)" `
    (($disguiseClientSrc -match 'RENDER_PLAYER_NAME') -and `
     ($disguiseClientSrc -match 'custom\(') -and `
     ($disguiseClientSrc -match 'pass\(\)'))
Check "taiyuan: fake name is restored when the round ends" `
    (($disguiseSrc -match 'restoreIfRoundOver') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\AddonEvents.java')) `
        -match 'DisguiseNames\.restoreIfRoundOver') -and `
     ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\behavior\AddonRoundCleanup.java')) `
        -match 'DisguiseNames\.restoreIfRoundOver'))
# 2026-10-21: ghost-hold mirrors the pelican (spectator + camera locked + no movement),
# and on success Taiyuan returns to where it stood (switches class in place).
Check "taiyuan: ghost hold is pelican-style (spectator + camera + teleport)" `
    (($tyMechCode -match 'GameType\.SPECTATOR') -and `
     ($tyMechCode -match '(?s)startGhostHold.{0,1600}?ClientboundSetCameraPacket\(target\)'))
# 2026-10-21: no teleport mechanic, no spectator. Immobility comes from the source mod's
# MOVE_BANED (it suppresses WASD/jump keys client-side). Usurp simply happens in place.
# 2026-10-21: possession and ghost-hold must share ONE body setup; ghost-hold only differs by
# the black particles on the host/corpse.
Check "taiyuan: possession and ghost-hold share applyHeldBody" `
    (([regex]::Matches($tyMechCode, 'applyHeldBody\(')).Count -ge 3)
Check "ui: ghost-hold still emits black particles on the host/corpse" `
    ($tyMechCode -match 'SQUID_INK')Check "taiyuan: immobility uses MOVE_BANED (no teleport, no spectator)" `
    (([regex]::Matches($tyMechCode, 'ModEffects\.MOVE_BANED')).Count -ge 2)
# 2026-10-21: pressing G detaches AT THE HOST position (matches the version the user plays),
# and MOVE_BANED is applied only when the held target is a corpse.
Check "taiyuan: detach teleports to the host position" `
    ($tyMechCode -match '(?s)detachToRealm.{0,900}?teleportTo\(host')
Check "taiyuan: movement lock is corpse-only (lockMovement flag)" `
    (($tyMechCode -match 'boolean lockMovement') -and `
     ($tyMechCode -match 'applyHeldBody\(player, host, 20 \* 120, false\)') -and `
     ($tyMechCode -match 'GHOST_HOLD_TICKS \+ 20, corpse\)'))# 2026-10-21 final: living hosts are pinned by per-tick teleport (possess + ghost-hold),
# corpses use MOVE_BANED + camera only.
Check "taiyuan: possessing a living player pins via per-tick teleport" `
    ($tyMechCode -match '(?s)tickPossessing.{0,900}?teleportTo\(host')
Check "taiyuan: ghost-holding a living player pins via per-tick teleport" `
    ($tyMechCode -match '(?s)tickGhostHold.{0,1200}?teleportTo\(ghostHost')
Check "taiyuan: corpse hold locks movement (MOVE_BANED gated by the corpse flag)" `
    (($tyMechCode -match 'GHOST_HOLD_TICKS \+ 20, corpse\)') -and `
     ($tyMechCode -match 'ModEffects\.MOVE_BANED'))
Check "taiyuan: MOVE_BANED is cleared on exit" `
    ($tyMechCode -match 'removeEffect\(ModEffects\.MOVE_BANED\)')
Check "taiyuan: corpse consumed on successful usurp" `
    ($tyMechCode -match '(?s)if \(corpse\) \{.{0,200}?discard\(\)')Check "taiyuan: corpse possession switches the camera to the corpse entity" `
    ($tyMechCode -match '(?s)if \(corpse\) \{.{0,900}?ClientboundSetCameraPacket\(target\)')
Check "taiyuan: corpse camera is periodically re-sent" `
    ($tyMechCode -match '(?s)isGhostHostCorpse\(\).{0,300}?ClientboundSetCameraPacket')# 2026-10-20: killer teammates could see the possessing Taiyuan (source-mod EntityMixinForInvisible
# deliberately lets killer team see invisible killers). We ship a priority-1500 override keyed on our
# own marker effect so teammates cannot see through it, while other roles keep their behaviour.
Check "taiyuan: own HIDDEN marker effect registered" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\XiaoyuEffects.java')) -match 'taiyuan_hidden')
$hiddenSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\client\ForceHiddenMixin.java')
Check "taiyuan: isInvisibleTo override at priority 1500 (beats source mod's 1000)" `
    (($hiddenSrc -match 'priority = 1500') -and ($hiddenSrc -match 'isInvisibleTo'))
Check "taiyuan: hidden marker applied on possess / realm / ghost" `
    (([regex]::Matches($tyMechCode, 'XiaoyuEffects\.HIDDEN')).Count -ge 3)
Check "taiyuan: hidden marker cleared on exit paths" `
    (([regex]::Matches($tyMechCode, 'removeEffect\(net\.xiaoyu\.addon\.XiaoyuEffects\.HIDDEN\)')).Count -ge 2)
Check "taiyuan: force-hidden mixin registered" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\xiaoyu.client.mixins.json')) -match 'ForceHiddenMixin')Check "taiyuan: possession uses the camera packet (pelican-style)" `
    ($tyMechCode -match 'ClientboundSetCameraPacket')
# NOTE: the Taiyuan head grid is merged into the already-field-tested InventoryPlayerGridMixin
# on purpose - a separate mixin class failed at runtime with
#   ClassNotFoundException: The specified mixin ... was not found
# even though the class and its @Mixin annotation were present in the jar.
Check "taiyuan: head grid merged into the proven inventory mixin" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\mixin\client\InventoryPlayerGridMixin.java')) -match 'xiaoyu\$addTaiyuanHeads')
Check "taiyuan: no extra standalone mixin class (avoids the loader pitfall)" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\resources\xiaoyu.client.mixins.json')) -notmatch 'TaiyuanInventoryMixin')
Check "taiyuan: marked players recoloured via instinct event" `
    ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\TaiyuanInstincts.java')) -match 'OBSERVER_HIGHLIGHT_EVENT')# Realm bans follow the source mod's ReturnTraveler: USED_BANED blocks items/attacks while
# NOSTALGIST_BACKWORLD lets keyUse through when aiming at a block => doors still open.
Check "taiyuan: realm applies the source-mod pair USED_BANED + NOSTALGIST_BACKWORLD" `
    (($tyMechCode -match 'ModEffects\.USED_BANED') -and `
     ($tyMechCode -match 'ModEffects\.NOSTALGIST_BACKWORLD'))
Check "taiyuan: backworld effect is cleared on every exit path" `
    (([regex]::Matches($tyMechCode, 'removeEffect\(ModEffects\.NOSTALGIST_BACKWORLD\)')).Count -ge 3)
Check "taiyuan: ghost does NOT apply USED_BANED (right-click must reach entities)" `
    (-not ($tyMechCode -match 'State\.GHOST[\s\S]{0,900}?USED_BANED'))
Check "taiyuan: item use blocked server-side, smoke grenade exempt" `
    (($tyEvtCode -match 'UseItemCallback') -and ($tyEvtCode -match 'SMOKE_GRENADE'))
$events = & $javap -p -c -cp $extract 'net.xiaoyu.addon.event.AddonEvents' 2>&1 | Out-String
Check "event: Fabric ALLOW_DAMAGE hook registered (no mixin)" (($events -match 'ServerLivingEntityEvents') -and ($events -match 'ALLOW_DAMAGE'))
Check "event: kills via GameUtils.killPlayer" ($events -match 'killPlayer')
Check "event: shooter role gate isRole" ($events -match 'isRole')
Check "event: reads arrow origin stack (getPickupItemStackOrigin)" ($events -match 'getPickupItemStackOrigin')
Check "event: requires a poison arrow (isPoisonArrow)" ($events -match 'isPoisonArrow')
Check "event: discards the arrow after the kill" ($events -match 'discard')
Check "event: death reason reuses the SOURCE mod's arrow reason (parity)" (($events -match 'DeathReasons') -and ($events -match 'ARROW'))
Check "event: lobby guard present (SRE.isLobby)" ($events -match 'isLobby')
Check "event: game-end passive cleanup tick (ServerTickEvents.END_SERVER_TICK)" (($events -match 'ServerTickEvents') -and ($events -match 'END_SERVER_TICK'))
Check "event: cleanup gated on game-not-running (isRunning)" ($events -match 'isRunning')
Check "event: cleanup delegates to AddonRoles.clearRoundState" ($events -match 'clearRoundState')
# The hook must be the SOURCE MOD's own death event. Fabric's AFTER_DEATH never fires here because the
# source mod "kills" players with setGameMode(SPECTATOR) (GameMode.java:720) - no vanilla die() at all.
# A previous build used AFTER_DEATH and the in-game symptom was "no night vision at all".
Check "event: blackout-death hook = source OnPlayerDeathWithKiller" ($events -match 'OnPlayerDeathWithKiller')
Check "event: MUST NOT regress to Fabric ServerLivingEntityEvents.AFTER_DEATH" (-not ($events -match 'AFTER_DEATH'))
Check "event: condition 1 - within the 20s post-cast window" ($events -match 'isWithinMoonSunWindow')
Check "event: condition 2 - blackout currently active" ($events -match 'isBlackoutActive')
Check "event: grants NIGHT_VISION to all players" ($events -match 'NIGHT_VISION')
# 2026-09-15 (author): the blessing = clear Blindness/Darkness ONCE, then Night Vision for 5s. The very
# same helper is reused by the awakening skill, so the two paths cannot drift apart.
Check "event: clears Blindness + Darkness as part of the blessing (removeEffect)" `
    (($events -match 'BLINDNESS') -and ($events -match 'DARKNESS') -and ($events -match 'removeEffect'))
Check "event: broadcasts the blackout night-vision message" ($events -match 'blackout_night_vision')
Check "event: only fires once per round (handled flag)" ($events -match 'isBlackoutDeathHandled')

$client = & $javap -p -c -cp $extract 'net.xiaoyu.addon.client.XiaoyuAddonClient' 2>&1 | Out-String
Check "client: draw-state predicate registered (ItemProperties)" ($client -match 'ItemProperties')
Check "client: 'pulling' predicate wired" ($client -match 'pulling')
Check "client: 'pull' predicate wired" ($client -match 'pull')
Check "client: instincts registered from client init" ($client -match 'XiaoyuInstincts')
Check "client: item descriptions registered from client init" ($client -match 'XiaoyuItemTooltips')

$tips = & $javap -p -c -cp $extract 'net.xiaoyu.addon.client.XiaoyuItemTooltips' 2>&1 | Out-String
Check "capture non-empty: XiaoyuItemTooltips javap" ($tips.Length -gt 200)
Check "tooltips: uses Fabric ItemTooltipCallback" ($tips -match 'ItemTooltipCallback')
Check "tooltips: appends bow desc key" ($tips -match 'item\.xiaoyu\.changhong_bow\.desc')
Check "tooltips: appends spirit-arrow desc key" ($tips -match 'item\.xiaoyu\.xian_arrow\.desc')
Check "tooltips: appends poison-arrow desc key" ($tips -match 'item\.xiaoyu\.poison_arrow\.desc')

# ---- spirit arrow: entity / bow / renderer (3c-3) ----
$ents = & $javap -p -c -constants -cp $extract 'net.xiaoyu.addon.entity.AddonEntities' 2>&1 | Out-String
Check "capture non-empty: AddonEntities javap" ($ents.Length -gt 200)
Check "entity: registered into BuiltInRegistries.ENTITY_TYPE" ($ents -match 'ENTITY_TYPE')
Check "entity: id shipped (xian_arrow)" ($ents -match 'xian_arrow')
Check "entity: uses FabricEntityTypeBuilder (source-mod pattern)" ($ents -match 'FabricEntityTypeBuilder')

$arrow = & $javap -p -c -cp $extract 'net.xiaoyu.addon.entity.XianArrowEntity' 2>&1 | Out-String
Check "capture non-empty: XianArrowEntity javap" ($arrow.Length -gt 500)
Check "arrow: overrides onHitEntity" ($arrow -match 'onHitEntity')
Check "arrow: overrides onHitBlock (miss still detonates)" ($arrow -match 'onHitBlock')
Check "arrow: kills through the source-mod killPlayer mechanic" ($arrow -match 'killPlayer')
Check "arrow: knockback for the 5x5x5 ring" ($arrow -match 'knockback')
Check "arrow: two-colour dust particles (DustParticleOptions)" ($arrow -match 'DustParticleOptions')
Check "arrow: server-side particle broadcast (sendParticles)" ($arrow -match 'sendParticles')
Check "arrow: discards itself after detonating" ($arrow -match 'discard')
Check "arrow: pickup disallowed (consumable)" ($arrow -match 'DISALLOWED')
Check "arrow: death reason reuses GameConstants.DeathReasons" ($arrow -match 'DeathReasons')
# 2026-09-15: the arrow also sweeps for player hits itself. Reason (javap, 1.21.1): AbstractArrow.tick
# voids an ENTITY hit when target and owner are both Players and !owner.canHarmPlayer(target);
# ServerPlayer.canHarmPlayer = isPvpAllowed() && Player.canHarmPlayer (the latter is false for a
# scoreboard team with friendly fire off). With that gate shut, onHitEntity never runs and the arrow
# only ever "knocks back". The sweep uses the vanilla geometry helper + a block clip.
Check "arrow: own player-hit sweep present in bytecode (ProjectileUtil + Level.clip)" `
    (($arrow -match 'ProjectileUtil\.getEntityHitResult') -and ($arrow -match 'Level\.clip'))

$bow = & $javap -p -c -cp $extract 'net.xiaoyu.addon.item.ChanghongBowItem' 2>&1 | Out-String
Check "capture non-empty: ChanghongBowItem javap" ($bow.Length -gt 300)
Check "bow: ammo predicate overridden (getAllSupportedProjectiles)" ($bow -match 'getAllSupportedProjectiles')
Check "bow: held-ammo predicate overridden (getSupportedHeldProjectiles)" ($bow -match 'getSupportedHeldProjectiles')
Check "bow: projectile creation hooked (createProjectile)" ($bow -match 'createProjectile')
Check "bow: spawns the custom XianArrowEntity" ($bow -match 'XianArrowEntity')

# 2026-09-15: the shop's 600-coin "Enhanced" bow = a SECOND item of the same class, enchantments live on
# the ItemStack (Power III / Multishot / Punch II) and are written through EnchantmentHelper.
$plusItems = & $javap -p -c -constants -cp $extract 'net.xiaoyu.addon.item.AddonItems' 2>&1 | Out-String
Check "capture non-empty: AddonItems javap" ($plusItems.Length -gt 400)
Check "plus bow: second bow item registered in the addon namespace" `
    (($plusItems -match 'changhong_bow_plus') -and ($plusItems -match 'CHANGHONG_BOW_PLUS'))
Check "plus bow: enchants written via ItemStack.enchant(Holder,int) - the source-mod hunter-bow pattern" `
    ($plusItems -match 'ItemStack\.enchant:\(')
Check "plus bow: holders taken from the dynamic ENCHANTMENT registry (registryOrThrow)" `
    (($plusItems -match 'registryOrThrow') -and ($plusItems -match 'Registries\.ENCHANTMENT'))
Check "plus bow: Power / Multishot / Punch keys all used" `
    (($plusItems -match 'Enchantments\.POWER') -and ($plusItems -match 'Enchantments\.MULTISHOT') -and ($plusItems -match 'Enchantments\.PUNCH'))
Check "plus bow: enchant levels inlined as 3 / 1 / 2" `
    (($plusItems -match 'PLUS_BOW_POWER_LEVEL = 3') -and ($plusItems -match 'PLUS_BOW_MULTISHOT_LEVEL = 1') -and ($plusItems -match 'PLUS_BOW_PUNCH_LEVEL = 2'))

$renderer = & $javap -p -c -cp $extract 'net.xiaoyu.addon.client.XianArrowRenderer' 2>&1 | Out-String
Check "capture non-empty: XianArrowRenderer javap" ($renderer.Length -gt 200)
Check "renderer: extends vanilla ArrowRenderer" ($renderer -match 'ArrowRenderer')
Check "renderer: supplies its own texture" ($renderer -match 'xian_arrow')
Check "client: renderer registered for the entity type" ($client -match 'EntityRendererRegistry')
Check "client: HUD registered from client init" ($client -match 'XiaoyuHudRenderer')

$hud = & $javap -p -c -cp $extract 'net.xiaoyu.addon.client.XiaoyuHudRenderer' 2>&1 | Out-String
Check "capture non-empty: XiaoyuHudRenderer javap" ($hud.Length -gt 300)
Check "hud: uses Fabric HudRenderCallback" ($hud -match 'HudRenderCallback')
Check "hud: clock face texture referenced" ($hud -match 'moon_sun_clock')
Check "hud: drawn only while the 20s window is active" ($hud -match 'isMoonSunWindowActive')
# 2026-09-15 (author): the user replaced the clock art with a reference photo of an ornate wall clock
# and asked for THAT hand. The face constants are inlined at compile time (invisible in bytecode), so
# they are asserted at source level; the hand is drawn from these named constants, not a gold bar.
$hudTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuHudRenderer.java')
Check "src: HUD face is 64px with the ring/glow radii scaled to it" `
    ((($hudTxt -match 'int SIZE = 64') -and ($hudTxt -match 'RING_RADIUS = 19\.0F')) -and ($hudTxt -match 'GLOW_RADIUS = 30\.0F'))
Check "src: pointer is the reference-photo leaf hand (ink blade + gold hub cap)" `
    ((($hudTxt -match 'HAND_INK') -and ($hudTxt -match 'HAND_CAP')) -and (($hudTxt -match 'HAND_LEAF_HALF') -and ($hudTxt -match 'HAND_TAIL')))
Check "src: the old plain gold rectangle hand is gone" (-not ($hudTxt -match 'HAND_COLOR'))
Check "src: hand length still reaches the Roman-numeral ring (SIZE/2 - 8)" `
    ($hudTxt -match 'HAND_LENGTH = SIZE / 2 - 8')
Check "hud: rotating hand via pose rotation (Axis/mulPose)" (($hud -match 'mulPose') -or ($hud -match 'Axis'))
# Clock hand angle must come from the SYNCED remaining ticks (one full turn == the 20 s window), not from
# a frame counter - otherwise the speed depends on the player's framerate.
Check "hud: hand angle driven by synced window ticks (one turn per window)" ($hud -match 'getMoonSunWindowTicks')

$sounds = & $javap -p -c -cp $extract 'net.xiaoyu.addon.sound.AddonSounds' 2>&1 | Out-String
Check "capture non-empty: AddonSounds javap" ($sounds.Length -gt 300)
Check "sounds: all events registered (cast / end bell / tick / bow shot)" `
    (((($sounds -match 'moon_sun_cast') -and ($sounds -match 'moon_sun_end_bell')) -and ($sounds -match 'moon_sun_tick')) -and ($sounds -match 'changhong_bow_shot'))
Check "sounds: registered into BuiltInRegistries.SOUND_EVENT" ($sounds -match 'SOUND_EVENT')
Check "sounds: variable-range SoundEvent (volume comes from the play call)" ($sounds -match 'createVariableRangeEvent')

$csounds = & $javap -p -c -cp $extract 'net.xiaoyu.addon.client.XiaoyuClientSounds' 2>&1 | Out-String
Check "capture non-empty: XiaoyuClientSounds javap" ($csounds.Length -gt 300)
Check "client sounds: ticking is client-local (SimpleSoundInstance, self only)" `
    (($csounds -match 'SimpleSoundInstance') -and ($csounds -match 'MOON_SUN_TICK'))
Check "client sounds: gated on the synced window state" ($csounds -match 'isMoonSunWindowActive')

$spawninfo = & $javap -p -c -cp $extract 'net.xiaoyu.addon.role.config.AddonSpawnInfoConfig' 2>&1 | Out-String
Check "capture non-empty: AddonSpawnInfoConfig javap" ($spawninfo.Length -gt 300)
Check "spawninfo: writes through the source config class (SpawnInfoConfig)" ($spawninfo -match 'SpawnInfoConfig')
Check "spawninfo: writes the roleDetails map (same format as other roles)" ($spawninfo -match 'roleDetails')
Check "spawninfo: persists it (HANDLER.save - the source mod never calls this itself)" ($spawninfo -match 'save')
Check "spawninfo: existing entry -> upgradeAutoWrittenDefaults -> return (never overwrites user edits)" `
    ($spawninfo -match 'upgradeAutoWrittenDefaults')
# The source mod never rewrites an entry once present, so a changed code default would silently never
# take effect. Assert the migration table exists AND carries the yaoji 5000 -> -1 hop.
$spawninfoSrc = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\config\AddonSpawnInfoConfig.java')
$spawninfoCode = Get-JavaCodeOnly $spawninfoSrc
Check "spawninfo: has an auto-written-defaults upgrade table" `
    ($spawninfoCode -match 'AUTO_WRITTEN_CHANCE_UPGRADES')
# 2026-10-22: taiyuan / youhun were missing from ensureEntry(), so the server owner could not see
# or edit them in starrailexpress-spawninfo.json (and the in-game Cloth screen) at all.
Check "spawninfo: ALL FOUR xiaoyu roles get an entry (incl. taiyuan + youhun)" `
    ((($spawninfoCode -match 'TaiyuanRoles\.TAIYUAN_ID') -and ($spawninfoCode -match 'YouhunRoles\.YOUHUN_ID')) -and `
     (($spawninfoCode -match 'AddonRoles\.CHANGHONG_XIAN_ID') -and ($spawninfoCode -match 'YaqiRoles\.YAQI_ID')))
Check "spawninfo: yaoji legacy 5000 upgrades to -1" `
    ($spawninfoCode -match 'YaqiRoles\.YAQI_ID,\s*java\.util\.Map\.of\(200,\s*5000,\s*5000,\s*-1\)')
# changhong_xian now mirrors ghost_eye (2026-10-17): chance 5000 + "at least 8 players".
Check "spawninfo: changhong_xian legacy values upgrade to 3000" `
    ($spawninfoCode -match 'AddonRoles\.CHANGHONG_XIAN_ID,\s*java\.util\.Map\.of\(7000,\s*3000,\s*5000,\s*3000,\s*4080,\s*3000,\s*200,\s*3000\)')
Check "spawninfo: changhong_xian min-player migrates to 8" `
    (($spawninfoCode -match 'AUTO_WRITTEN_NEED_PLAYER_TARGETS') -and ($spawninfoCode -match 'AddonRoles\.NEED_PLAYER_COUNT'))
Check "spawninfo: upgrade only touches untouched entries (player-count + map still default)" `
    (($spawninfoCode -match 'stillUntouched') -and ($spawninfoCode -match 'map\.isEmpty'))
# 2026-10-29: the source mod's RoleSpawnInfoEntriesAdapter#deserialize only honours keys that are
# already in createDefaultRoleInfo() -- which is built from TMMRoles.ROLES *before* addon roles are
# registered. Every third-party entry in the file was therefore silently dropped on load, and the
# backfill below then rewrote the author's defaults ("restart resets my probabilities").
Check "spawninfo: restores the entries the source adapter drops (reads the file itself)" `
    (($spawninfoCode -match 'restoreDroppedEntriesFromDisk\(\)') -and `
     ($spawninfoCode -match 'starrailexpress-spawninfo\.json'))
Check "spawninfo: restore only adds missing keys (never overwrites a loaded entry)" `
    (($spawninfoCode -match 'target\.containsKey\(id\)') -and ($spawninfoCode -match 'JsonParser\.parseString'))
Check "spawninfo: restore runs BEFORE any backfill save (ordering matters)" `
    ($spawninfoCode.IndexOf('restoreDroppedEntriesFromDisk();') -ge 0 -and `
     $spawninfoCode.IndexOf('restoreDroppedEntriesFromDisk();') -lt $spawninfoCode.IndexOf('ensureEntry(AddonRoles.CHANGHONG_XIAN_ID'))
# -1 is the source mod's own "not set" value for the player-count gates (SRERole.java:177-178);
# 0 is behaviourally equivalent ("at least 0 players") but reads as if a gate were configured.
Check "spawninfo: new entries map a 0 gate to -1 (keeps an explicit value like 8)" `
    (($spawninfoCode -match 'unsetToMinusOne') -and ($spawninfoCode -match 'count\s*==\s*0\s*\?\s*-1\s*:\s*count'))
Check "spawninfo: normalizes a legacy 0 gate back to -1" `
    (($spawninfoCode -match 'normalizePlayerCount') -and ($spawninfoCode -match 'minEnabledPlayer\s*==\s*0'))
Check "spawninfo: fully guarded (failure cannot break the game)" `
    (($spawninfo -match 'Exception table') -and ($spawninfo -match 'Throwable'))

$orient = & $javap -p -c -cp $extract 'net.xiaoyu.addon.client.XiaoyuBowOrientation' 2>&1 | Out-String
Check "capture non-empty: XiaoyuBowOrientation javap" ($orient.Length -gt 300)
Check "orientation: registers the item property predicate (re-evaluated per frame)" ($orient -match 'ItemProperties')
Check "orientation: predicate id is xiaoyu:bow_orient" ($orient -match 'bow_orient')
Check "orientation: registers a client command (no new keybind)" ($orient -match 'ClientCommandRegistrationCallback')
Check "orientation: remembers the choice across restarts" ($orient -match 'xiaoyu-client')

$instincts = & $javap -p -c -cp $extract 'net.xiaoyu.addon.client.XiaoyuInstincts' 2>&1 | Out-String
Check "instinct: uses source-mod instinct event (RoleInstinctEvents)" ($instincts -match 'RoleInstinctEvents')
Check "instinct: OBSERVER_HIGHLIGHT_EVENT registration" ($instincts -match 'OBSERVER_HIGHLIGHT_EVENT')
Check "instinct: three-state result used (TrueFalseAndCustomResult)" ($instincts -match 'TrueFalseAndCustomResult')
Check "instinct: colour applied (Color)" ($instincts -match 'Color')
Check "capture non-empty: XiaoyuInstincts javap" ($instincts.Length -gt 200)
Check "instinct: reads synced role data (ChanghongXianRoleData)" ($instincts -match 'ChanghongXianRoleData')
Check "instinct: 20-block radius inlined (ldc 20.0)" ($instincts -match '20\.0')

$skills2 = & $javap -p -c -cp $extract 'net.xiaoyu.addon.role.action.AddonSkills' 2>&1 | Out-String
Check "capture non-empty: AddonSkills javap" ($skills2.Length -gt 200)
Check "skill: shifted skill wired (sneak + G)" ($skills2 -match 'shifted')
Check "skill: awaken skill id shipped (changhong_guanri)" ($skills2 -match 'changhong_guanri')
Check "skill: awaken grants Speed III (MOVEMENT_SPEED)" ($skills2 -match 'MOVEMENT_SPEED')
Check "skill: awaken does NOT grant any jump effect (no .JUMP)" (-not ($skills2 -match '\.JUMP'))
Check "skill: awaken starts the 10s state (startAwaken)" ($skills2 -match 'startAwaken')
Check "skill: awaken speed III window inlined as 60 ticks (bipush 60)" ($skills2 -match 'bipush\s+60')

$data2 = & $javap -p -c -cp $extract 'net.xiaoyu.addon.role.state.ChanghongXianRoleData' 2>&1 | Out-String
Check "capture non-empty: ChanghongXianRoleData javap" ($data2.Length -gt 200)
Check "data: awaken state accessors (isAwakenActive + clearAwaken)" (($data2 -match 'isAwakenActive') -and ($data2 -match 'clearAwaken'))
Check "data: awaken duration inlined as 200 ticks (sipush 200)" ($data2 -match 'sipush\s+200')
Check "data: no reveal state at all (reverted to awaken-only)" `
    ((-not ($data2 -match 'isRevealActive')) -and (-not ($data2 -match 'RevealTicks')))
Check "data: awaken state persisted in NBT (AwakenTicks)" ($data2 -match 'AwakenTicks')
Check "data: no jump effect referenced at all (jump IV dropped)" (-not ($data2 -match 'JUMP'))

Check "role: passive bookkeeping present (hasTrackedPassive)" ($roles -match 'hasTrackedPassive')
Check "role: round-state cleanup present (clearRoundState)" ($roles -match 'clearRoundState')
Check "role: instinct unlocked only while awakened (client tick)" ($instincts -match 'setCanUseInstinct')
Check "role: awaken countdown ticked (tickAwaken)" ($roles -match 'tickAwaken')
Check "role: records the moon-sun cast timestamp (markMoonSunCast)" ($roles -match 'markMoonSunCast')
Check "role: 20s window query helper (isWithinMoonSunWindow)" ($roles -match 'isWithinMoonSunWindow')
Check "role: 20s window countdown ticked (tickMoonSunWindow)" ($roles -match 'tickMoonSunWindow')
Check "item: bow durability 382 (sipush 382)" ($items -match 'sipush\s+382')
}

# ---------- 3. source-level assertions (values the bytecode cannot prove) ----------
if ($env:V_ADDON) {
  $rolesTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\catalog\AddonRoles.java')
  $itemsTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\item\AddonItems.java')
  Check "src: gun pickup explicitly DISABLED" ($rolesTxt -match '\.setCanPickUpRevolver\(false\)')
  Check "src: no leftover gun-pickup enable" (-not ($rolesTxt -match '\.setCanPickUpRevolver\(true\)'))
  Check "src: bow/crossbow kill explicitly ENABLED" ($rolesTxt -match '\.setCanKillWithBowAndCrossbow\(true\)')
  Check "src: vigilante team enabled" ($rolesTxt -match '\.setVigilanteTeam\(true\)')
  Check "src: no special-map gate (applySpecialMapRoles would bypass the egg gate)" `
      (-not ($rolesTxt -match 'SpecialMapRoleMap\.'))
  Check "src: passive uses MobEffects.JUMP" ($rolesTxt -match 'MobEffects\.JUMP')
  Check "src: poison-arrow price constant = 75" ($rolesTxt -match 'POISON_ARROW_PRICE\s*=\s*75')
  Check "src: poison-arrow hold limit = 2" ($rolesTxt -match 'POISON_ARROW_MAX_HOLD\s*=\s*2')
  Check "src: poison arrow uses vanilla POISON potion" ($itemsTxt -match 'Potions\.POISON')
  Check "src: poison arrow single-stack" ($itemsTxt -match 'DataComponents\.MAX_STACK_SIZE')
  Check "src: own name key (quoted, not the source mod's)" (($itemsTxt -match 'POISON_ARROW_NAME_KEY\s*=\s*"item\.xiaoyu\.poison_arrow"') -and (-not ($itemsTxt -match '"item\.poison_arrow\.name"')))
  Check "src: isPoisonArrow detector present" ($itemsTxt -match 'isPoisonArrow')
  Check "src: special vigilante enabled (mirrors ELF)" ($rolesTxt -match '\.setSpecialVigilante\(true\)')
  # 2026-10-26 (author): back to the OFFICIAL easter-egg registration (EggRole), same class as
  # noellesroles:amon / return_traveler / bouns:best_vigilante. InitModRolesMax.autoRoleMaxCount skips
  # EggRole, so the role is gated by "egg round open (>=12 players, 15%)" -> own enableChance.
  # The role must NOT also be a special-map role: applySpecialMapRoles writes ROLE_MAX back
  # unconditionally and would void both gates (that was the real cause of "spawns every round").
  $rolesCode = Get-JavaCodeOnly $rolesTxt
  Check "src: registered as an official EggRole (no plain NormalRole)" `
      ((($rolesCode -match 'new EggRole\(') -and (-not ($rolesCode -match 'new NormalRole\('))))
  Check "src: EggRole import present" `
      ($rolesCode -match 'import\s+io\.wifi\.starrailexpress\.api\.EggRole\s*;')
  Check "src: no special-map role wiring in the actionable code" `
      (-not ($rolesCode -match 'setSpecialMapRole'))
  Check "src: spawn chance constant = 3000 (30% inside the egg gate)" `
      ($rolesCode -match 'SPAWN_CHANCE_PER_TEN_THOUSAND\s*=\s*3000')
  # Stamina bar policy (2026-10-19): innocents / vigilantes DO have a bar (finite sprint time).
  Check "src: changhong_xian keeps a stamina bar (finite sprint time)" `
      ($rolesCode -match 'CIVILIAN_MAX_SPRINT_TICKS')
  # ghost_eye uses setDefaultEnableNeededPlayerCount(8); changhong_xian mirrors it (2026-10-17).
  Check "src: need-player gate = 8 (mirrors ghost_eye)" `
      ($rolesCode -match 'NEED_PLAYER_COUNT\s*=\s*8')
  Check "src: need-player gate wired into both the v2 spawn profile and the SRE role" `
      (($rolesCode -match '\.needPlayerCount\(NEED_PLAYER_COUNT\)') -and `
       ($rolesCode -match '\.setDefaultEnableNeededPlayerCount\(NEED_PLAYER_COUNT\)'))
  Check "src: default chance wired through the same constant" `
      ($rolesCode -match '\.setDefaultEnableChance\(SPAWN_CHANCE_PER_TEN_THOUSAND\)')
  Check "src: refreshable special vigilante DISABLED (one spawn per round)" ($rolesCode -match '\.setRefreshableSpecialVigilante\(1000,\s*false\)')

  $eventsPath = Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\event\AddonEvents.java'
  Check "src: AddonEvents.java exists" (Test-Path -LiteralPath $eventsPath)
  if (Test-Path -LiteralPath $eventsPath) {
    $eventsTxt = Read-Utf8 $eventsPath
    Check "src: NO faction filter -> friendly-fire self-punish kept (source behavior)" (-not ($eventsTxt -match 'canUseKiller|isInnocent|isVictimKillerTeam'))
    Check "src: poison-arrow-only by default (KILL_WITH_ANY_ARROW = false)" ($eventsTxt -match 'KILL_WITH_ANY_ARROW\s*=\s*false')
    Check "src: death reason reuses GameConstants.DeathReasons.ARROW" ($eventsTxt -match 'GameConstants\.DeathReasons\.ARROW')
    Check "src: uses Fabric ALLOW_DAMAGE (mixin-free)" ($eventsTxt -match 'ServerLivingEntityEvents\.ALLOW_DAMAGE')
    Check "src: cleanup call is clearRoundState" ($eventsTxt -match 'clearRoundState')
  }

  $skillsTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\action\AddonSkills.java')
  Check "src: awaken skill is shifted (sneak + G)" ($skillsTxt -match '\.shifted\(true\)')
  Check "src: awaken speed amplifier = III" ($skillsTxt -match 'AWAKEN_SPEED_AMPLIFIER\s*=\s*2')
  Check "src: awaken applies MOVEMENT_SPEED" ($skillsTxt -match 'MobEffects\.MOVEMENT_SPEED')
  Check "src: spirit arrow is granted as a consumable ItemStack (not a role item)" `
      ($skillsTxt -match 'new ItemStack\(AddonItems\.XIAN_ARROW\)')
  Check "src: awaken requires prior unlock" ($skillsTxt -match 'isAwakenUnlocked\(\)')
  Check "src: locked awaken returns false (no cooldown burned)" ($skillsTxt -match 'return false;')

  $instinctsTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuInstincts.java')
  Check "src: instinct colour is GREEN" ($instinctsTxt -match 'Color\.GREEN')
  Check "src: instinct radius constant used" ($instinctsTxt -match 'AWAKEN_INSTINCT_RADIUS')
  Check "src: instinct registers on OBSERVER_HIGHLIGHT_EVENT" ($instinctsTxt -match 'OBSERVER_HIGHLIGHT_EVENT\.register')
  Check "src: instinct gated by awaken state" ($instinctsTxt -match 'isAwakenActive\(\)')
  Check "src: instinct knows nothing about a reveal state" (-not ($instinctsTxt -match 'isRevealActive'))
  Check "src: role does NOT grant instinct at definition level" (-not ($rolesTxt -match '\.setCanUseInstinct\(true\)'))
  Check "src: instinct lock follows the awaken window (setCanUseInstinct(awake))" ($instinctsTxt -match 'setCanUseInstinct\(awake\)')
  Check "src: role ticks the awaken countdown" ($rolesTxt -match 'tickAwaken\(\)')

  $tipsTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuItemTooltips.java')
  Check "src: tooltips cover bow desc" ($tipsTxt -match 'item\.xiaoyu\.changhong_bow\.desc')
  Check "src: tooltips cover spirit-arrow desc" ($tipsTxt -match 'item\.xiaoyu\.xian_arrow\.desc')
  Check "src: tooltips cover poison-arrow desc" ($tipsTxt -match 'item\.xiaoyu\.poison_arrow\.desc')
  Check "src: creative tab icon is the modded bow" ($itemsTxt -match 'icon\(\(\) -> new ItemStack\(CHANGHONG_BOW\)\)')
  Check "src: bow registered as its OWN new item (path changhong_bow)" ($itemsTxt -match 'register\("changhong_bow"')
  Check "src: item ids go through the addon namespace (XiaoyuAddon.id)" ($itemsTxt -match 'XiaoyuAddon\.id\(path\)')
  Check "src: addon ships NO assets/minecraft override directory" (-not (Test-Path -LiteralPath (Join-Path $env:V_ADDON 'src\main\resources\assets\minecraft')))

  # Art style parity: the spirit-arrow sprite must actually use the bow's three colour families,
  # otherwise "matches the bow style" would be an unverifiable claim.
  Add-Type -AssemblyName System.Drawing
  $arrowPng = Join-Path $env:V_ADDON 'src\main\resources\assets\xiaoyu\textures\item\xian_arrow.png'
  $entityPng = Join-Path $env:V_ADDON 'src\main\resources\assets\xiaoyu\textures\entity\projectiles\xian_arrow.png'
  Check "art: arrow item sprite exists on disk" (Test-Path -LiteralPath $arrowPng)
  Check "art: arrow entity sprite exists on disk" (Test-Path -LiteralPath $entityPng)
  foreach ($pair in @(@('item', $arrowPng), @('entity', $entityPng))) {
    if (-not (Test-Path -LiteralPath $pair[1])) { continue }
    $img = [System.Drawing.Bitmap]::FromFile($pair[1])
    $cyan = 0; $violet = 0; $crimson = 0; $opaque = 0
    for ($y = 0; $y -lt $img.Height; $y++) {
      for ($x = 0; $x -lt $img.Width; $x++) {
        $c = $img.GetPixel($x, $y)
        if ($c.A -eq 0) { continue }
        $opaque++
        if ($c.G -gt 170 -and $c.B -gt 170) { $cyan++ }
        elseif ($c.R -gt 120 -and $c.G -lt 110) { $crimson++ }
        elseif ($c.B -gt $c.R) { $violet++ }
      }
    }
    Write-Host ("      art/" + $pair[0] + ": opaque=" + $opaque + " cyan=" + $cyan + " violet=" + $violet + " crimson=" + $crimson)
    Check ("art: " + $pair[0] + " sprite has the bow's cyan family (head)") ($cyan -gt 0)
    Check ("art: " + $pair[0] + " sprite has the bow's violet family (shaft)") ($violet -gt 0)
    Check ("art: " + $pair[0] + " sprite has the bow's crimson family (fletching)") ($crimson -gt 0)
    $img.Dispose()
  }

  # ---- spirit arrow (3c-3): tuning constants + the "does not break blocks" promise, at source level ----
  $arrowTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\entity\XianArrowEntity.java')
  Check "src: kill box half = 1.5D (3x3x3)" ($arrowTxt -match 'KILL_BOX_HALF\s*=\s*1\.5D')
  Check "src: knockback box half = 2.5D (5x5x5)" ($arrowTxt -match 'KNOCK_BOX_HALF\s*=\s*2\.5D')
  Check "src: knockback strength = 2.0D (two blocks)" ($arrowTxt -match 'KNOCKBACK_STRENGTH\s*=\s*2\.0D')
  Check "src: explosion does NOT break blocks (no .explode( call)" (-not ($arrowTxt -match '\.explode\('))
  Check "src: kill uses the source-mod killPlayer flow" ($arrowTxt -match 'GameUtils\.killPlayer\(victim, true, shooter')
  # 2026-09-15 BUG FIX (user report: "the spirit arrow hits a player but nobody dies"):
  #   AbstractArrow.tick() runs the hit detection at offset 364~514 and only calls setPos() at offset 847,
  #   so inside onHitEntity this.position() is still the PRE-MOVE position - up to ~3 blocks short of the
  #   target with a fully charged bow - and the 3x3x3 kill box (half 1.5) simply missed the victim.
  #   The blast centre must therefore be the real hit point (EntityHitResult#getLocation()).
  Check "src: blast centre = the REAL hit point (result.getLocation, not this.position)" `
      ($arrowTxt -match 'detonate\(result\.getLocation\(\)')
  Check "src: no regression to the pre-move arrow position as the blast centre" `
      (-not ($arrowTxt -match 'detonate\(this\.position\(\)\)'))
  # 2026-09-15 (author): the WHOLE 5x5x5 is knocked back now, centre included - so the old "ring only"
  # skip (inside the 3x3x3 kill box -> skip knockback) must be gone.
  Check "src: knockback covers the centre too (no kill-box skip in the knockback loop)" `
      (-not ($arrowTxt -match 'killBox\.contains\('))
  # 2026-09-15 (author): an ENTITY hit on a player can also be swallowed whole by the vanilla gate
  # (see the bytecode note above), so the arrow re-sweeps with the same geometry. That makes
  # "hit a player -> 3x3x3 kill box" hold regardless of the server's PvP / team configuration,
  # and the log now names the path that fired so the next in-game run is conclusive.
  Check "src: player-hit fallback sweep present (own detection, vanilla geometry)" `
      ($arrowTxt -match 'sweepPlayerHits\(\)')
  Check "src: sweep uses ProjectileUtil.getEntityHitResult" `
      ($arrowTxt -match 'ProjectileUtil\.getEntityHitResult')
  Check "src: sweep clips the segment against blocks first (no through-wall kills)" `
      (($arrowTxt -match 'ClipContext') -and ($arrowTxt -match 'HitResult\.Type\.MISS'))
  Check "src: sweep is switchable (SWEEP_PLAYER_HITS)" `
      ($arrowTxt -match 'SWEEP_PLAYER_HITS\s*=\s*true')
  Check "src: sweep skips the lobby and the shooter" `
      (($arrowTxt -match 'SRE\.isLobby') -and ($arrowTxt -match 'equals\(shooter\.getUUID\(\)\)'))
  Check "src: explosion log labels the path that fired (entity/block/sweep)" `
      (($arrowTxt -match 'SOURCE_HIT_ENTITY') -and ($arrowTxt -match 'SOURCE_HIT_BLOCK') -and ($arrowTxt -match 'SOURCE_SWEEP'))
  # 2026-09-15 (author): the directly-hit player must fly AWAY FROM THE SHOOTER. Reason: the blast centre
  # now sits ON that player, so the old "away from the blast centre" degenerates to a zero vector and the
  # code fell through to the fixed (0,0,1) fallback - the observed "always knocked the same way".
  Check "src: the directly-hit entity is pushed away from the shooter" `
      (($arrowTxt -match 'living == directHit && shooter != null') -and ($arrowTxt -match 'living\.position\(\)\.subtract\(shooter\.position\(\)\)'))
  Check "src: detonate takes the direct hit and the call sites pass it" `
      (($arrowTxt -match 'detonate\(Vec3 center, String source, Entity directHit\)') -and ($arrowTxt -match 'result\.getEntity\(\)'))

  $rendererTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XianArrowRenderer.java')
  Check "src: renderer subclasses vanilla ArrowRenderer" ($rendererTxt -match 'extends ArrowRenderer<XianArrowEntity>')
  Check "src: renderer uses the addon's own entity texture" ($rendererTxt -match 'textures/entity/projectiles/xian_arrow\.png')

  $bowSrcTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\item\ChanghongBowItem.java')
  Check "src: bow lists the spirit arrow as ammo" ($bowSrcTxt -match 'stack\.is\(AddonItems\.XIAN_ARROW\)')
  Check "src: bow spawns the custom entity for that ammo" ($bowSrcTxt -match 'new XianArrowEntity\(level, shooter')
Check "src: bow shot plays the custom sound" (($bowSrcTxt -match 'AddonSounds\.CHANGHONG_BOW_SHOT') -and ($bowSrcTxt -match 'BOW_SHOT_VOLUME'))

# ---- this batch: end bell, revolver drop, one-spawn-per-round, gold clock ----
Check "src: window END plays the level bell (AddonSounds.MOON_SUN_END_BELL)" `
    ($rolesTxt -match 'AddonSounds\.MOON_SUN_END_BELL')
# NOTE (2026-09-17): `playSound(null, ...)` does NOT mean "whole dimension" - at volume 1.0 the broadcast
# radius is a flat 16 blocks (SoundEvent#getRange). The author's instruction is explicit: only the
# sneak+G AWAKENING skill becomes globally audible, the G skill (wheel) stays exactly as it was.
Check "src: the wheel's end bell still uses the plain playSound path (NOT made global)" `
    ($rolesTxt -match 'playSound\(null, player\.getX\(')
Check "src: the wheel's end bell was NOT converted to a per-player broadcast (G skill untouched)" `
    (-not ($rolesTxt -match 'ClientboundSoundPacket'))
Check "src: pressing G plays the NEW video sound (AddonSounds.MOON_SUN_CAST)" `
    (($skillsTxt -match 'AddonSounds\.MOON_SUN_CAST') -and ($skillsTxt -match 'CAST_VOLUME'))
# 2026-09-17 (author): "the awakening's sound effects must be heard by EVERY player, wherever they are".
# Root cause of the old behaviour (1.21.1 bytecode): level.playSound(null,...) does not mean "everyone" -
# except=null only avoids excluding one player, while the RANGE still comes from the volume:
# ServerLevel#playSeededSound passes SoundEvent#getRange(volume) to PlayerList.broadcast, and for a
# variable-range event getRange is a FLAT 16 blocks while volume <= 1.0 (16*volume only above 1.0).
# At volume 1.0 only players within 16 blocks of the caster received the packet.
# Fix = the source mod's own global-broadcast idiom (SREWorldBlackoutComponent#playBlackoutSound
# SREWorldBlackoutComponent.java:167-186, SREMonitorWorldComponent#triggerBroken ...:53-64):
# one ClientboundSoundPacket per player, sound position = THAT player's own position -> distance 0.
$awakenSoundCalls = @([regex]::Matches($skillsTxt, 'broadcastSoundGlobally\(')).Count
Check "src: awakening sounds go through the per-player broadcaster (1 helper + 3 calls)" ($awakenSoundCalls -eq 4)
Check "src: the awakening bell is globally broadcast (keeps BELL_VOLUME / pitch 0.8)" `
    ($skillsTxt -match 'broadcastSoundGlobally\(level, SoundEvents\.BELL_RESONATE, BELL_VOLUME, 0\.8F\)')
Check "src: the awakening beacon is globally broadcast (keeps 0.6F / 1.2F)" `
    ($skillsTxt -match 'broadcastSoundGlobally\(level, SoundEvents\.BEACON_ACTIVATE, 0\.6F, 1\.2F\)')
Check "src: the awakening music is globally broadcast (keeps AWAKEN_MUSIC_VOLUME)" `
    ($skillsTxt -match 'broadcastSoundGlobally\(level, AddonSounds\.CHANGHONG_AWAKEN_MUSIC,')
Check "src: the broadcaster sends one packet per player (ClientboundSoundPacket + connection.send)" `
    (($skillsTxt -match 'new ClientboundSoundPacket\(') -and ($skillsTxt -match 'target\.connection\.send\('))
Check "src: the broadcaster listens from the RECEIVER's own position (distance 0 -> no falloff)" `
    ($skillsTxt -match 'target\.getX\(\), target\.getY\(\), target\.getZ\(\)')
Check "src: the packet holder comes from the sound-event registry (wrapAsHolder)" `
    ($skillsTxt -match 'BuiltInRegistries\.SOUND_EVENT\.wrapAsHolder')
Check "src: the wheel's press sound is the ONLY remaining level.playSound call (untouched)" `
    (@([regex]::Matches($skillsTxt, 'level\.playSound\(null, player\.getX\(\)')).Count -eq 1)
Check "src: the clock's gear sound is still the client tick loop (untouched)" `
    ($csounds -match 'MOON_SUN_TICK')
Check "src: subtitle for the new cast sound exists in BOTH lang files" `
    ((($zhText -match '"subtitles\.xiaoyu\.moon_sun_cast"') -and ($enText -match '"subtitles\.xiaoyu\.moon_sun_cast"')))
Check "src: role does NOT start with a revolver (no initial gun)" `
    (-not ($rolesTxt -match 'new ItemStack\(TMMItems\.REVOLVER\)'))
Check "src: bow implements DropRevolverWhenDead (item-driven drop, same route as the ranger)" `
    (($bowSrcTxt -match 'implements DropRevolverWhenDead') -and ($bowSrcTxt -match 'SREItemProperties\.DropRevolverWhenDead'))
Check "src: spirit arrow comes from the G skill only (single grant site; the awakening grants none)" `
    ((@([regex]::Matches($skillsTxt, 'insertStackInFreeSlot')).Count -eq 1) -and ($skillsTxt -match 'xian_arrow_gained'))
Check "src: secondary special-vigilante refresh DISABLED (one spawn per round)" `
    ($rolesTxt -match 'setRefreshableSpecialVigilante\(1000, false\)')
Check "src: round max spawn = 1 (setDefaultMax(1) -> spawnInfo.maxSpawn)" `
    ($rolesTxt -match 'setDefaultMax\(1\)')
Check "src: spawn config override left ENABLED (role appears in starrailexpress-spawninfo)" `
    (-not ($rolesTxt -match 'setCanSetSpawnInfoInConfig\(false\)'))
$clockGen = Read-Utf8 (Join-Path $env:V_ADDON 'tools\gen_moon_sun_clock.ps1')
Check "src: clock generator uses the GOLD palette" `
    (($clockGen -match '0xE8, 0xB9, 0x3B') -and ($clockGen -match 'gold'))
# 2026-09-15 (author): the face is redrawn from the user's reference photo - ivory dial, gold beaded
# bezel, black Roman numerals, watermark medallion, minute track - generated, never an external asset.
Check "src: clock generator draws the reference design (ivory + Roman numerals + minute track)" `
    ((($clockGen -match '0xED, 0xE2, 0xCC') -and ($clockGen -match 'Times New Roman')) -and (($clockGen -match 'romans') -and ($clockGen -match 'minute track')))
Check "src: clock generator renders at 192x192 (numerals were unreadable at 48)" `
    ($clockGen -match '\$S = 192')
Check "src: clock generator keeps the hands OUT of the texture (the renderer draws the moving hand)" `
    ($clockGen -match 'HANDS are NOT part of this texture')
Check "src: spawninfo entry ensured right after role registration" `
    ($rolesTxt -match 'AddonSpawnInfoConfig\.ensureEntry\(\)')
$addonEntryTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\XiaoyuAddon.java')
Check "src: spawninfo re-ensured on server start (idempotent)" `
    (($addonEntryTxt -match 'SERVER_STARTED') -and ($addonEntryTxt -match 'AddonSpawnInfoConfig'))
$clientEntryTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuAddonClient.java')
Check "src: spawninfo re-ensured on client start (that is where the player's config file lives)" `
    (($clientEntryTxt -match 'CLIENT_STARTED') -and ($clientEntryTxt -match 'AddonSpawnInfoConfig'))
# 2026-09-24 (author): the role was made an EGG role, and because the source mod runs
# applySpecialMapRoles / applySpecialVigilanteRoles AFTER its egg roll (writing ROLE_MAX back to 1 for
# CAN_JUMP / special-vigilante roles), a LAST listener on GameInitializeEvent was needed to veto to 0.
# 2026-10-16 (author): the egg identity was REMOVED (plain NormalRole), so that veto is gone too --
# keeping it would have suppressed the role's own probability. Guard that it is really gone.
Check "src: egg gate is gone from the initializer" (-not ($addonEntryTxt -match 'AddonEggGate'))
Check "src: AddonEggGate.java deleted" (-not (Test-Path -LiteralPath (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\AddonEggGate.java')))
Check "src: no leftover isEggEnabled / setRoleMaximum meddling" `
    ((-not ($addonEntryTxt -match 'isEggEnabled')) -and (-not ($addonEntryTxt -match 'setRoleMaximum')))
  Check "src: spirit arrow item is a PLAIN Item (vanilla bows cannot use it)" ($itemsTxt -match 'XIAN_ARROW = register\("xian_arrow",\s*new Item\(')
  # 2026-09-15 (author): the 600-coin "Enhanced" bow = a second item of the same class + enchantments on
  # the stack. Multishot is a CROSSBOW enchantment in vanilla, so on a bow it is inert by design here
  # (documented in AddonItems: implementing a real 3-arrow spread is a gameplay change, not done yet).
  Check "src: plus bow registered as its own item (path changhong_bow_plus)" `
      ($itemsTxt -match 'register\("changhong_bow_plus"')
  Check "src: plus bow uses the same ChanghongBowItem + 382 durability + single stack" `
      ($itemsTxt -match 'CHANGHONG_BOW_PLUS = register\("changhong_bow_plus",\s*new ChanghongBowItem\(new Item\.Properties\(\)\.stacksTo\(1\)\.durability\(382\)\)\)')
  Check "src: plus bow enchant levels = Power 3 / Multishot 1 / Punch 2" `
      (($itemsTxt -match 'PLUS_BOW_POWER_LEVEL\s*=\s*3') -and ($itemsTxt -match 'PLUS_BOW_MULTISHOT_LEVEL\s*=\s*1') -and ($itemsTxt -match 'PLUS_BOW_PUNCH_LEVEL\s*=\s*2'))
  Check "src: plus bow enchants follow the source-mod hunter-bow pattern (holder lookup + ItemStack.enchant)" `
      (($itemsTxt -match 'registryOrThrow\(Registries\.ENCHANTMENT\)') -and ($itemsTxt -match '\.enchant\(holder, level\)'))
  Check "src: registry source registered from BOTH entry points (server + client, no player context)" `
      (($addonEntryTxt -match 'setRegistrySupplier') -and ($clientEntryTxt -match 'setRegistrySupplier'))
  Check "src: registry lookup failure degrades to an unenchanted bow (no crash)" `
      ($itemsTxt -match 'if \(registries == null\)')
  Check "src: the enhanced bow also carries enchants in the creative tab" `
      ($itemsTxt -match 'entries\.accept\(changhongBowPlus\(\)\)')
  Check "src: plus bow price constant = 600" ($rolesTxt -match 'PLUS_BOW_PRICE\s*=\s*600')
  Check "src: shop sells the plus bow through the source-mod ShopEntry flow" `
      (($rolesTxt -match 'AddonItems\.changhongBowPlus\(\)') -and ($rolesTxt -match 'new ShopEntry\(') -and ($rolesTxt -match 'ShopEntry\.Type\.WEAPON'))
  Check "src: tooltip key for the plus bow is wired" ($tipsTxt -match 'item\.xiaoyu\.changhong_bow_plus\.desc')
  Check "src: draw-state predicates registered for BOTH bows (pulling/pull are per item)" `
      ((@([regex]::Matches($clientEntryTxt, 'registerBowDrawProperties\(AddonItems\.')).Count -eq 2) -and ($clientEntryTxt -match 'CHANGHONG_BOW_PLUS'))
  Check "src: orientation switcher covers the plus bow too" `
      (((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuBowOrientation.java')) -match 'AddonItems\.CHANGHONG_BOW, AddonItems\.CHANGHONG_BOW_PLUS'))

  # Compile-time constants get INLINED into consumer bytecode (javap -c cannot show the declaration),
  # so the numeric truth of those constants is asserted at the SOURCE layer instead.
  $dataTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\state\ChanghongXianRoleData.java')
  Check "src: awaken duration constant = 20 * 10 (10s)" ($dataTxt -match 'AWAKEN_DURATION_TICKS\s*=\s*20 \* 10')
  Check "src: speed III window constant = 20 * 3 (3s)" ($dataTxt -match 'AWAKEN_SPEED_TICKS\s*=\s*20 \* 3')
  Check "src: reveal radius constant = 20.0D" ($dataTxt -match 'AWAKEN_INSTINCT_RADIUS\s*=\s*20\.0D')
  Check "src: unlock still requires 3 casts" ($dataTxt -match 'AWAKEN_REQUIRED_CASTS\s*=\s*3')
  # 2026-09-15 (author): the wheel's one-shot 3s reveal became a 10s FOLLOW aura that lights up whoever
  # stands within 5 blocks for 5s, refreshed only when the target's glow drops below 4s (packet budget).
  Check "src: aura constants live in AddonSkills (5 blocks / 5s glow / 10s aura / 4s refresh)" `
      ((($skillsTxt -match 'GLOW_RADIUS\s*=\s*5\.0D') -and ($skillsTxt -match 'GLOW_DURATION_TICKS\s*=\s*20 \* 5')) -and (($skillsTxt -match 'GLOW_AURA_TICKS\s*=\s*20 \* 10') -and ($skillsTxt -match 'GLOW_REFRESH_THRESHOLD_TICKS\s*=\s*20 \* 4')))
  Check "src: the one-shot reveal constants are gone (no INSIGHT_*) " (-not ($skillsTxt -match 'INSIGHT_'))
  Check "src: the wheel skill starts the aura (startMoonSunAura)" `
      ($skillsTxt -match 'AddonRoles\.startMoonSunAura\(player\)')
  Check "src: aura runs from the per-role server tick hook, not a one-shot loop" `
      (($rolesTxt -match 'data\.isGlowAuraActive\(\)') -and ($rolesTxt -match 'applyMoonSunAura\(player\)'))
  Check "src: aura refresh is rate-limited by the target's remaining glow (>= 4s keeps waiting)" `
      ($rolesTxt -match 'glow != null && glow\.getDuration\(\) >= AddonSkills\.GLOW_REFRESH_THRESHOLD_TICKS')
  Check "src: aura skips the caster and spectators (only OTHERS get lit)" `
      ($rolesTxt -match 'target == player \|\| !target\.isAlive\(\) \|\| target\.isSpectator\(\)')
  Check "src: role data holds the aura countdown (start / tick / clear + synced NBT key)" `
      ((($dataTxt -match 'private int glowAuraTicks') -and ($dataTxt -match 'startGlowAura')) -and (($dataTxt -match '"GlowAuraTicks"') -and ($dataTxt -match 'clearGlowAura')))
  Check "src: round-end cleanup stops the aura through the shared stop method" `
      (($rolesTxt -match 'changed \|= stopMoonSunAura\(player\)') -and ($rolesTxt -match 'data\.clearGlowAura\(\)'))
  # 2026-09-15 (author): "after the role dies the persistent highlight is still there". Root cause: the
  # SOURCE MOD's death only switches the victim to SPECTATOR (health stays), so the per-role tick hook
  # kept running the aura and kept lighting nearby players. Fix = treat spectator as gone, stop the aura
  # and remove the GLOWING we applied - only from the UUIDs we actually lit (a radius wipe would also
  # cancel someone else's glow, e.g. a ranger's spectral arrow).
  Check "src: death/spectator stops the aura and removes OUR highlights (tracked UUIDs only)" `
      ((($rolesTxt -match 'AURA_LIT') -and ($rolesTxt -match 'lit\.contains\(target\.getUUID\(\)\)')) -and ($rolesTxt -match 'removeEffect\(MobEffects\.GLOWING\)'))
  Check "src: the role tick hook treats SPECTATOR as gone (source-mod death keeps health)" `
      (($rolesTxt -match 'if \(!player\.isAlive\(\) \|\| player\.isSpectator\(\)\)') -and ($rolesTxt -match 'clearSpectatorState\(player\)'))
  Check "src: spectator cleanup also clears the awaken + 20s window countdowns (no frozen HUD)" `
      ((($rolesTxt -match 'data\.clearAwaken\(\)') -and ($rolesTxt -match 'data\.clearMoonSunWindow\(\)')) -and ($rolesTxt -match 'public static void clearSpectatorState'))
  Check "src: the death hook runs that cleanup for EVERY death, before the blessing branch" `
      ($eventsTxt -match 'AddonRoles\.clearSpectatorState\(victim\);\s*\r?\n\s*\r?\n\s*ChanghongXianRoleData')
  Check "src: the blackout-death blessing chain is untouched (window + blackout + shared blessing)" `
      ((($eventsTxt -match 'isWithinMoonSunWindow\(victim\)') -and ($eventsTxt -match 'SREWorldBlackoutComponent\.KEY\.get\(level\)\.isBlackoutActive\(\)')) -and (($eventsTxt -match 'grantLightBlessing\(target\)') -and ($eventsTxt -match 'markBlackoutDeathHandled\(\)')))
  Check "src: spectator cleanup leaves the blessing's absolute timestamp alone" `
      (-not ($rolesTxt -match 'public static void clearSpectatorState[\s\S]{0,800}?MOON_SUN_CAST_AT\.remove'))
  # 2026-09-17 (author): the music is no longer left to the 16-block-limited playSound broadcast; it is
  # packet-pushed to every player individually (root cause documented at the bell assertions above).
  Check "src: awakening music reaches every player, distance-independent (per-player packet)" `
      (($skillsTxt -match 'broadcastSoundGlobally\(level, AddonSounds\.CHANGHONG_AWAKEN_MUSIC') -and ($skillsTxt -match 'ClientboundSoundPacket'))
  Check "src: awakening title is sent to every player of the level" `
      (($skillsTxt -match 'for \(ServerPlayer \w+ : level\.players\(\)\)') -and ($skillsTxt -match 'connection\.send\(times\)'))
  Check "src: awakening title lasts 1 second (5 + 10 + 5 ticks)" `
      (($skillsTxt -match 'TITLE_FADE_IN_TICKS = 5') -and ($skillsTxt -match 'TITLE_STAY_TICKS = 10') -and ($skillsTxt -match 'TITLE_FADE_OUT_TICKS = 5'))
  Check "src: title text is translatable (key, not a hard-coded string)" `
      ($skillsTxt -match 'Component\.translatable\("title\.xiaoyu\.changhong\.awaken"\)')
  # 2026-09-14 (author): the awakening title must render GOLD, and the awakening itself must perform a
  # day/night show through the SOURCE MOD's own map-time mechanism (SRETrainWorldComponent.TimeOfDay)
  # instead of hand-rolled setDayTime magic numbers.
  Check "src: awakening title is GOLD (ChatFormatting.GOLD)" `
      ($skillsTxt -match 'withStyle\(ChatFormatting\.GOLD\)')
  # 2026-09-15 (author, revised): the sky show is "day immediately, then back to NIGHT after 10s".
  # Written the way the SOURCE MOD's own clockmaker writes world time
  # (ClockmakerPlayerComponent.java:172-175 -> ServerLevel.setDayTime), with the map-time component kept in
  # the SAME slot so its needsSync replay cannot fight it (SRETrainWorldComponent.java:167-172 replays its
  # own timeOfDay.time every tick while needsSync is true). The 10s step must not touch the next round.
  Check "src: day hold constant = 10 * 20 (10s; was 5s -> sunrise)" `
      ($skillsTxt -match 'AWAKEN_DAY_HOLD_TICKS\s*=\s*10 \* 20')
  Check "src: the show starts at the source mod's TimeOfDay DAY" `
      ($skillsTxt -match 'SRETrainWorldComponent\.TimeOfDay\.DAY')
  Check "src: the show returns to the source mod's TimeOfDay NIGHT" `
      ($skillsTxt -match 'setTimeOfDay\(SRETrainWorldComponent\.TimeOfDay\.NIGHT\)')
  Check "src: both steps write the world time directly (clockmaker style)" `
      ((@([regex]::Matches($skillsTxt, 'setDayTime\(SRETrainWorldComponent\.TimeOfDay\.\w+\.time\)')).Count -ge 2) -and ($skillsTxt -match 'new TickTask'))
  Check "src: the 10s switch is gated on 'game still running' (never changes the next round's sky)" `
      (($skillsTxt -match 'isRunning\(\)') -and ($skillsTxt -match 'SREGameWorldComponent'))
  Check "src: the show is wired into the awakening skill body" `
      ($skillsTxt -match 'startAwakenSkyShow\(level\)')
  Check "src: the show carries no hand-rolled 1000/13000 literals" `
      (-not ($skillsTxt -match 'setDayTime\(\s*(1000|13000)\b'))
  Check "src: the sunrise experiment is fully removed" (-not ($skillsTxt -match 'SUNRISE_DAY_TIME'))
  Check "src: awakening cooldown constant = 240 seconds" `
      ($skillsTxt -match 'CHANGHONG_GUANRI_COOLDOWN_SECONDS\s*=\s*240')
  $soundsTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\sound\AddonSounds.java')
  Check "src: new sound event registered under the addon namespace" `
      ($soundsTxt -match 'register\("changhong_awaken_music"\)')
  Check "src: reveal state fully reverted (no revealTicks anywhere)" (-not ($dataTxt -match 'revealTicks'))
  # NOTE: the GLOWING assertions are bytecode-layer only on purpose - the skill file's comment mentions the
  # identifier while explaining the history, so a source-text regex would be fooled (bit this project twice).
  Check "src: moon-sun window constant = 20 * 20 (20s)" ($dataTxt -match 'MOON_SUN_WINDOW_TICKS\s*=\s*20 \* 20')
  Check "src: light-blessing night vision constant = 20 * 5 (5s, was 10s)" `
      ($eventsTxt -match 'BLESSING_NIGHT_VISION_TICKS\s*=\s*20 \* 5')
  Check "src: light blessing clears blindness each time it is applied" `
      ($eventsTxt -match 'removeEffect\(MobEffects\.BLINDNESS\)')
  Check "src: light blessing clears darkness each time it is applied" `
      ($eventsTxt -match 'removeEffect\(MobEffects\.DARKNESS\)')
  Check "src: blackout death path uses the shared light blessing" `
      ($eventsTxt -match 'grantLightBlessing\(target\)')
  # 2026-09-15 (author, revised): the two blessing paths now differ in SCOPE but still share ONE
  # implementation (so they cannot drift): awakening = the caster alone, blackout death = whole lobby.
  Check "src: awakening blesses ONLY the caster (no level.players() loop in that block)" `
      (($skillsTxt -match 'AddonEvents\.grantLightBlessing\(player\)') -and ($skillsTxt -match 'awaken_light'))
  Check "src: awakening no longer iterates the level players for the blessing" `
      (-not ($skillsTxt -match 'grantLightBlessing\(target\)'))
  Check "src: awakening no longer computes a blessed head count" `
      (-not ($skillsTxt -match '\bblessed\b'))
  Check "src: blackout death path keeps the whole-lobby scope" `
      (($eventsTxt -match 'for \(ServerPlayer target : level\.players\(\)\)') -and ($eventsTxt -match 'grantLightBlessing\(target\)'))
  Check "src: both paths still funnel into ONE shared blessing implementation" `
      ((@([regex]::Matches($eventsTxt, 'public static void grantLightBlessing')).Count -eq 1) -and ($eventsTxt -match 'removeEffect\(MobEffects\.BLINDNESS\)'))
  # HUD clock (2026-09-15: "make it cooler, one full turn == the window ends"). The 24-step ring and the
  # colour ramp are compile-time constants, so they are asserted at source level; the hand angle stays
  # anchored to the SYNCED remaining ticks (bytecode assertion above) with real-time smoothing in between.
  $hudSrcTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuHudRenderer.java')
  Check "src: clock ring = 24 steps (24 * 15 deg = 360)" ($hudSrcTxt -match 'TICKS\s*=\s*24')
  Check "src: clock hand sweeps a full 360 over the window" ($hudSrcTxt -match 'progress \* 360\.0F')
  Check "src: clock colour ramps cyan -> crimson (same palette as the arrow trail)" `
      (($hudSrcTxt -match 'ARC_NEAR_RGB\s*=\s*0x7DF3FF') -and ($hudSrcTxt -match 'ARC_FAR_RGB\s*=\s*0xC2452E'))
  Check "src: clock animation is anchored to synced ticks, not a frame counter" `
      (($hudSrcTxt -match 'smoothRemainingTicks') -and (-not ($hudSrcTxt -match 'localTicks')))
  Check "src: BOTH blackout conditions enforced (window AND blackout)" (($eventsTxt -match 'isWithinMoonSunWindow') -and ($eventsTxt -match 'isBlackoutActive'))
  Check "src: casting opens the window (AddonSkills startMoonSunWindow)" ($skillsTxt -match 'data\.startMoonSunWindow\(\)')
  Check "src: casting records the server timestamp" ($skillsTxt -match 'AddonRoles\.markMoonSunCast\(player\)')

  # ---- REGRESSION GUARDS for the two in-game bugs found on 2026-09-14 ----
  # Bug A: the bow turned into a checkerboard ("mosaic") while being drawn.
  #        Client log: "Invalid rotation -22.983 found, only -45/-22.5/0/22.5/45 allowed"
  #        -> all three pulling models failed to load -> missing model. MC only accepts those five angles.
  $modelDir = Join-Path $env:V_ADDON 'src\main\resources\assets\xiaoyu\models\item'
  $legal = @(-45.0, -22.5, 0.0, 22.5, 45.0)
  foreach ($mf in @('changhong_bow.json', 'changhong_bow_plus.json', 'changhong_bow_pulling_0.json', 'changhong_bow_pulling_1.json', 'changhong_bow_pulling_2.json')) {
    $raw = Read-Utf8 (Join-Path $modelDir $mf)
    $angles = @([regex]::Matches($raw, '"angle"\s*:\s*(-?[0-9]+(?:\.[0-9]+)?)') | ForEach-Object { [double]$_.Groups[1].Value })
    $illegal = @($angles | Where-Object { $legal -notcontains $_ })
    Check "model angles legal in $mf (MC allows only -45/-22.5/0/22.5/45)" ($illegal.Count -eq 0)
  }
  $ang0 = @([regex]::Matches((Read-Utf8 (Join-Path $modelDir 'changhong_bow_pulling_0.json')), '"angle"\s*:\s*(-?[0-9.]+)') | ForEach-Object { $_.Groups[1].Value } | Select-Object -Unique)
  $ang1 = @([regex]::Matches((Read-Utf8 (Join-Path $modelDir 'changhong_bow_pulling_1.json')), '"angle"\s*:\s*(-?[0-9.]+)') | ForEach-Object { $_.Groups[1].Value } | Select-Object -Unique)
  $ang2 = @([regex]::Matches((Read-Utf8 (Join-Path $modelDir 'changhong_bow_pulling_2.json')), '"angle"\s*:\s*(-?[0-9.]+)') | ForEach-Object { $_.Groups[1].Value } | Select-Object -Unique)
  Check "src: draw stages bend 0 -> 22.5 -> 45 degrees (upper limb negative)" `
      (($ang0.Count -eq 1) -and ($ang0 -contains '0.0') `
       -and ($ang1.Count -eq 2) -and ($ang1 -contains '-22.5') -and ($ang1 -contains '22.5') `
       -and ($ang2.Count -eq 2) -and ($ang2 -contains '-45.0') -and ($ang2 -contains '45.0'))
  Check "src: bow base model has NO element rotation (only the pull stages bend)" `
      (@([regex]::Matches((Read-Utf8 (Join-Path $modelDir 'changhong_bow.json')), '"angle"')).Count -eq 0)
  # 2026-09-15: the "Enhanced" bow reuses the base geometry/texture (its own model file is a copy, so the
  # item cannot render as the missing-model checkerboard) and carries the same 24 orientation overrides.
  $plusModelPath = Join-Path $modelDir 'changhong_bow_plus.json'
  Check "src: plus-bow model exists on disk" (Test-Path -LiteralPath $plusModelPath)
  $plusModel = [IO.File]::ReadAllText($plusModelPath, [Text.Encoding]::UTF8) | ConvertFrom-Json
  Check "src: plus-bow model reuses the changhong_bow texture" ($plusModel.textures.'0' -eq 'xiaoyu:item/changhong_bow')
  Check "src: plus-bow model keeps the 28 base elements" (@($plusModel.elements).Count -eq 28)
  Check "src: plus-bow model carries the same 24 orientation overrides" `
      (@([regex]::Matches([IO.File]::ReadAllText($plusModelPath, [Text.Encoding]::UTF8), '"xiaoyu:bow_orient"')).Count -eq 24)

  # Bow ORIENTATION fix (2026-09-14, user report: "the bow model renders backwards"): the generator lays
  # the bow out with local +X = the OUTER side (dragon head, gem) and pulls the string toward local -X
  # (i.e. toward the shooter). Vanilla's
  # handheld display (Y = -90 / 260 / 90 / -280) maps local +X to world +Z = toward the holder, so the
  # model rendered backwards (dragon head + gem facing the player, string facing away). Every model file
  # must therefore carry +180 on the Y component of all four handheld perspectives.
  foreach ($mf in @('changhong_bow.json', 'changhong_bow_pulling_0.json', 'changhong_bow_pulling_1.json', 'changhong_bow_pulling_2.json')) {
    $j = [IO.File]::ReadAllText((Join-Path $modelDir $mf), [Text.Encoding]::UTF8) | ConvertFrom-Json
    Check "orientation: $mf carries a full handheld display (3 rotation components)" `
        ((@($j.display.firstperson_righthand.rotation).Count -eq 3) -and (@($j.display.thirdperson_lefthand.rotation).Count -eq 3))
    # GUI must stay UPRIGHT (no X flip) and only ever be mirrored on Y: 0 = as authored, 180 = the pose the
    # author picked (bow body left / string right, matching the vanilla bow in the inventory).
    Check "orientation: $mf GUI stays upright (gui X = 0, Y is 0 or 180)" `
        ((([Math]::Abs($j.display.gui.rotation[0])) -eq 0) -and (@(0, 180, -180) -contains $j.display.gui.rotation[1]))
  }
  $orientTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuBowOrientation.java')
  $baseModelTxt = [IO.File]::ReadAllText((Join-Path $modelDir 'changhong_bow.json'), [Text.Encoding]::UTF8)
  $orientOverrides = @([regex]::Matches($baseModelTxt, '"xiaoyu:bow_orient"')).Count
  Check "src: base bow model carries 24 orientation-keyed overrides (6 poses x 4 draw states)" ($orientOverrides -eq 24)
  Check "src: all 24 orientation variant models exist on disk" `
      (@(Get-ChildItem -LiteralPath $modelDir -Filter 'changhong_bow_o*.json' -File).Count -eq 24)
  # poses 4/5 exist because the author reported the INVENTORY and the HELD (third-person) views separately:
  # a single global flip cannot mirror one without the other, so the two groups must be settable apart.
  $pose4 = [IO.File]::ReadAllText((Join-Path $modelDir 'changhong_bow_o4.json'), [Text.Encoding]::UTF8) | ConvertFrom-Json
  $pose5 = [IO.File]::ReadAllText((Join-Path $modelDir 'changhong_bow_o5.json'), [Text.Encoding]::UTF8) | ConvertFrom-Json
  Check "src: pose 4 mirrors the inventory but leaves the HELD view at the original values" `
      (($pose4.display.gui.rotation[1] -eq 180) -and ($pose4.display.firstperson_righthand.rotation[1] -eq -90))
  Check "src: pose 5 mirrors the HELD view but leaves the inventory at the original values" `
      (($pose5.display.gui.rotation[1] -eq 0) -and ($pose5.display.firstperson_righthand.rotation[1] -eq 90))
  Check "src: orientation predicate id matches the model JSON key exactly" `
      (($orientTxt -match '"xiaoyu", "bow_orient"') -and ($baseModelTxt -match '"xiaoyu:bow_orient"'))
  Check "src: orientation switcher wired into the client initializer" `
      ((Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\client\XiaoyuAddonClient.java')) -match 'XiaoyuBowOrientation\.register\(\)')
  Check "src: orientation choice persists across restarts (config file)" ($orientTxt -match 'xiaoyu-client\.txt')
  $baseModelJson = [IO.File]::ReadAllText((Join-Path $modelDir 'changhong_bow.json'), [Text.Encoding]::UTF8) | ConvertFrom-Json
  Check "src: base model bakes the chosen pose (inventory silhouette mirrored, gui Y=180)" `
      ($baseModelJson.display.gui.rotation[1] -eq 180)
  Check "src: base model stays upright (gui X = 0, never upside down)" ($baseModelJson.display.gui.rotation[0] -eq 0)
  # The author's pick (2026-09-14): "flip the HELD pose by 180 on Y" = undo the earlier +180 on the four
  # handheld perspectives => the held view returns to the ORIGINAL vanilla-bow values while the inventory keeps
  # the Y mirror. Baked into the base model too, so the fallback render (predicate not registered) matches.
  Check "src: base bakes the HELD view at the author's values (1stR Y=-90 Z=44, 1stL Y=90 Z=-46)" `
      (($baseModelJson.display.firstperson_righthand.rotation[1] -eq -90) -and ($baseModelJson.display.firstperson_righthand.rotation[2] -eq 44) -and ($baseModelJson.display.firstperson_lefthand.rotation[1] -eq 90) -and ($baseModelJson.display.firstperson_lefthand.rotation[2] -eq -46))
  # Author-tuned third-person right hand. Source of truth = the Blockbench project the author saved by
  # hand on 2026-09-14 22:55 (changhong_bow.bbmodel saved on the author's Desktop - path kept out of this
  # file on purpose: tools/*.ps1 must stay pure ASCII or PS 5.1 mis-parses them). Every OTHER perspective
  # in that file matches this repo (note -180 === 180, and an omitted component means the default):
  #   rotation [128, 101, -105] / translation [-0.5, -0.5, 3] / scale [1.4, 1.4, 1.4]
  #   third-person LEFT [-81, 80, -93] / scale 1.4 and first-person Z 44 / -46 came from the same file
  #   (its second save, "changhong_bow (1).bbmodel").
  # Pinned so regenerating the pose variants can never silently revert the author's tuning.
  Check "src: third-person RIGHT hand matches the author's rotation [128, 101, -105]" `
      (($baseModelJson.display.thirdperson_righthand.rotation[0] -eq 128) -and ($baseModelJson.display.thirdperson_righthand.rotation[1] -eq 101) -and ($baseModelJson.display.thirdperson_righthand.rotation[2] -eq -105) -and ($pose4.display.thirdperson_righthand.rotation[1] -eq 101))
  Check "src: third-person RIGHT hand matches the author's translation [-0.5, -0.5, 3]" `
      (($baseModelJson.display.thirdperson_righthand.translation[0] -eq -0.5) -and ($baseModelJson.display.thirdperson_righthand.translation[1] -eq -0.5) -and ($baseModelJson.display.thirdperson_righthand.translation[2] -eq 3) -and ($pose4.display.thirdperson_righthand.translation[0] -eq -0.5))
  # The pose variants are REBUILT from the four source models by tools/gen_bow_orientation_variants.ps1, and
  # that generator rewrites ROTATION only. So a translation edit that skips a regeneration leaves all 24
  # variants stale, and MC then renders the old offset on every pose except the default one. Sweep all
  # changhong_bow*.json files instead of trusting base + pose 4 alone.
  $tprDrift = @()
  foreach ($mf in (Get-ChildItem -LiteralPath $modelDir -Filter 'changhong_bow*.json' -File)) {
    $mj = [IO.File]::ReadAllText($mf.FullName, [Text.Encoding]::UTF8) | ConvertFrom-Json
    $tv = $mj.display.thirdperson_righthand.translation
    if (-not (($tv[0] -eq -0.5) -and ($tv[1] -eq -0.5) -and ($tv[2] -eq 3))) { $tprDrift += $mf.Name }
  }
  Check "src: no pose variant drifts from the author's translation [-0.5, -0.5, 3] (full sweep)" ($tprDrift.Count -eq 0)
  Check "src: third-person RIGHT hand matches the author's scale 1.4" `
      (($baseModelJson.display.thirdperson_righthand.scale[0] -eq 1.4) -and ($baseModelJson.display.thirdperson_righthand.scale[1] -eq 1.4) -and ($pose4.display.thirdperson_righthand.scale[2] -eq 1.4))
  Check "src: third-person LEFT hand matches the author's [-81, 80, -93] / scale 1.4" `
      (($baseModelJson.display.thirdperson_lefthand.rotation[0] -eq -81) -and ($baseModelJson.display.thirdperson_lefthand.rotation[1] -eq 80) -and ($baseModelJson.display.thirdperson_lefthand.rotation[2] -eq -93) -and ($baseModelJson.display.thirdperson_lefthand.scale[0] -eq 1.4))
  Check "src: client default pose = 4 (held view flipped back)" ($orientTxt -match 'int DEFAULT = 4')

  # Managed registration (habitrain_core role extension API v2).
  # The role is declared via RoleDefinition + registrar.add(...), which Core turns into
  # TMMRoles.registerRole(...) itself. A leftover direct call would make add() throw
  # "Role id already exists in TMMRoles: xiaoyu:changhong_xian".
  #
  # NOTE: search ACTIONABLE code only. These files legitimately *document* the old calls in
  # comments/Javadoc (that is the whole point of the migration notes), and an earlier version of
  # this file fell into exactly that trap. Strip line comments, block comments and Javadoc first.
  $rolesJavaTxt = Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\role\catalog\AddonRoles.java')
  $rolesCode = Get-JavaCodeOnly $rolesJavaTxt
  $skillsCode = Get-JavaCodeOnly $skillsTxt

  Check "src: role registered via habitrain registrar.add (not direct TMMRoles)" `
      (($rolesCode -match 'registrar\.add\(') -and (-not ($rolesCode -match 'TMMRoles\.registerRole\(')))
  Check "src: RoleDefinition carries a roleFactory (keeps NormalRole + setRoleData working)" `
      ($rolesJavaTxt -match '\.roleFactory\(')
  # Core never calls setRoleData(); SRE resolves RoleData from the role object, so the
  # factory MUST set it or ChanghongXianRoleData silently stops being created.
  Check "src: roleFactory keeps setRoleData (SRE RoleData still created)" `
      ($rolesCode -match '\.setRoleData\(ChanghongXianRoleData::new\)')

  # RoleSkill.register(role, ...) does UNIFIED_SKILLS.put(role, list) -> it REPLACES the list.
  # Under habitrain v2 the skills are declared on the RoleDefinition instead, and Core's
  # registerSkills() ends in that same replace-semantics call. Declaring them in two batches
  # (or keeping a direct call) silently drops the first one / gets clobbered at freeze().
  $roleCalls = @([regex]::Matches($skillsCode, 'RoleSkill\.register\(')).Count
  Check "src: skills declared via RoleDefinition, no direct RoleSkill.register" ($roleCalls -eq 0)
  Check "src: the old per-skill register helpers are gone (no second overwriting call)" `
      ((-not ($skillsCode -match 'registerMoonSunWheel\(\)')) -and (-not ($skillsCode -match 'registerChanghongGuanri\(\)')))
  Check "src: skillSpecs() passes BOTH definitions in ONE ordered list" `
      (($skillsCode -match 'return List\.of\(') -and `
       ($skillsCode -match 'RoleSkillSpec\.of\(moonSunWheelDefinition\)') -and `
       ($skillsCode -match 'RoleSkillSpec\.of\(changhongGuanriDefinition\)'))
  Check "src: role definition declares the skills in one skills(...) call" `
      ($rolesCode -match '\.skills\(skillSpecs\.toArray')
} else {
  Write-Host "SKIP  source-level assertions (V_ADDON not set)"
}

# ---------- 3b. cross-check against the source mod (pricing / rule parity) ----------
if ($env:V_SRC -and -not (Test-Path -LiteralPath $env:V_SRC)) {
  Write-Host "SKIP  source-mod parity (V_SRC set but not found: $($env:V_SRC))"
}
if ($env:V_SRC -and (Test-Path -LiteralPath $env:V_SRC)) {
  $shopTxt = Read-Utf8 (Join-Path $env:V_SRC 'src\main\java\org\agmas\noellesroles\init\RoleShopHandler.java')
  $modRolesTxt = Read-Utf8 (Join-Path $env:V_SRC 'src\main\java\org\agmas\noellesroles\role\ModRoles.java')
  $m = [regex]::Match($shopTxt, 'shopEntries\.add\(new ShopEntry\(PoisonArrow,\s*(\d+),\s*ShopEntry\.Type\.WEAPON\)')
  Check "parity: source ELF shop lists a poison-arrow price" $m.Success
  if ($m.Success) {
    Write-Host ("      source(ELF) poison-arrow price = " + $m.Groups[1].Value + " ; addon = 75")
    Check "parity: addon price == ELF (ranger) price" ([int]$m.Groups[1].Value -eq 75)
  }
  Check "parity: source vigilante roles also disable gun pickup" ($modRolesTxt -match 'setCanPickUpRevolver\(false\)')
  Check "parity: source ELF allows bow/crossbow kills" ($modRolesTxt -match 'setCanKillWithBowAndCrossbow\(true\)')

  $elfMixinPath = Join-Path $env:V_SRC 'src\main\java\org\agmas\noellesroles\mixin\roles\elf\ArrowMixin.java'
  Check "parity: source ELF ArrowMixin exists (the reference implementation)" (Test-Path -LiteralPath $elfMixinPath)
  if (Test-Path -LiteralPath $elfMixinPath) {
    $elfTxt = Read-Utf8 $elfMixinPath
    Check "parity: ELF kills on arrow hit via GameUtils.killPlayer" ($elfTxt -match 'GameUtils\.killPlayer\(player, true, serverPlayer')
    Check "parity: ELF kill has NO faction filter either (self-punish kept)" (-not ($elfTxt -match 'canUseKiller|isInnocent'))
  }

  # 2026-10-27: the dispatch terminal gates on habitrain_core's OWN menu gate
  # (MenuGateApi#isBlocked), the same gate the core config menu uses; the switch lives in
  # /habi_api menugate (config/habitrain_menu_gate.json), not in an OP level.
  $dispAdmin = Get-JavaCodeOnly (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\admin\DispatchTerminalAdmin.java'))
  Check "dispatch: terminal gate is core MenuGateApi.isBlocked" ($dispAdmin -match '!MenuGateApi\.isBlocked\(player\)')
  Check "dispatch: no OP-level permission check survives on the terminal path" (-not ($dispAdmin -match 'hasPermissions|REQUIRED_PERMISSION|modifyEnableStatusRequiredPermission'))
  Check "dispatch: both open and apply re-check the gate" ((@([regex]::Matches($dispAdmin, 'if \(!isUnlocked\(player\)\)')).Count) -eq 2)
  $dispCmd = Get-JavaCodeOnly (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\XiaoyuAddon.java'))
  Check "dispatch: /xiaoyu terminal uses the same gate (console still allowed)" (($dispCmd -match 'DispatchTerminalAdmin\s*\.isUnlocked') -and ($dispCmd -match 'getPlayer\(\) == null'))

  # 2026-10-27: the terminal is also listed in the vanilla operator tab, and pushes the
  # enable/disable list to clients after saving, so the official ESC role manager (which reads
  # its OWN client-side HarpyModLoaderConfig copy) does not keep showing stale values.
  $dispItems = Get-JavaCodeOnly (Read-Utf8 (Join-Path $env:V_ADDON 'src\main\java\net\xiaoyu\addon\item\AddonItems.java'))
  Check "dispatch: terminal is listed in the vanilla op item group" (($dispItems -match 'modifyEntriesEvent\(CreativeModeTabs\.OP_BLOCKS\)') -and ($dispItems -match 'entries\.accept\(DISPATCH_TERMINAL\)'))
  # 2026-10-29: the terminal no longer toggles enable/disable (the official ESC role manager owns that
  # list; our writes looked "dead" because the official UI only refreshes on its own reload). The list is
  # still READ for the red "disabled" name, so the assertions now pin "read but never write".
  Check "dispatch: disabled list is read for the red name" ($dispAdmin -match 'hp\.disabled\.contains\(')
  Check "dispatch: admin never writes the official enable/disable list" ((-not ($dispAdmin -match 'HarpyModLoaderConfig\.HANDLER\.(save|syncToClient)\(')) -and (-not ($dispAdmin -match 'setRoleEnabled|setModifierEnabled')))
  Check "dispatch: save syncs the egg-gate config to clients too" ($dispAdmin -match 'NoellesRolesConfig\.HANDLER\.syncToClient\(player\.server\)')

  $touched = @(Get-ChildItem -LiteralPath (Join-Path $env:V_SRC 'src') -Recurse -File -Filter '*.java' |
      Where-Object { $_.LastWriteTime -gt (Get-Date '2026-09-01') })
  Check "source mod .java untouched (0 modified)" ($touched.Count -eq 0)
}

if ($extract) { Remove-Item -LiteralPath $extract -Recurse -Force -ErrorAction SilentlyContinue }
# ---- JUnit XML report: build\test-results\test\TEST-xiaoyu-verifier.xml ----
# Why this exists: `gradlew test` has NO test sources, so Gradle leaves build\test-results empty and any tool
# that looks for a canonical test report concludes "no test command detected" even though this script runs
# from `test`/`verify`/`build`. The assertions below are emitted in the standard JUnit schema so JUnit-aware
# consumers can read them. It is NOT a fake green: failures are written as <failure> and the exit code is 1.
# No new dependency (no JUnit jar) is involved.
function XmlEsc($s) {
    return ([string]$s).Replace('&', '&amp;').Replace('<', '&lt;').Replace('>', '&gt;').Replace('"', '&quot;')
}
$elapsed = [math]::Round(((Get-Date) - $script:started).TotalSeconds, 3)
$xml = New-Object System.Text.StringBuilder
$null = $xml.AppendLine('<?xml version="1.0" encoding="UTF-8"?>')
$null = $xml.AppendLine(('<testsuite name="xiaoyu-verifier" tests="{0}" failures="{1}" errors="0" skipped="0" time="{2}" timestamp="{3}">' -f `
    $script:checks, $script:fails, $elapsed, (Get-Date).ToString('s')))
foreach ($r in $script:results) {
    $head = '  <testcase classname="net.xiaoyu.addon.verify" name="' + (XmlEsc $r.name) + '" time="0"'
    if ($r.ok) { $null = $xml.AppendLine($head + '/>') }
    else {
        $null = $xml.AppendLine($head + '>')
        $null = $xml.AppendLine('    <failure message="assertion failed"/>')
        $null = $xml.AppendLine('  </testcase>')
    }
}
$null = $xml.AppendLine('</testsuite>')
try {
    $xmlDir = Join-Path $env:V_ADDON 'build\test-results\test'
    New-Item -ItemType Directory -Force -Path $xmlDir | Out-Null
    $xmlPath = Join-Path $xmlDir 'TEST-xiaoyu-verifier.xml'
    [IO.File]::WriteAllText($xmlPath, $xml.ToString(), (New-Object System.Text.UTF8Encoding($false)))
    Write-Host ("junit xml : " + $xmlPath)
} catch {
    Write-Host ("junit xml : write FAILED (" + $_.Exception.Message + ")")
}
Write-Host ""
Write-Host ("RESULT: " + ($script:checks - $script:fails) + "/" + $script:checks + " checks passed, " + $script:fails + " failed")
if ($script:fails -gt 0) { exit 1 } else { exit 0 }
