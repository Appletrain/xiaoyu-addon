#!/usr/bin/env python3
"""Cross-platform delivery verifier for xiaoyu addon (Linux/Windows).

Env vars:
  V_JAR     remapped delivery jar (build/libs/xiaoyu-1.0.0.jar)
  V_DEVJAR  named dev jar (build/devlibs/xiaoyu-1.0.0-dev.jar)
  V_JAVA21  JDK bin dir containing javap
  V_ADDON   addon root dir
  V_SRC     optional upstream StarRailExpress source root
"""

from __future__ import annotations

import json
import os
import re
import shutil
import subprocess
import time
import zipfile
from xml.sax.saxutils import escape as xml_escape


def strip_java_comments(text: str) -> str:
    out = []
    i = 0
    n = len(text)
    while i < n:
        c = text[i]
        if c == '/' and i + 1 < n and text[i + 1] == '/':
            i += 2
            while i < n and text[i] not in '\n\r':
                i += 1
            continue
        if c == '/' and i + 1 < n and text[i + 1] == '*':
            i += 2
            while i + 1 < n and not (text[i] == '*' and text[i + 1] == '/'):
                i += 1
            i += 2
            continue
        if c in ('"', "'"):
            q = c
            out.append(c)
            i += 1
            while i < n:
                ch = text[i]
                out.append(ch)
                if ch == '\\' and i + 1 < n:
                    out.append(text[i + 1])
                    i += 2
                    continue
                i += 1
                if ch == q:
                    break
            continue
        out.append(c)
        i += 1
    return ''.join(out)


class Verifier:
    def __init__(self) -> None:
        self.started = time.time()
        self.results: list[tuple[str, str, str]] = []  # (name, status, message)

    def check(self, name: str, condition: bool, message: str = "assertion failed") -> None:
        if condition:
            print(f"PASS  {name}")
            self.results.append((name, "pass", ""))
        else:
            print(f"FAIL  {name}: {message}")
            self.results.append((name, "fail", message))

    def skip(self, name: str, reason: str) -> None:
        print(f"SKIP  {name}: {reason}")
        self.results.append((name, "skip", reason))


def find_javap(java_bin: str | None) -> str | None:
    exe = "javap.exe" if os.name == "nt" else "javap"
    if java_bin:
        cand = os.path.join(java_bin, exe)
        if os.path.isfile(cand):
            return cand
        cand_plain = os.path.join(java_bin, "javap")
        if os.path.isfile(cand_plain):
            return cand_plain
    return shutil.which("javap")


def read_text(path: str) -> str:
    with open(path, "r", encoding="utf-8") as f:
        return f.read()


def main() -> int:
    v = Verifier()
    jar_path = os.environ.get("V_JAR", "")
    dev_path = os.environ.get("V_DEVJAR", "")
    addon_dir = os.environ.get("V_ADDON", os.path.abspath(os.path.join(os.path.dirname(__file__), "..")))
    src_dir = os.environ.get("V_SRC", "")
    javap = find_javap(os.environ.get("V_JAVA21"))

    print(f"JAR     = {jar_path}")
    print(f"DEVJAR  = {dev_path}")
    print(f"ADDON   = {addon_dir}")
    print(f"JAVAP   = {javap or '<missing>'}")
    print()

    v.check("jar: delivery jar exists", bool(jar_path and os.path.isfile(jar_path)), f"missing {jar_path}")
    v.check("jar: dev jar exists", bool(dev_path and os.path.isfile(dev_path)), f"missing {dev_path}")

    if os.path.isfile(jar_path):
        with zipfile.ZipFile(jar_path, "r") as zf:
            bad = zf.testzip()
            v.check("jar: zip CRC integrity passes", bad is None, f"corrupt entry: {bad}")
            names = set(zf.namelist())
            v.check("jar: non-empty archive", len(names) > 20, f"only {len(names)} entries")

            # Metadata & licensing (I11 / I13)
            for req in ("fabric.mod.json", "LICENSE", "COPYING", "NOTICE", "CREDITS",
                        "assets/xiaoyu/lang/zh_cn.json", "assets/xiaoyu/lang/en_us.json",
                        "xiaoyu.mixins.json", "xiaoyu.client.mixins.json"):
                v.check(f"jar: contains {req}", req in names, f"missing entry {req}")

            if "fabric.mod.json" in names:
                fm = json.loads(zf.read("fabric.mod.json").decode("utf-8"))
                deps = fm.get("depends", {})
                v.check("meta: id is xiaoyu", fm.get("id") == "xiaoyu")
                v.check("meta: license is LGPL-3.0", fm.get("license") == "LGPL-3.0")
                v.check("meta: habitrain_core >=2.1.0", deps.get("habitrain_core") == ">=2.1.0",
                        f"got {deps.get('habitrain_core')}")
                v.check("meta: fabricloader >=0.18.2", deps.get("fabricloader") == ">=0.18.2",
                        f"got {deps.get('fabricloader')}")
                v.check("meta: geckolib >=4.9.2", deps.get("geckolib") == ">=4.9.2",
                        f"got {deps.get('geckolib')}")

            if "xiaoyu.mixins.json" in names:
                mx = json.loads(zf.read("xiaoyu.mixins.json").decode("utf-8"))
                v.check("mixin: required is true with XiaoyuMixinPlugin",
                        mx.get("required") is True
                        and mx.get("plugin") == "net.xiaoyu.addon.mixin.XiaoyuMixinPlugin")
            if "xiaoyu.client.mixins.json" in names and "xiaoyu.client.optional.mixins.json" in names:
                cmx = json.loads(zf.read("xiaoyu.client.mixins.json").decode("utf-8"))
                omx = json.loads(zf.read("xiaoyu.client.optional.mixins.json").decode("utf-8"))
                v.check("mixin: MutePsychoDroneMixin not duplicated in client mixins",
                        "MutePsychoDroneMixin" not in cmx.get("client", [])
                        and "MutePsychoDroneMixin" in omx.get("client", []))

            if "NOTICE" in names and "CREDITS" in names and "LICENSE" in names:
                license_txt = zf.read("LICENSE").decode("utf-8", errors="replace")
                notice_txt = zf.read("NOTICE").decode("utf-8", errors="replace")
                credits_txt = zf.read("CREDITS").decode("utf-8", errors="replace")
                v.check("license: LICENSE is LGPL-3.0", "GNU LESSER GENERAL PUBLIC LICENSE" in license_txt)
                v.check("license: voice attribution present in NOTICE & CREDITS",
                        "\u79cb\u91ce\u304b\u3048\u3067 (LittleMaid_PEKO) / tamemaru" in notice_txt
                        and "\u79cb\u91ce\u304b\u3048\u3067 (LittleMaid_PEKO) / tamemaru" in credits_txt)
                v.check("license: CC BY-NC-SA 4.0 attribution present",
                        "CC BY-NC-SA 4.0" in notice_txt and "CC BY-NC-SA 4.0" in credits_txt)

            # Language & JSON validity
            all_json_ok = True
            for json_name in sorted(n for n in names if n.endswith(".json")):
                try:
                    json.loads(zf.read(json_name).decode("utf-8"))
                except Exception as exc:
                    all_json_ok = False
                    v.check(f"json valid: {json_name}", False, str(exc))
            v.check("json: all bundled json files valid", all_json_ok)

            # Translation key parity (zh_cn vs en_us)
            if "assets/xiaoyu/lang/zh_cn.json" in names and "assets/xiaoyu/lang/en_us.json" in names:
                zh = json.loads(zf.read("assets/xiaoyu/lang/zh_cn.json").decode("utf-8"))
                en = json.loads(zf.read("assets/xiaoyu/lang/en_us.json").decode("utf-8"))
                v.check("lang: zh_cn and en_us key sets match and non-empty",
                        len(zh) > 0 and set(zh.keys()) == set(en.keys()),
                        f"diff zh-en={len(set(zh)-set(en))}, en-zh={len(set(en)-set(zh))}")

            # sounds.json ogg references exist inside jar
            if "assets/xiaoyu/sounds.json" in names:
                sounds_cfg = json.loads(zf.read("assets/xiaoyu/sounds.json").decode("utf-8"))
                missing_oggs = []
                for event_obj in sounds_cfg.values():
                    for snd in event_obj.get("sounds", []):
                        ref = snd.get("name") if isinstance(snd, dict) else snd
                        if isinstance(ref, str) and ref.startswith("xiaoyu:"):
                            rel = "assets/xiaoyu/sounds/" + ref.split(":", 1)[1] + ".ogg"
                            if rel not in names:
                                missing_oggs.append(rel)
                v.check("sounds: all xiaoyu:* sounds.json entries resolve to .ogg",
                        not missing_oggs, f"missing: {missing_oggs[:5]}")

            # Mixin class existence in packaged jar
            for mx_cfg_name, list_key in (
                    ("xiaoyu.mixins.json", "mixins"),
                    ("xiaoyu.client.mixins.json", "client"),
                    ("xiaoyu.client.optional.mixins.json", "client")):
                if mx_cfg_name in names:
                    mx_obj = json.loads(zf.read(mx_cfg_name).decode("utf-8"))
                    pkg = mx_obj.get("package", "").replace(".", "/")
                    missing_classes = []
                    for entry in mx_obj.get(list_key, []):
                        cls_entry = f"{pkg}/{entry.replace('.', '/')}.class"
                        if cls_entry not in names:
                            missing_classes.append(cls_entry)
                    v.check(f"mixin: all {mx_cfg_name} classes packaged",
                            not missing_classes, f"missing: {missing_classes[:5]}")

    # Bytecode check via javap
    if javap and os.path.isfile(dev_path):
        required_classes = [
            "net.xiaoyu.addon.XiaoyuAddon",
            "net.xiaoyu.addon.admin.DispatchTerminalAdmin",
            "net.xiaoyu.addon.network.DispatchApplyC2S",
            "net.xiaoyu.addon.network.DispatchSnapshotS2C",
            "net.xiaoyu.addon.role.FalseRealmManager",
            "net.xiaoyu.addon.role.JiuhuMechanics",
            "net.xiaoyu.addon.role.AddonRoundCleanup",
            "net.xiaoyu.addon.role.HabitrainRoleProvider",
            "net.xiaoyu.addon.role.TaiyuanMechanics",
            "net.xiaoyu.addon.role.YouhunMechanics",
            "net.xiaoyu.addon.mixin.XiaoyuMixinPlugin",
        ]
        res = subprocess.run([javap, "-cp", dev_path] + required_classes,
                             capture_output=True, text=True, check=False)
        v.check("bytecode: core classes resolve via javap", res.returncode == 0, res.stderr.strip())
    else:
        v.skip("bytecode: javap verification", "javap binary or dev jar missing")

    # Source-level regression contracts for B01-B05 / I01-I13 / N01
    def code(rel: str) -> str:
        path = os.path.join(addon_dir, rel)
        if not os.path.exists(path):
            # Package paths can change. Fall back to searching by class name.
            name = os.path.basename(rel)
            for root, _dirs, files in os.walk(os.path.join(addon_dir, "src", "main", "java")):
                if name in files:
                    path = os.path.join(root, name)
                    break
        return strip_java_comments(read_text(path))

    disp = code("src/main/java/net/xiaoyu/addon/admin/DispatchTerminalAdmin.java")
    v.check("B01: terminal checks OP2 or singleplayer owner + !MenuGateApi.isBlocked",
            "hasPermissions(2)" in disp and "isSingleplayerOwner" in disp and "!MenuGateApi.isBlocked(player)" in disp)
    v.check("B01: SESSIONS keyed by UUID", "Map<UUID, EditSession> SESSIONS" in disp)
    v.check("B02/I01: terminal checks config revision", "CONFIG_REVISION" in disp and "revision" in disp)

    snap_s2c = code("src/main/java/net/xiaoyu/addon/network/DispatchSnapshotS2C.java")
    v.check("I01: DispatchSnapshotS2C bounds VarInt payload", "MAX_PAYLOAD_BYTES" in snap_s2c)

    spawn_cfg = code("src/main/java/net/xiaoyu/addon/role/AddonSpawnInfoConfig.java")
    for role_id in ("HUANG_ID", "THRALL_ID", "GAOXIAODI_ID", "JIUHU_ID"):
        v.check(f"I06: AddonSpawnInfoConfig ownIds includes {role_id}", role_id in spawn_cfg)
    v.check("I06: schema marker present instead of pattern guessing", "SCHEMA_VERSION" in spawn_cfg)

    false_realm = code("src/main/java/net/xiaoyu/addon/role/FalseRealmManager.java")
    v.check("B03: FalseRealmManager emits MatchRollbackEvents",
            "MatchRollbackEvents.SNAPSHOT" in false_realm
            and "MatchRollbackEvents.RESTORE" in false_realm
            and "MatchRollbackEvents.DISCARD" in false_realm)
    v.check("B03: FalseRealmManager filters tarotExcluded and guards empty restore",
            "computeRestoredPlayers" in false_realm and "!restoredPlayers.isEmpty()" in false_realm)
    v.check("B03: FalseRealmManager truncates replay timeline after online restore loop",
            "restoreReplayTimeline(cast.replayTimelineSize());" in false_realm
            and "restoreReplayTimeline(replaySizeBefore);" in false_realm)
    v.check("B03: FalseRealmManager uses EffectOwnershipApi", "EffectOwnershipApi" in false_realm)
    v.check("B03: FalseRealmManager handles MatchRestStateApi", "MatchRestStateApi" in false_realm)

    wanfa_chat = code("src/main/java/net/xiaoyu/addon/item/WanfaChatCast.java")
    v.check("B04: WanfaChatCast keys PENDING by UUID and checks roundId",
            "Map<UUID, Pending>" in wanfa_chat and "roundId" in wanfa_chat)

    jiuhu_mech = code("src/main/java/net/xiaoyu/addon/role/JiuhuMechanics.java")
    v.check("B05: JiuhuMechanics supports MatchRestStateApi on tryRevive", "MatchRestStateApi" in jiuhu_mech)
    # One revive is allowed per round. This guards against restoring unlimited revives.
    v.check("B06: Jiuhu revive is limited to once per round",
            "!data.isRevived()" in jiuhu_mech and "data.setRevived(true)" in jiuhu_mech,
            "revived guard or flag write removed from JiuhuMechanics")
    v.check("I09: JiuhuMechanics transforms via RoleChangeApi", "RoleChangeApi.instance().transform" in jiuhu_mech)

    taiyuan = code("src/main/java/net/xiaoyu/addon/role/TaiyuanMechanics.java")
    youhun = code("src/main/java/net/xiaoyu/addon/role/YouhunMechanics.java")
    v.check("I09: Youhun/Taiyuan migrate changeRole to RoleChangeApi",
            "RoleUtils.changeRole" not in taiyuan
            and "RoleUtils.changeRole" not in youhun
            and "RoleUtils.changeRole" not in jiuhu_mech
            and "RoleChangeApi.instance().transform" in youhun
            and "RoleChangeApi.instance().transform" in taiyuan)
    v.check("I05: Taiyuan/Youhun enforce host occupancy check",
            "isHostOccupied" in taiyuan and "isHostOccupied" in youhun)

    xiaoyu_main = code("src/main/java/net/xiaoyu/addon/XiaoyuAddon.java")
    v.check("I07: jiuhu voice command does not unlock progression",
            "setVoiceUnlocked(true)" not in xiaoyu_main)

    addon_roles = code("src/main/java/net/xiaoyu/addon/role/AddonRoles.java")
    m_reg = re.search(r"registerViaHabitrain\(RoleExtensionRegistrar registrar\)\s*\{(.*?)\n\s*\}",
                      addon_roles, re.S)
    reg_body = m_reg.group(1) if m_reg else ""
    v.check("I08/N01: registerViaHabitrain is purely declarative (no static bind/companion/config)",
            bool(reg_body)
            and "CHANGHONG_XIAN =" not in reg_body
            and "bindCompanion" not in reg_body
            and "ensureEntry" not in reg_body
            and "bindCommittedRolesIfReady" in addon_roles
            and "verifyCommittedOrLogError" in addon_roles)

    taiyuan_events = code("src/main/java/net/xiaoyu/addon/event/TaiyuanEvents.java")
    v.check("I05: TaiyuanEvents releases hosts on DISCONNECT/OnPlayerDeath/SERVER_STOPPING",
            "DISCONNECT.register" in taiyuan_events
            and "SERVER_STOPPING.register" in taiyuan_events
            and "onHostDeath" in taiyuan_events)

    v.check("I10: TaiyuanMechanics resolveEntity uses getEntity instead of getAllEntities",
            "getEntity(id)" in taiyuan and "getAllEntities()" not in taiyuan)
    addon_events = code("src/main/java/net/xiaoyu/addon/event/AddonEvents.java")
    v.check("I10: AddonEvents consolidates END_SERVER_TICK into single handler",
            len(re.findall(r"END_SERVER_TICK\.register", addon_events)) == 1)

    tomb_entity = code("src/main/java/net/xiaoyu/addon/entity/JiuhuTombstoneEntity.java")
    v.check("B05: JiuhuTombstoneEntity validates live round on tick", "public void tick()" in tomb_entity)

    jiuhu_visibility = code("src/main/java/net/xiaoyu/addon/role/behavior/JiuhuNameVisibility.java")
    jiuhu_name_client = code("src/main/java/net/xiaoyu/addon/client/JiuhuNameVisibilityClient.java")
    jiuhu_client_support = code("src/main/java/net/xiaoyu/addon/client/JiuhuClientSupport.java")
    v.check("I14: Jiuhu appearance sync refreshes on round, role, and connection lifecycle",
            all(token in jiuhu_visibility for token in (
                "OnGameStarted.EVENT.register", "OnGameEnd.EVENT.register",
                "ModdedRoleAssigned.EVENT.register", "ModdedRoleRemoved.EVENT.register",
                "ServerPlayConnectionEvents.JOIN.register", "ServerPlayConnectionEvents.DISCONNECT.register")))
    v.check("I14: Jiuhu name mask targets killer/neutral observers and preserves vigilantes",
            "game.isKillerTeam(viewer)" in jiuhu_visibility
            and "role.isNeutrals()" in jiuhu_visibility
            and "!role.isVigilanteTeam()" in jiuhu_visibility)
    v.check("I14: Jiuhu name rendering uses obfuscation and synced UUID state",
            "RENDER_PLAYER_NAME" in jiuhu_name_client
            and "ChatFormatting.OBFUSCATED" in jiuhu_name_client
            and "JiuhuNameVisibilityClient.isFox" in jiuhu_client_support)

    external_death_cause = code("src/main/java/net/xiaoyu/addon/event/ExternalDeathCause.java")
    jiuhu_death_mixin = code("src/main/java/net/xiaoyu/addon/mixin/JiuhuExternalDeathMixin.java")
    v.check("I15: Jiuhu external death resolves projectile owners and excludes self-attacks",
            "source.getEntity()" in external_death_cause
            and "source.getDirectEntity()" in external_death_cause
            and "projectile.getOwner()" in external_death_cause
            and "player != victim" in external_death_cause
            and "ExternalDeathCause.resolveAttacker(source, self)" in jiuhu_death_mixin)

    changhong_arrow_mixin = code("src/main/java/net/xiaoyu/addon/mixin/ChanghongPoisonArrowMixin.java")
    v.check("I16: Changhong poison arrow uses official hit/death path outside ALLOW_DAMAGE",
            "@Mixin(value = AbstractArrow.class, priority = 900)" in changhong_arrow_mixin
            and "onHitEntity(Lnet/minecraft/world/phys/EntityHitResult;)V" in changhong_arrow_mixin
            and "AddonItems.isPoisonArrow(arrow.getPickupItemStackOrigin())" in changhong_arrow_mixin
            and "GameUtils.killPlayer(victim, true, shooter, GameConstants.DeathReasons.ARROW)" in changhong_arrow_mixin
            and "ALLOW_DAMAGE.register" not in addon_events
            and "ChanghongPoisonArrowMixin" in read_text(
                os.path.join(addon_dir, "src/main/resources/xiaoyu.mixins.json")))

    gomoku_be = code("src/main/java/net/xiaoyu/addon/block/JiuhuGomokuBlockEntity.java")
    v.check("I02: JiuhuGomokuBlockEntity validates roundId and participant pair",
            "isActiveParticipantPair" in gomoku_be and "roundId" in gomoku_be)
    v.check("I02: JiuhuGomokuBlockEntity clearOwnerBoard checks board coordinates match",
            "data.getBoardX() == worldPosition.getX()" in gomoku_be
            and "dimId.equals(data.getBoardDim())" in gomoku_be)

    round_cleanup = code("src/main/java/net/xiaoyu/addon/role/AddonRoundCleanup.java")
    v.check("I03: AddonRoundCleanup does not unconditionally call cleanupForRoundEnd in lobby",
            "TaiyuanMechanics.cleanupForRoundEnd" not in round_cleanup
            and "beginRound" in round_cleanup)

    yaqi_fx = code("src/main/java/net/xiaoyu/addon/role/YaqiClientEffects.java")
    jiuhu_voice = code("src/main/java/net/xiaoyu/addon/role/JiuhuVoice.java")
    v.check("I03: YaqiClientEffects and JiuhuVoice track shared effects via EffectOwnershipApi",
            "EffectOwnershipApi" in yaqi_fx and "EffectOwnershipApi" in jiuhu_voice)

    v.check("I03: TaiyuanMechanics cleanupRoleLost preserves SPECTATOR_GRANTED for restoreBody",
            not re.search(r"cleanupRoleLost\s*\([^)]*\)\s*\{.*?SPECTATOR_GRANTED\.remove", taiyuan, re.S))

    traitor_reward = code("src/main/java/net/xiaoyu/addon/mixin/TraitorTaskRewardMixin.java")
    v.check("SRE-5.0: TraitorTaskRewardMixin restricts Redirect to ordinal = 0",
            "ordinal = 0" in traitor_reward)

    # Optional upstream parity checks
    if src_dir and os.path.isdir(src_dir):
        role_shop = os.path.join(src_dir, "src/main/java/org/agmas/noellesroles/init/RoleShopHandler.java")
        if os.path.isfile(role_shop):
            m = re.search(r"shopEntries\.add\(new ShopEntry\(PoisonArrow,\s*(\d+),\s*ShopEntry\.Type\.WEAPON\)",
                          read_text(role_shop))
            v.check("parity: source ELF poison-arrow price == 75", bool(m and int(m.group(1)) == 75))
        else:
            v.skip("parity: source ELF RoleShopHandler", f"not found in {src_dir}")
    else:
        v.skip("parity: upstream source comparison", "V_SRC not provided or absent")

    # SFTP credential hygiene check (I12)
    for ps in ("tools/sftp_put.ps1", "tools/sftp_get.ps1", "tools/sftp_probe.ps1"):
        p = os.path.join(addon_dir, ps)
        if os.path.isfile(p):
            txt = read_text(p)
            v.check(f"I12: {ps} restricts temp file ACL and cleans in finally",
                    "finally" in txt and "Remove-Item" in txt and "Protect-PrivateTempFile" in txt)

    # Emit JUnit XML with accurate pass/fail/skip counts
    xml_dir = os.path.join(addon_dir, "build", "test-results", "test")
    os.makedirs(xml_dir, exist_ok=True)
    xml_path = os.path.join(xml_dir, "TEST-xiaoyu-verifier.xml")

    total = len(v.results)
    failures = sum(1 for _, st, _ in v.results if st == "fail")
    skipped = sum(1 for _, st, _ in v.results if st == "skip")
    elapsed = round(time.time() - v.started, 3)

    lines = [
        '<?xml version="1.0" encoding="UTF-8"?>',
        f'<testsuite name="xiaoyu-verifier" tests="{total}" failures="{failures}" errors="0" skipped="{skipped}" time="{elapsed}">',
    ]
    for name, st, msg in v.results:
        attr = f'  <testcase classname="net.xiaoyu.addon.verify" name="{xml_escape(name)}" time="0"'
        if st == "pass":
            lines.append(attr + "/>")
        elif st == "fail":
            lines.append(attr + ">")
            lines.append(f'    <failure message="{xml_escape(msg)}"/>')
            lines.append("  </testcase>")
        else:
            lines.append(attr + ">")
            lines.append(f'    <skipped message="{xml_escape(msg)}"/>')
            lines.append("  </testcase>")
    lines.append("</testsuite>")
    with open(xml_path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")

    passed = total - failures - skipped
    print(f"\njunit xml : {xml_path}")
    print(f"RESULT: {passed}/{total} checks passed, {failures} failed, {skipped} skipped")
    return 1 if failures > 0 else 0


if __name__ == "__main__":
    raise SystemExit(main())
