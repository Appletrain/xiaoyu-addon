# -*- coding: utf-8 -*-
"""给酒狐补中英文案（zh_cn / en_us 同步）。跑一次即可，幂等。"""
import json
import io
import os

BASE = r"E:\yuanma\xiaoyu\src\main\resources\assets\xiaoyu\lang"

ZH = {
    "announcement.star.role.jiuhu": "酒狐",
    "announcement.star.goals.jiuhu": "活下去，和主人一起赢。",
    "info.screen.roleid.jiuhu": (
        "「哦呀斯密～主人。」\n\n"
        "【简介】被喂饱的狐狸会认主。\n"
        "别的玩家拿着吃的或喝的东西右键她，就是一次投喂；她只能在你喂过她之后，按 E 从喂过她的人里挑一个当主人。\n"
        "主人每喂她一次，好感度就升一级；满五级后她会拿出棋盘，和主人下一局。\n\n"
        "【注意】她自己不能吃、也不能喝；只有她头上冒出「想吃 / 想喝」的时候，投喂才喂得进去。\n"
        "主人喂错了东西，好感度会掉。\n"
        "她阵亡后会留下一座墓碑，只有主人能右键复活她 —— 代价是主人九成的 SAN、全部物品与全部金币。"
    ),
    "info.screen.roleid.jiuhu.simple": "只能被投喂、靠好感变强的平民狐狸，死后留下只有主人能开的墓碑。",
    "star.settings.role.jiuhu": (
        "【身份】平民阵营 · 酒狐\n"
        "【主动】对着喂过你的人按 E 选主人（只能选一次，主人死亡或退服后可重选）。\n"
        "【被动】被投喂时积累好感：主人每次喂食 +1 级，喂错 −1 级（最低 1 级）。\n"
        "【Lv3】可以和主人下五子棋。\n"
        "【Lv5】获得一个蛋糕，能让别人也变成酒狐。\n"
        "【阵亡】留下墓碑，只有主人能右键复活。"
    ),
    "star.story.role.jiuhu": (
        "列车上的酒狐原本是餐车里偷酒喝的小狐狸。\n"
        "她不认得路，只认得喂过她的人 —— 谁把吃的递到她嘴边，她就记住谁的气味。\n"
        "所以她的忠诚很便宜，也很贵：便宜到一块面包就能换来，贵到要拿全部家当去换她回来。"
    ),
    "key.xiaoyu.jiuhu.panel": "酒狐：选主人面板",
    "screen.xiaoyu.jiuhu.panel": "选择主人",
    "screen.xiaoyu.jiuhu.has_master": "已经有主人了（主人死亡或退服后才能重选）",
    "screen.xiaoyu.jiuhu.nobody_fed": "还没有人喂过你",
    "screen.xiaoyu.jiuhu.choose_hint": "点一个喂过你的人，让他成为你的主人",
    "screen.xiaoyu.jiuhu.favorability": "好感度 Lv%s / 5",
    "message.xiaoyu.jiuhu.first_feed": "%s 喂了你。按 E 可以选他当主人。",
    "message.xiaoyu.jiuhu.wrong_food": "现在不想吃这个……",
    "message.xiaoyu.jiuhu.level_up": "好感度提升到 Lv%s！",
    "message.xiaoyu.jiuhu.already_bound": "你已经认过主人了。",
    "message.xiaoyu.jiuhu.became_master": "%s 认你为主人了。",
    "message.xiaoyu.jiuhu.bound_to": "你已经认 %s 为主人。",
    "message.xiaoyu.jiuhu.master_gone_dead": "主人不在了……墓碑已经失效。",
    "message.xiaoyu.jiuhu.master_gone_rebind": "主人不在了，按 E 可以重新选一个。",
    "message.xiaoyu.jiuhu.revived_master": "你花光了全部家当，把 %s 复活了。",
    "message.xiaoyu.jiuhu.no_self_eat": "酒狐不能自己吃、自己喝。",
    # 台词（talkbubbles 用：服务端广播「名字 + 空格 + 台词」）
    "chat.xiaoyu.jiuhu.night1": "哦呀斯密～主人。",
    "chat.xiaoyu.jiuhu.feed10": "我也想吃好吃的东西！",
    "chat.xiaoyu.jiuhu.feed11": "能吃的话什么都行！",
    "chat.xiaoyu.jiuhu.feed1": "不摄入卡路里可活不下去哦！",
    "chat.xiaoyu.jiuhu.tamed5": "什、什么啊这是。甜甜的、软软的，简直像天界的美食。你、你莫非是天使大人！",
    "chat.xiaoyu.jiuhu.tamed10": "你就是神吗！",
    "chat.xiaoyu.jiuhu.tamed2": "这是、蛋糕！",
    "chat.xiaoyu.jiuhu.idle62": "饿……饿死啦……",
    "chat.xiaoyu.jiuhu.idle66": "那个——肚子饿了——",
    "chat.xiaoyu.jiuhu.idle68": "啊——这是肚子饿扁了呀。就这么放着不管的话，可能会饿死哦。",
    "chat.xiaoyu.jiuhu.idle77": "不干了啦！说好能吃到好多好吃的才跟来的——肚子好饿——",
    "chat.xiaoyu.jiuhu.idle15": "会给我好吃的东西的主人，最喜欢了！",
    "chat.xiaoyu.jiuhu.idle23": "主人，最——喜欢你了！",
    "chat.xiaoyu.jiuhu.death4": "哪有那么好的事嘛。",
    "chat.xiaoyu.jiuhu.idle19": "最喜欢你了主人，喜欢到想把你吃掉的程度。",
    "chat.xiaoyu.jiuhu.idle29": "今天也一起加油吧！呐！",
    "chat.xiaoyu.jiuhu.find_target8": "不会让你逃掉的！",
    "chat.xiaoyu.jiuhu.idle17": "向伟大的主人敬礼！",
    "chat.xiaoyu.jiuhu.death12": "被干掉了——",
    "chat.xiaoyu.jiuhu.death13": "就没有救了吗——！",
    "chat.xiaoyu.jiuhu.death21": "主人，你在哪里？",
    "chat.xiaoyu.jiuhu.death7": "只要你平安无事，我就……",
    "chat.xiaoyu.jiuhu.morning7": "太好了。不是梦。",
    "chat.xiaoyu.jiuhu.tamed1": "蛋糕、是蛋糕！",
    "chat.xiaoyu.jiuhu.night10": "今天也是美味的一天，哦呀斯密——",
}

EN = {
    "announcement.star.role.jiuhu": "Wine Fox",
    "announcement.star.goals.jiuhu": "Survive, and win together with your master.",
    "info.screen.roleid.jiuhu": (
        "\"Good evening, master.\"\n\n"
        "[Intro] A well-fed fox picks a master.\n"
        "Anyone holding food or a drink can right-click her to feed her; only after being fed can she press E and choose one of the people who fed her as her master.\n"
        "Each feeding by the master raises her favorability by one level; at level 5 she brings out a board and plays a game with her master.\n\n"
        "[Note] She cannot eat or drink by herself; feeding only works while she is asking for food or a drink.\n"
        "Wrong food from her master lowers favorability.\n"
        "When she dies she leaves a tombstone that only her master can right-click to revive her - at the cost of 90% of the master's SAN, all items and all coins."
    ),
    "info.screen.roleid.jiuhu.simple": "A civilian fox who can only be fed and grows stronger through favorability; leaves a tombstone only her master can open.",
    "star.settings.role.jiuhu": (
        "[Role] Civilian faction - Wine Fox\n"
        "[Active] Press E to choose a master from those who fed you (once only; can re-choose if the master dies or leaves).\n"
        "[Passive] Feeding builds favorability: +1 level per feeding by the master, -1 for wrong food (minimum level 1).\n"
        "[Lv3] Play Gomoku with your master.\n"
        "[Lv5] Gain a cake that can turn someone else into a Wine Fox.\n"
        "[Death] Leave a tombstone only your master can right-click to revive."
    ),
    "star.story.role.jiuhu": (
        "The Wine Fox on this train was a little fox that drank from the dining car.\n"
        "She never learned the way around, only the people who fed her - whoever holds food to her mouth, she remembers their scent.\n"
        "So her loyalty is cheap and expensive at once: cheap as a loaf of bread, costly as everything her master owns."
    ),
    "key.xiaoyu.jiuhu.panel": "Wine Fox: Choose Master",
    "screen.xiaoyu.jiuhu.panel": "Choose a Master",
    "screen.xiaoyu.jiuhu.has_master": "You already have a master (re-choose after the master dies or leaves)",
    "screen.xiaoyu.jiuhu.nobody_fed": "Nobody has fed you yet",
    "screen.xiaoyu.jiuhu.choose_hint": "Click someone who fed you to make them your master",
    "screen.xiaoyu.jiuhu.favorability": "Favorability Lv%s / 5",
    "message.xiaoyu.jiuhu.first_feed": "%s fed you. Press E to make them your master.",
    "message.xiaoyu.jiuhu.wrong_food": "I don't want this right now...",
    "message.xiaoyu.jiuhu.level_up": "Favorability rose to Lv%s!",
    "message.xiaoyu.jiuhu.already_bound": "You already have a master.",
    "message.xiaoyu.jiuhu.became_master": "%s has made you their master.",
    "message.xiaoyu.jiuhu.bound_to": "You now serve %s.",
    "message.xiaoyu.jiuhu.master_gone_dead": "Your master is gone... the tombstone has failed.",
    "message.xiaoyu.jiuhu.master_gone_rebind": "Your master is gone. Press E to choose another.",
    "message.xiaoyu.jiuhu.revived_master": "You spent everything you had to revive %s.",
    "message.xiaoyu.jiuhu.no_self_eat": "The Wine Fox cannot eat or drink by herself.",
    "chat.xiaoyu.jiuhu.night1": "Good evening, master.",
    "chat.xiaoyu.jiuhu.feed10": "I want something tasty too!",
    "chat.xiaoyu.jiuhu.feed11": "Anything edible is fine!",
    "chat.xiaoyu.jiuhu.feed1": "You can't live without calories, you know!",
    "chat.xiaoyu.jiuhu.tamed5": "W-what is this? So sweet and fluffy, like food from heaven. A-are you an angel?!",
    "chat.xiaoyu.jiuhu.tamed10": "Are you a god?!",
    "chat.xiaoyu.jiuhu.tamed2": "This is... cake!",
    "chat.xiaoyu.jiuhu.idle62": "Hungry... I'm starving...",
    "chat.xiaoyu.jiuhu.idle66": "Um... I'm hungry...",
    "chat.xiaoyu.jiuhu.idle68": "Ah, this is a hungry tummy. Leave it like this and I might starve to death.",
    "chat.xiaoyu.jiuhu.idle77": "No more! I only came because you said I could eat lots of tasty things - I'm hungry!",
    "chat.xiaoyu.jiuhu.idle15": "I love the master who gives me tasty things!",
    "chat.xiaoyu.jiuhu.idle23": "Master, I love you the most!",
    "chat.xiaoyu.jiuhu.death4": "There's no such good news, is there.",
    "chat.xiaoyu.jiuhu.idle19": "I love you, master - so much I could eat you up.",
    "chat.xiaoyu.jiuhu.idle29": "Let's do our best today too! Right!",
    "chat.xiaoyu.jiuhu.find_target8": "I won't let you get away!",
    "chat.xiaoyu.jiuhu.idle17": "Salute to the great master!",
    "chat.xiaoyu.jiuhu.death12": "I've been taken down...",
    "chat.xiaoyu.jiuhu.death13": "Isn't there any rescue?!",
    "chat.xiaoyu.jiuhu.death21": "Master, where are you?",
    "chat.xiaoyu.jiuhu.death7": "As long as you're safe, I...",
    "chat.xiaoyu.jiuhu.morning7": "Thank goodness. It wasn't a dream.",
    "chat.xiaoyu.jiuhu.tamed1": "Cake! It's cake!",
    "chat.xiaoyu.jiuhu.night10": "Today was delicious too. Good night...",
}


def patch(name, add):
    path = os.path.join(BASE, name)
    with io.open(path, "r", encoding="utf-8") as f:
        data = json.load(f)
    added = 0
    for k, v in add.items():
        if k not in data:
            data[k] = v
            added += 1
    with io.open(path, "w", encoding="utf-8", newline="\n") as f:
        json.dump(data, f, ensure_ascii=False, indent=2)
        f.write("\n")
    print(name, "added", added, "total", len(data))


patch("zh_cn.json", ZH)
patch("en_us.json", EN)
