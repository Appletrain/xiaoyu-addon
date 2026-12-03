# -*- coding: utf-8 -*-
"""酒狐改「E 开背包 + 背包内点头像认主」：删掉独立面板的语言键，补背包内提示键。"""
import json
import os

BASE = r"E:\yuanma\xiaoyu\src\main\resources\assets\xiaoyu\lang"

REMOVE = [
    "key.xiaoyu.jiuhu.panel",
    "screen.xiaoyu.jiuhu.panel",
    "screen.xiaoyu.jiuhu.has_master",
    "screen.xiaoyu.jiuhu.nobody_fed",
    "screen.xiaoyu.jiuhu.choose_hint",
    "screen.xiaoyu.jiuhu.favorability",
]

ADD = {
    "zh_cn.json": {
        "hud.xiaoyu.jiuhu.pick_master": "点头像，认他做主人（喂过你的人才算）",
        "hud.xiaoyu.jiuhu.master_bound": "你已经有主人了",
        "hud.xiaoyu.jiuhu.current_master": "（主人）",
    },
    "en_us.json": {
        "hud.xiaoyu.jiuhu.pick_master": "Click a head to make them your master (only players who fed you)",
        "hud.xiaoyu.jiuhu.master_bound": "You already have a master",
        "hud.xiaoyu.jiuhu.current_master": " (master)",
    },
}


def rewrite(path, text):
    json.loads(text)  # 自检
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(text)


def patch(name):
    path = os.path.join(BASE, name)
    with open(path, encoding="utf-8") as f:
        text = f.read()
    data = json.loads(text)

    # 按行删除（保留其它行的原始排版）
    lines = text.splitlines()
    kept = []
    for line in lines:
        key = None
        s = line.strip()
        if s.startswith('"'):
            key = s[1:s.index('"', 1)]
        if key in REMOVE:
            continue
        kept.append(line)
    text = "\n".join(kept) + "\n"
    data = json.loads(text)

    missing = {k: v for k, v in ADD[name].items() if k not in data}
    if missing:
        body = text.rstrip()
        body = body[:body.rfind("}")].rstrip()
        if not body.endswith(","):
            body += ","
        add_lines = ["  " + json.dumps(k, ensure_ascii=False) + ": " + json.dumps(v, ensure_ascii=False)
                     for k, v in missing.items()]
        text = body + "\n" + ",\n".join(add_lines) + "\n}\n"

    rewrite(path, text)
    print("%s: removed %d, added %d, now %d keys"
          % (name, len(REMOVE), len(missing), len(json.loads(text))))


patch("zh_cn.json")
patch("en_us.json")
