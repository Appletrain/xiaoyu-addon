# -*- coding: utf-8 -*-
"""幂等地给酒狐五子棋结算文字补语言键（保留原文件格式，只追加）。"""
import json
import os

BASE = r"E:\yuanma\xiaoyu\src\main\resources\assets\xiaoyu\lang"

ZH = {
    "message.xiaoyu.jiuhu.gomoku_view_win": "你赢了",
    "message.xiaoyu.jiuhu.gomoku_view_lose": "你输了",
    "message.xiaoyu.jiuhu.gomoku_view_draw": "平局",
    "message.xiaoyu.jiuhu.gomoku_view_fox_win": "酒狐赢了",
    "message.xiaoyu.jiuhu.gomoku_view_master_win": "主人赢了",
}

EN = {
    "message.xiaoyu.jiuhu.gomoku_view_win": "You win",
    "message.xiaoyu.jiuhu.gomoku_view_lose": "You lose",
    "message.xiaoyu.jiuhu.gomoku_view_draw": "Draw",
    "message.xiaoyu.jiuhu.gomoku_view_fox_win": "The fox wins",
    "message.xiaoyu.jiuhu.gomoku_view_master_win": "The master wins",
}


def patch(name, entries):
    path = os.path.join(BASE, name)
    with open(path, encoding="utf-8") as f:
        text = f.read()
    data = json.loads(text)
    missing = {k: v for k, v in entries.items() if k not in data}
    if not missing:
        print("%s: nothing to add (%d keys)" % (name, len(data)))
        return
    idx = text.rstrip().rfind("}")
    body = text[:idx].rstrip()
    if not body.endswith(","):
        body += ","
    lines = []
    for k, v in missing.items():
        lines.append("  " + json.dumps(k, ensure_ascii=False) + ": " + json.dumps(v, ensure_ascii=False))
    new_text = body + "\n" + ",\n".join(lines) + "\n}\n"
    json.loads(new_text)  # 先自检，坏了就不写
    with open(path, "w", encoding="utf-8", newline="\n") as f:
        f.write(new_text)
    print("%s: added %d keys, now %d" % (name, len(missing), len(data) + len(missing)))


patch("zh_cn.json", ZH)
patch("en_us.json", EN)
