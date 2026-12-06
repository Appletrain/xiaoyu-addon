# -*- coding: utf-8 -*-
"""把 net.xiaoyu.addon.role 按职责拆成子包，并修正全工程的 import。

只做机械搬运：package 声明、import、全限定名替换；不碰任何逻辑。
"""
import os
import re

ROOT = r"E:\yuanma\xiaoyu\src\main\java"
ROLE = os.path.join(ROOT, "net", "xiaoyu", "addon", "role")

MAPPING = {
    # catalog：角色声明与注册入口
    "AddonRoles": "catalog",
    "HabitrainRoleProvider": "catalog",
    "GaoxiaodiRoles": "catalog",
    "HuangRoles": "catalog",
    "JiuhuRoles": "catalog",
    "TaiyuanRoles": "catalog",
    "YaqiRoles": "catalog",
    "YouhunRoles": "catalog",
    # state：RoleData 与数据载体
    "ChanghongXianRoleData": "state",
    "GaoxiaodiRoleData": "state",
    "HuangRoleData": "state",
    "HuangThrallRoleData": "state",
    "JiuhuRoleData": "state",
    "TaiyuanRoleData": "state",
    "YaqiAnimalState": "state",
    "YaqiRoleData": "state",
    "YouhunRoleData": "state",
    "AnimalForm": "state",
    # behavior：被动机制、状态机、清扫
    "AddonRoundCleanup": "behavior",
    "DisguiseNames": "behavior",
    "FalseRealmManager": "behavior",
    "GunDropGuard": "behavior",
    "InheritedSkills": "behavior",
    "JiuhuLines": "behavior",
    "JiuhuMechanics": "behavior",
    "SkinBorrow": "behavior",
    "TaiyuanMechanics": "behavior",
    "TraitorKillReward": "behavior",
    "Traitors": "behavior",
    "WanyeBloodMechanic": "behavior",
    "YouhunMechanics": "behavior",
    # action：技能、商店、棋盘、变声
    "AddonSkills": "action",
    "HuangThrallSkills": "action",
    "JiuhuGomoku": "action",
    "JiuhuSkills": "action",
    "JiuhuVoice": "action",
    "TaiyuanShop": "action",
    "TaiyuanSkills": "action",
    "TaiyuanSpawnMusic": "action",
    "YaqiClientEffects": "action",
    "YaqiShop": "action",
    "YaqiSkills": "action",
    # config：刷新概率与旁路存档
    "AddonSpawnInfoConfig": "config",
}

OLD_PKG = "net.xiaoyu.addon.role"
files = {}
for dirpath, _dirnames, filenames in os.walk(ROOT):
    for fn in filenames:
        if fn.endswith(".java"):
            files[os.path.join(dirpath, fn)] = None

# 校验：映射里的类都存在
for name in MAPPING:
    path = os.path.join(ROLE, name + ".java")
    if not os.path.exists(path):
        raise SystemExit("missing: " + path)

new_fqn = {name: "%s.%s.%s" % (OLD_PKG, MAPPING[name], name) for name in MAPPING}

def read(p):
    with open(p, encoding="utf-8") as f:
        return f.read()

def write(p, s):
    with open(p, "w", encoding="utf-8", newline="\n") as f:
        f.write(s)

moved = 0
imports_added = 0
for path in list(files):
    src = read(path)
    m = re.search(r"^package\s+([\w.]+);", src, re.M)
    if not m:
        continue
    pkg = m.group(1)
    base = os.path.basename(path)[:-5]
    new_pkg = pkg
    if os.path.dirname(path) == ROLE and base in MAPPING:
        new_pkg = OLD_PKG + "." + MAPPING[base]
        src = re.sub(r"^package\s+[\w.]+;", "package %s;" % new_pkg, src, count=1, flags=re.M)
        moved += 1

    # 全限定名替换（import 或代码内直接写 FQN）
    for name, fqn in new_fqn.items():
        src = re.sub(r"\b%s\.%s\b" % (re.escape(OLD_PKG), name), fqn, src)

    # 补 import：文件里用到被搬走的简单类名，且新包不同、且还没 import
    used = set(re.findall(r"\b([A-Z][A-Za-z0-9_]*)\b", src))
    need = []
    for name in used & set(MAPPING):
        fqn = new_fqn[name]
        if fqn.rsplit(".", 1)[0] == new_pkg:
            continue
        if re.search(r"^import\s+%s;" % re.escape(fqn), src, re.M):
            continue
        need.append(fqn)
    if need:
        need.sort()
        block = "\n".join("import %s;" % f for f in need)
        # 插在最后一个 import 之后；没有 import 就插在 package 之后
        last = None
        for mm in re.finditer(r"^import\s+[\w.*]+;\s*$", src, re.M):
            last = mm
        if last:
            src = src[:last.end()] + "\n" + block + src[last.end():]
        else:
            src = re.sub(r"(^package\s+[\w.]+;\s*$)", r"\1\n\n" + block, src, count=1, flags=re.M)
        imports_added += len(need)

    write(path, src)

# 物理移动
for name, sub in MAPPING.items():
    srcp = os.path.join(ROLE, name + ".java")
    dst_dir = os.path.join(ROLE, sub)
    os.makedirs(dst_dir, exist_ok=True)
    dstp = os.path.join(dst_dir, name + ".java")
    os.replace(srcp, dstp)

print("moved", moved, "imports_added", imports_added)
for name in sorted(MAPPING):
    print("  %-28s -> role/%s" % (name, MAPPING[name]))
