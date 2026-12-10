# 酒狐（`xiaoyu:jiuhu`）设计定稿

> 状态：**设计定稿 2026-11-29**，等小鱼过目后开始编码。
> 投稿人：叶子。实现者：lead。
> 规则来源：`m00470`（19 条拍板）、`m00511`（五子棋形态）、`m00536`（墓碑 A）、`m00751`（0 级无墓碑 + 改成源模型）、`m00794`（只带基础款）、`m00798`（22 项清单逐条回答）。
> 本文是**唯一实现依据**；与 README/AGENTS 旧记录冲突时以本文为准。

---

## 0. 一句话

平民阵营的狐狸女仆：被投喂后认主，靠主人继续喂食升级，逐步解锁「墓碑复活 / 五子棋 / 蛋糕传教」三件事。

---

## 1. 规则总表（定稿）

| 编号 | 项目 | 定稿 |
|---|---|---|
| A1 | 角色 id | `xiaoyu:jiuhu`（path `jiuhu`） |
| A2 | 公告颜色 | `0xE8A33D`（琥珀酒金） |
| A3 | 刷新 | `max 1`、`≥8 人`、`enableChance 5000`（后续由服主用刷新概率工具调） |
| A4 | 可复制/可继承 | **不可**（带主仆/好感状态，复制会串状态） |
| A5 | 技能键 | 官方技能链：`G` 释放当前技能、`Y` 切换技能；`E` 打开主仆面板 |
| A6 | 目标文案 | 「活下去，和主人一起赢。」 |
| B1 | 谁能喂 | 任何非旁观玩家（杀手也能喂） |
| B2 | 喂食门槛 | **只有酒狐当前刷到「吃东西」或「喝水」任务时**才能被喂 |
| B3 | 酒狐自己吃喝 | 完全禁止（食物 + 饮品，含药水/牛奶），照丰饶猪 |
| B4 | 喂食者名单 | 每局重置 |
| C1 | 好感档位 | 喂食者喂 1 次 → Lv0（可绑定）；主人第 1 次喂 → Lv1 …… 第 5 次 → Lv5（共 6 次） |
| C2 | 掉级 | 主人喂错种类（有喝水任务却喂食物 / 反之）−1，最低 Lv1；非主人喂错不扣 |
| C3 | HUD | 显示 5 格好感度（自己 + 主人可见） |
| D1 | 死亡时自身物品 | 清空（金币也清空），尸体不进墓碑 |
| D2 | 复活的「全部道具」 | 含钥匙、信件（主人是真下血本） |
| D3 | 墓碑 | 不可破坏、不可推动 |
| D4 | 复活距离 | 不限，右键即可 |
| D5 | 死亡掉落 | 不掉落 |
| E1 | 棋局奖励 | 主人赢：100 金币 + 好感 +1；酒狐赢：变声器（本期留空接口） |
| E2 | 先手 | 酒狐（黑） |
| E3 | 放置距离 | 5 格内 |
| E4 | 中断条件 | 见 §7.4（7 条） |
| E5 | 下棋影响好感 | 不影响 |
| F1 | 多个酒狐 | **允许**。吃蛋糕变成的酒狐是**独立个体**，有自己的主人/好感/墓碑；原酒狐不受影响 |
| F2 | 蛋糕来源 | Lv5 达成时由技能发放（一次性） |
| F3 | 吃蛋糕的原职业 | 直接覆盖（`changeRole`），原职业作废 |
| F4 | 变身持续 | 到对局结束 |
| F5 | 酒狐自己吃蛋糕 | 不能 |
| G1 | 台词呈现 | 走**聊天栏**（`玩家名 台词`），由整合包自带 `talkbubbles` 自动转成头顶气泡；不自建渲染（见 §9.1） |
| G2 | 语音范围 | 16 格内 |
| G3 | 受击台词 | 加；不加「发现敌人」 |
| G4 | 同场景多条 | 随机，连续两次不重复 |
| H1 | 开局金币 | 清空（归零） |
| H2 | 物品权限 | 能捡、能用（平民常规） |
| H3 | E 面板空态 | 显示「还没有人喂过我…」 |
| — | 开局背包 | 保留房间钥匙（`TMMItems.KEY`）+ 信件（`ModItems.LETTER_ITEM`），其它全清 |
| — | 商店 | 无（`getShopEntries()` 返回空表） |
| — | 开局介绍 | 「哦呀斯密」 |

---

## 2. 角色注册

`role/JiuhuRoles.java`：

```java
ID = XiaoyuAddon.id("jiuhu");
ROLE_COLOR = 0xE8A33D;
SPAWN_CHANCE_PER_TEN_THOUSAND = 5000;
NEED_PLAYER_COUNT = 8;
```

- 工厂返回 `NormalRole(ID, ROLE_COLOR, true /*innocent*/, false /*canUseKiller*/,
  SRERole.MoodType.REAL, TMMRoles.CIVILIAN_MAX_SPRINT_TICKS, false /*canSeeTime*/)`。
- 链式：`.setRoleData(JiuhuRoleData::new)`、`.setDefaultMax(1)`、
  `.setDefaultEnableChance(5000)`、`.setDefaultEnableNeededPlayerCount(8)`、
  `.setCanBeRandomedByOtherRoles(false)`。
- **不写** `setSpecialMapRole`（本角色不是彩蛋角色，也不是特殊地图角色）。
- `RoleDefinition` 的 `.faction(RoleFactionProfile.innocent().notNeutral())`、
  `.compatibility(canSeeCoin())`、`.skills(...)`、`.roleFactory(...)`。
- 在 `AddonRoles.registerViaHabitrain()` 里加一行 `JiuhuRoles.register(registrar)`。

> 不透视、不看时间、无独立胜利：`NormalRole` 的 `isInnocent=true` + `canUseKiller=false` +
> `canSeeTime=false` 已经全部满足，**不要**再叠 `setAllInstinctType` 之类。

---

## 3. 状态数据 `role/JiuhuRoleData.java`

`extends SimpleRoleData`（每玩家一份，服务端权威）：

| 字段 | 类型 | 说明 |
|---|---|---|
| `master` | `UUID`(nullable) | 主人 |
| `favorability` | `int` 0..5 | 0 = 被喂过但还没选主人 |
| `fedBy` | `Set<UUID>` | 喂过我的人（面板候选） |
| `cakeGranted` | `boolean` | Lv5 的蛋糕是否已发 |
| `voiceId` | `int` | 变声器预留（0 = 无） |
| `boardPos` | `BlockPos`(nullable) | 我当前的棋盘 |
| `boardDim` | `ResourceKey<Level>`(nullable) | 棋盘所在维度 |
| `tombstone` | `UUID`(nullable) | 我的墓碑实体 |
| `boardCooldown` | `int` | 放置/收回冷却（tick） |
| `winCooldown` | `int` | 胜利后 3 分钟冷却（tick） |
| `lastLineKey` | `String` | 上一条台词（防连续重复） |

- 只在服务端写；`master`/`favorability`/冷却变化时 `sync()`。
- 读：`RoleData.getNullable(JiuhuRoleData.class, player)`。
- **多酒狐**：状态挂在玩家身上，天然支持同一局多个酒狐，互不影响。

---

## 4. 喂食与主仆

### 4.1 喂食判定（服务端 `UseEntityCallback`）

条件全部满足才算一次喂食：

1. 目标（被右键的实体）是**活着的酒狐玩家**，且不是旁观；
2. 喂食者是活着的非旁观玩家，且 **≠ 酒狐自己**；
3. 酒狐当前 `SREPlayerTaskComponent.tasks` 里 `Task.EAT` 或 `Task.DRINK` 的任务**未完成**
   （这是 B2 的硬门槛——没有吃喝任务时右键无效，连交互都不该发生）；
4. 喂食者主手物品是：
   - `stack.has(DataComponents.FOOD)` → 算「吃东西」；
   - `instanceof CocktailItem` / `PotionItem` / `HoneyBottleItem` → 算「喝水」。

命中后：

- **取消默认交互**（返回 `InteractionResult.FAIL`，避免真的把物品用掉/喂掉）；
- 消耗喂食者主手 1 个（`shrink(1)`，创造模式除外）；
- 调 `SREPlayerTaskComponent.KEY.get(酒狐).eatFood()` 或 `.drinkCocktail()`，
  让官方任务循环照常结算（+mood、完成提示、`onFinishQuest`）；
- `data.fedBy.add(喂食者)`；
- `data.favorability + 1`（若 `master` 已存在且喂食者就是主人；否则只是记名，好感保持 0）；
- 播台词（场景 `feed`）+ 语音。

> 参照 `Paths-Role-1.1.0` 的丰饶猪：**酒狐自己不能吃东西、不能喝水**。
> 实现：`UseItemCallback`（服务端）对 `酒狐 + 食物/饮品` 返回 `FAIL`，
> 客户端再加一个 `startUseItem` 的 mixin 抑制动画（照 `ManipulatorUseSuppressMixin`）。

### 4.2 绑定主人（E 面板）

- 按 `E`：拦截原版/源 Mod 的背包界面（类名含 `inventory`/`shop` 时替换），
  打开 `client/JiuhuPanelScreen`（照 `TaiyuanPossessScreen` + `TaiyuanHeadWidget`）。
- 面板内容：底部一排**喂过我的人**的头像框（`fedBy`），空态显示 H3 文案。
- 点头像 → `JiuhuBindC2S(fedTarget)` → 服务端校验：
  - 我是酒狐、`master == null`、目标在 `fedBy` 里、目标活着；
  - 设 `master`，`favorability = max(1, favorability)`；
  - 双方收到物品栏上方提示（`player.displayClientMessage(..., true)`）；
  - 台词（`bind` 场景）+ 语音。
- **换绑**：只有 `master` 死亡或退服才允许；主人健在时再点别人不生效。
- 主人死亡/退服：
  - 若酒狐已死 → 墓碑失效、酒狐保持真死（不可能复活了）；
  - 若酒狐活着 → 清空 `master`（回到 Lv0），可以重新选。
- 一个玩家可以同时是多个酒狐的主人（F1 允许多酒狐）。

### 4.3 喂错东西（好感 −1）

> 原需求 m00470 第 12 条被小鱼澄清（m00919）：不是「主人给任务」，而是**主人喂错了种类**——
> 「酒狐需要的是喝水任务，而主人给了吃的，就会降低」。

- 匹配规则（跟着当前任务类型走）：
  - 酒狐手上的任务里有 `Task.EAT` → 只有**食物**（`stack.has(DataComponents.FOOD)`）算喂对；
  - 有 `Task.DRINK` → 只有**饮品**（`CocktailItem` / `PotionItem` / `HoneyBottleItem`）算喂对；
  - 两个任务都有 → 任一种都算命中（优先结算对应那个任务）。
- 喂错（有 `DRINK` 却给食物，或有 `EAT` 却给饮品）：
  - 物品**照常消耗 1 个**（东西确实递过去了），任务不完成，**不记入 `fedBy`**；
  - 只有**当前主人**喂错才扣好感：`favorability - 1`，**最低 Lv1**（不会把主人掉没）；
  - 非主人喂错、或 Lv0（还没有主人）时喂错 → 没有好感可扣，只算一次失败的投喂；
  - 播坏台词 `ai/death4`「哪有那么好的事嘛。」+ 对应语音。
- 好感只由「主人喂对（+1）/ 主人喂错（−1）」驱动，**不存在额外派任务系统**。

---

## 5. 好感度

| 等级 | 达成条件 | 解锁 |
|---|---|---|
| Lv0 | 被喂过 1 次，未选主人 | — |
| Lv1 | 主人喂第 1 次 | **墓碑**（死亡后留墓碑可复活） |
| Lv2 | 主人喂第 2 次 | — |
| Lv3 | 主人喂第 3 次 | **五子棋**（G 技能） |
| Lv4 | 主人喂第 4 次 | — |
| Lv5 | 主人喂第 5 次 | **蛋糕**（一次性发放到背包） |

- 浮层 HUD：5 格小心形/酒杯图标，Lv0 显示灰色。
- 升级瞬间：台词 + 语音 + 物品栏上方提示。

---

## 6. 死亡与墓碑

### 6.1 §4.4 自检（动手前必须答）

1. 死亡来自 **A 官方判死**（刀/枪/处决 → `GameUtils.killPlayer`），酒狐是玩家，不套用生物死亡。
2. 拦的是**判死后**（善后：生成墓碑 + 切相机 + 清物品），不在 `ALLOW_DAMAGE` 里做任何判定。
3. 状态（`data.tombstone`）在 `killPlayer` **之后**、生成墓碑实体**之前**写，
   避免回调重入时读到旧值。
4. 非致死伤害不触发（只挂 `OnPlayerDeath` / `OnPlayerDeathWithKiller`，不挂 `ALLOW_DAMAGE`）。

### 6.2 死亡流程

```
官方 killPlayer
  → OnPlayerDeath(victim)
    → 若 victim 是酒狐:
        1) 移除该玩家留下的 PlayerBodyEntity（遍历 level，getPlayerUuid()==victim）
        2) 清空 victim 背包 + 金币（D1）
        3) if (master 存在 && favorability >= 1 && !data.isRevived()):
             spawn JiuhuTombstoneEntity 于死亡点，存 masterUUID / 酒狐UUID
             data.tombstone = 实体 UUID
             DeathPenaltyComponent.KEY.get(victim)
                 .setPenaltyWithCameraLimit(-1, tombstone, true)
             → 视角锁定墓碑 + 禁移动 + 禁聊天 + 看不到身份
           else:
             不留墓碑（Lv0 / 无主人 / **已经复活过一次** → 真死，D 规则）
```

- `setPenaltyWithCameraLimit(-1, entity, true)`：`-1` = 永久，`morePenalty=true`；
  由组件自己每 30 tick 续 `MOVE_BANED` + `USED_BANED`（禁移动），
  并让客户端 `OnRenderRoleName.RENDER_ALL` 返回 FALSE（看不到身份）。
- `chatEnabled` 会被同步成 `false` → **墓碑期间不能聊天**（小鱼确认这是设计）。

### 6.3 复活（只认主人右键，**一局一次**）

> 2026-12-10 用户定案：一局里最多被复活一次。第 2 次死亡不再生成墓碑（`JiuhuRoleData#isRevived()`，
> `onFoxDeath` 的 `canTomb` 会判 `!isRevived()`）；换主人不重置；处决/会议的 `forceKill` 同样占这次数。
> 第 2 次死亡会给主人 actionbar 提示 `message.xiaoyu.jiuhu.revive_used`。

- `UseEntityCallback`：目标是我（酒狐）的墓碑实体 + 右键者是墓碑的 `masterUUID`：
  1. 校验主人活着、`san` 够扣（见下）；
  2. 扣主人 SAN：`mood = mood - mood * 8/9`（= 剩 1/9，C 规则；任务/吃喝仍可回涨）；
  3. 清空主人**全部物品**（含钥匙、信件，D2）+ **全部金币**（`setBalance(0)`）；
  4. `GameUtils.revivePlayer(酒狐, 墓碑.x, 墓碑.y, 墓碑.z)`（顺带清 DeathPenalty，相机归位）；
  5. 移除墓碑实体；`data.tombstone = null`；
  6. 台词（`revive`）+ 语音。
- 非主人右键：`FAIL`（不掉血、不消耗）。
- 墓碑不可破坏、不可推动（`Block` 没有，走实体 → 直接 `isInvulnerable` + 不响应活塞/爆炸）。

### 6.4 对局结束

- `AddonRoundCleanup.fullSweep` 里追加：全图移除 `JiuhuTombstoneEntity`、移除棋盘方块、
  清空所有 `JiuhuRoleData`。
- 主人退服检测：玩家登出时若他是某酒狐的主人 → 按 4.2 处理。

---

## 7. 五子棋（B 方案：单方块 + 3×3 渲染）

### 7.1 形态

- **1 个方块** `xiaoyu:jiuhu_gomoku`，`VoxelShape` 撑到 3×3 宽（视觉上是一张 3 格宽的小桌）。
- 方块实体 `JiuhuGomokuBlockEntity`：15×15 棋盘（`byte[225]`，0 空 / 1 黑 / 2 白）、
  当前轮次、酒狐 UUID、主人 UUID、胜负状态。
- 渲染：`client/JiuhuGomokuRenderer`（GeckoLib `GeoBlockRenderer` 或 `BlockEntityRenderer`）
  加载 `gomoku.json` 模型 + 棋子模型。
- 交互：右键棋盘 = 落子（服务端校验轮次与位置），客户端也可直接点格子（发 C2S）。

### 7.2 放置 / 收回（G 技能）

- 棋牌是**技能不是物品**，G 触发：
  - 对着**空地**（目标位置是空气、下方是实心、3×3 footprint 无碰撞）5 格内 → `setBlockState`；
  - 冒险模式也能放（技能直接放方块，不走物品使用）；
  - 已有棋盘时按 G → **同维度不限距离收回**，方块消失、**不掉落**；
- **放置/收回共用 10 秒 CD**（存在 `data.boardCooldown`，服务端拦）。
- 胜利后 3 分钟内不能开新局（`data.winCooldown`）；中途退出不进冷却。

### 7.3 对局

- 酒狐（黑）先手，主人（白）后手；两人都必须活着且在棋盘 5 格内。
- 连五（横/竖/斜，四方向）即胜；棋盘下满平局。
- 赢家：主人赢 → 100 金币 + 好感 +1；酒狐赢 → 变声器（本期只留接口）。
- 结束播 `game_win` / `game_lost` 动画 + 台词。

### 7.4 中断条件（7 条）

1. 主人阵亡；2. 酒狐阵亡；3. 主人离开棋盘 5 格；
4. 酒狐按 G 收回；5. 棋盘被外力破坏（爆炸/活塞等）；
6. 任一方退出服务器；7. 回合结束。中断 = 对局作废，不进 CD。

---

## 8. 蛋糕

- 新物品 `xiaoyu:jiuhu_cake`（`JiuhuCakeItem`，`stacksTo(1)`，食物属性照原版蛋糕；
  **物品模型用原版 `minecraft:cake`**，资源不新增贴图）。
- Lv5 时由技能发放一次（`data.cakeGranted` 防重复）。
- 任何玩家（含杀手）食用 → `RoleUtils.changeRole(eater, JiuhuRoles.JIUHU)`：
  - 原职业直接覆盖（F3）；
  - 新酒狐 `favorability = 0`、`fedBy` 空、`master = null`（**已定**：无主人，要重新被喂食后自己选，
    不吃「给蛋糕的人就是主人」这套）；
  - 原酒狐**不受影响**（F1）。
- 酒狐自己不能吃（技能/物品使用拦截）。

---

## 9. 台词与语音

### 9.1 头顶气泡（G1 定稿：复用 talkbubbles）

- 整合包两个实例都自带 **`talkbubbles-1.0.8.jar`**（客户端 mod，MIT）：它挂在
  `ChatHud.addMessage` 上，从**每条聊天消息的文字**里解析出一个玩家名 → 查 UUID →
  把这句话画到那个玩家头顶。所以**不需要我们自建气泡渲染器**。
- 做法：服务端判定场景后，广播一条系统聊天消息 `Component.literal(玩家名 + " " + 台词)`：
  - 名字必须是该玩家**真实的 MC 名**（不能用「酒狐」这个职业名，否则客户端解析不到 UUID）；
  - 名字放在**最前面**（talkbubbles 取第一个能解析成人名的词）；
  - 用**空格**分隔，不要用冒号/尖括号——它会把名字从文字里 `replaceFirst` 掉，
    剩下的才是气泡内容（`名字 被干掉了——` → 气泡显示「被干掉了——」）；
  - 文字里不要出现其他玩家名（会抢走气泡归属）。
- 效果：聊天栏出现这一行（全场可见）+ 该玩家头顶气泡。talkbubbles 默认
  `chatRange=30`（格，气泡只在观看者 30 格内显示）、`chatTime=200` tick（10 秒）、
  `maxChatWidth=180` px、白底 70% 不透明、不显示自己的气泡——都是客户端配置，
  服主/玩家可自行调大 `chatRange`。
- 「前缀」= 聊天栏里「谁说的」那部分（`<名字>`），**不需要**：气泡浮在头上，天然知道是谁。
- 私密提示（「XX 成为了你的主人」）仍用 `displayClientMessage(..., true)`（物品栏上方），不进聊天栏。

### 9.2 台词表（27 条，已转写并复核）

| 场景 | 语音文件 | 中文台词 |
|---|---|---|
| 开局登场 | `environment/night1` | 哦呀斯密～主人。 |
| 被投喂 | `mode/feed10` | 我也想吃好吃的东西！ |
| 被投喂 | `mode/feed11` | 能吃的话什么都行！ |
| 被投喂 | `mode/feed1` | 不摄入卡路里可活不下去哦！ |
| 缔结契约 | `ai/tamed5` | 什、什么啊这是。甜甜的、软软的，简直像天界的美食。你、你莫非是天使大人！ |
| 缔结契约 | `ai/tamed10` | 你就是神吗！ |
| 缔结契约 | `ai/tamed2` | 这是、蛋糕！ |
| 索要食物 | `mode/idle62` | 饿……饿死啦…… |
| 索要食物 | `mode/idle66` | 那个——肚子饿了—— |
| 索要食物 | `mode/idle68` | 啊——这是肚子饿扁了呀。就这么放着不管的话，可能会饿死哦。 |
| 索要食物 | `mode/idle77` | 不干了啦！说好能吃到好多好吃的才跟来的——肚子好饿——！ |
| 好感 +1 | `mode/idle15` | 会给我好吃的东西的主人，最喜欢了！ |
| 好感 +1 | `mode/idle23` | 主人，最——喜欢你了！ |
| 好感 −1 | `ai/death4` | 哪有那么好的事嘛。 |
| 满级 Lv5 | `mode/idle19` | 最喜欢你了主人，喜欢到想把你吃掉的程度。 |
| 下棋开始 | `mode/idle29` | 今天也一起加油吧！呐！ |
| 棋局胜利 | `ai/find_target8` | 不会让你逃掉的！ |
| 棋局失败 | `mode/idle17` | 向伟大的主人敬礼！ |
| 阵亡 | `ai/death12` | 被干掉了—— |
| 阵亡 | `ai/death13` | 就没有救了吗——！ |
| 墓碑等待 | `ai/death21` | 主人，你在哪里？ |
| 墓碑等待 | `ai/death7` | 只要你平安无事，我就…… |
| 被复活 | `environment/morning7` | 太好了。不是梦。 |
| 蛋糕变身 | `ai/tamed1` | 蛋糕、是蛋糕！ |
| 回合结束 | `environment/night10` | 今天也是美味的一天，哦呀斯密—— |
| 受击 | `ai/hurt*` | （从 `ai/hurt` 组里挑 2 条） |
| 变声器 | — | 留空接口 |

- 同一场景多条 → 随机 + 不连续重复（`data.lastLineKey`）。
- 台词文本走 lang 键 `chat.xiaoyu.jiuhu.*`，中英双份。
- 语音：逐人发 `ClientboundSoundPacket`（16 格内，volume 1.0 的半径就是 16 格，
  不需要绕过；若要做全图再改逐个发包的写法）。

### 9.3 授权

- 语音：LittleMaid_PEKO（CV 秋野かえで / tamemaru，
  <https://booth.pm/ja/items/1903163>）——允许嵌入自制 MC mod 发布、允许改変，
  禁止整包转载与自称原创。署名：
  `Voice: 秋野かえで (LittleMaid_PEKO) / tamemaru`。
- 模型/贴图：车万女仆自定义包，CC BY-NC-SA 4.0（署名 + 非商业 + 相同方式共享）。

---

## 10. 外观：玩家渲染成 winefox

- 模型 `geckolib:winefox`（`winefox.json` 82,655 B，1.12.0，181 bones），
  贴图 256×256（10,466 B），动画 `winefox.animation.json`（179,287 B，27 个动画）。
- **只带基础款**（19 个换装变体不做）。
- 做法（照本工程 `AnimalDisguiseRenderer` + 丰饶猪 `PigPlayerRendererMixin`）：
  1. 注册只用于渲染的实体 `xiaoyu:jiuhu_fox`（`GeoEntityRenderer`，**永不 spawn 到服务端世界**）；
  2. 客户端为每个酒狐建一只假实体，每帧同步 pos / `yBodyRot` / `yHeadRot` /
     `walkAnimation` / `hurtTime` / 蹲下 / 使用物品；
  3. `mixin/client/JiuhuRenderMixin` 在 `PlayerRenderer.render` HEAD 拦截 → 渲染狐狸 → `ci.cancel()`；
  4. 第一人称不画自己（原版本来就不画相机实体）。
- 动画映射：走/跑 → `walk`/`run`；待机 → `idle`；下棋 → `gomoku`；
  胜负 → `game_win`/`game_lost`；死亡 → `death`；受击 → `attacked`；
  吃喝 → `use_mainhand`；坐下 → `sit`。
- 限制（已知）：狐爪不显示手持物、不显示玩家皮肤/披风、第一人称看不到自己。
- 不改碰撞箱、不改眼高（模型是人形比例）。

### 资源路径

```
assets/xiaoyu/geo/entity/jiuhu_fox.geo.json
assets/xiaoyu/animations/entity/jiuhu_fox.animation.json
assets/xiaoyu/textures/entity/jiuhu_fox.png
assets/xiaoyu/geo/block/jiuhu_gomoku.geo.json
assets/xiaoyu/textures/block/jiuhu_gomoku.png
assets/xiaoyu/geo/entity/jiuhu_tombstone.geo.json
assets/xiaoyu/textures/entity/jiuhu_tombstone.png
assets/xiaoyu/sounds/jiuhu/*.ogg        （27 条）
assets/xiaoyu/sounds.json
```

---

## 11. 模块拆分

| 文件 | 职责 |
|---|---|
| `role/JiuhuRoles.java` | 角色声明、技能定义、工厂、注册 |
| `role/JiuhuRoleData.java` | 每玩家状态（主人/好感/fedBy/棋盘/墓碑/冷却） |
| `role/JiuhuMechanics.java` | 喂食、绑定、好感、死亡→墓碑、复活、蛋糕、发放 |
| `role/JiuhuGomoku.java` | 棋盘规则（15×15、轮次、连五、平局） |
| `role/JiuhuLines.java` | 台词表 + 场景触发 + 语音播放 |
| `event/JiuhuEvents.java` | UseEntity / UseItem / 死亡 / 登出 / tick / 清扫 |
| `block/JiuhuGomokuBlock.java` | 棋盘方块（形状 3×3、右键落子、破坏回调） |
| `block/entity/JiuhuGomokuBlockEntity.java` | 棋盘数据 + 同步 |
| `entity/JiuhuTombstoneEntity.java` | 墓碑实体（无碰撞、无重力、持久化、右键只认主人） |
| `item/JiuhuCakeItem.java` | 蛋糕（食用 → 转职业） |
| `network/JiuhuBindC2S.java` | 选主人 |
| `network/JiuhuMoveC2S.java` | 落子 |
| `network/JiuhuLineS2C.java` | 气泡台词广播 |
| `client/JiuhuPanelScreen.java` | E 面板（喂食者头像框） |
| `client/JiuhuHud.java` | 好感度 5 格 |
| `client/JiuhuBubbleRenderer.java` | 头顶气泡 |
| `client/JiuhuFoxRenderer.java` | 假实体渲染 + 动画状态 |
| `client/JiuhuTombstoneRenderer.java` | 墓碑 GeckoLib 渲染 |
| `client/JiuhuGomokuRenderer.java` | 棋盘 + 棋子渲染 |
| `client/JiuhuClientEvents.java` | 客户端注册（渲染器/按键/接收器） |
| `mixin/client/JiuhuRenderMixin.java` | `PlayerRenderer.render` HEAD 换模型 |
| `mixin/client/JiuhuEatSuppressMixin.java` | 酒狐自己吃喝的动画抑制 |
| `XiaoyuAddon.java` / `XiaoyuAddonClient.java` | 各加一行注册 |

新增实体 1、方块 1、方块实体 1、物品 1、网络包 3、Mixin 2（都是"没有公开 API"的理由）。

---

## 12. 文案键（中英双份）

```
announcement.star.role.jiuhu
announcement.star.goals.jiuhu
info.screen.roleid.jiuhu
info.screen.roleid.jiuhu.simple
star.settings.role.jiuhu
star.story.role.jiuhu
skill.xiaoyu.jiuhu.gomoku
skill.xiaoyu.jiuhu.voice
key.xiaoyu.jiuhu.panel
chat.xiaoyu.jiuhu.*（27 条台词 + 提示）
message.xiaoyu.jiuhu.*（绑定/复活/失败提示）
```

---

## 13. 风险与未实机验证点

| 风险 | 说明 |
|---|---|
| 尸体 | 官方 `killPlayer` 可能已生成 `PlayerBodyEntity`，需在死亡回调里按 `getPlayerUuid()` 找到并移除；**未实机验证** |
| 相机锁定 | `DeathPenaltyComponent.check()` 里有「没有活着的阴谋家就解除」的逻辑，墓碑场景靠 `limitCameraUUID` 有效来保持；需实测 |
| 3×3 方块形状 | 单方块 + 超大 `VoxelShape` 可能与碰撞/放置判定冲突；不行就退化成 3×3 多方块（用户已同意 fallback A） |
| 假实体渲染 | 与皮革噶得/丰饶猪抢同一注入点，本工程已有 `priority=1500` 先例 |
| 喂错判定 | 任务类型（EAT/DRINK）与物品类型（食物/饮品）的匹配口径必须和 SRE 的 `PlayerEntityMixin#tmm$eat` 一致，否则「喂对却不加好感」 |
| 语音 | 27 条 ogg 需转码/降采样检查（当前 950 KB） |
| 多酒狐 | 同局多个酒狐同时下棋/墓碑的并发，需要实测 |

---

## 14. 待确认 / 待补素材

1. **喂错的细节**（我按建议定的，有异议就说）：只扣**主人**的好感；非主人喂错不扣；
   Lv0（还没主人）时喂错没有好感可扣，只算失败；喂错的物品照常消耗、不记 `fedBy`。
2. **狐耳狐尾模型**：小鱼说后续发，本期不做（E1 已改成主人赢 = 100 金币 + 好感 +1）。
3. **变声器**：本期只留接口（`data.voiceId`），参考官方变声怪杰/排队狂。

---

## 15. 后续节奏

1. 本文过目 → 无异议就按 §15.2 开始编码（§14 只剩细节确认与后续素材）；
2. 先做「角色注册 + 状态 + 喂食 + 好感 + 墓碑」最小闭环；
3. 再做五子棋；
4. 最后蛋糕 + 气泡 + 语音；
5. 每步 `build --no-daemon`，最后实机。

---

## 16. 实现进度（2026-11-29）

| 阶段 | 状态 | 校验 |
|---|---|---|
| 1 注册 / 状态 / 喂食 / 认主 / 好感 / 墓碑 / 复活 | 代码完成 | build 965/965 |
| 2 五子棋（单方块 + BER + G 放置/收回） | 代码完成 | 同上 |
| 3 蛋糕（Lv5 发放、任何人吃下变新酒狐） | 代码完成 | 同上 |
| 4 winefox 模型渲染 | **未开始**：需要 GeckoLib 编译依赖（`libs\` 里没有，整合包里有 4.9.2），得先经小鱼同意 | — |
| 4 语音（27 条） | **未开始**：`E:\yuanma\jiuhu-model\sounds\` 已备好，待接 `playVoice` | — |

**与 §6.2 的差异（用户 2026-11-29 定稿）**：阵亡**不清背包、不清金币**，§6.2 第 2 步作废。

### 2026-11-30 追加：认主入口改成「背包内点头像」

用户 m02155 指出「正常按 E 应该打开背包」，太渊也是把选人画在背包界面里的。
所以删掉独立面板（JiuhuControlKeys / JiuhuPanelScreen 已删除），改为在
InventoryPlayerGridMixin 里注入 JiuhuHeadWidget：E 打开源 Mod 背包，
商店下方显示「喂过自己的玩家」头像（已认主则只显示主人），点击发 JiuhuBindC2S。

## 2026-11-30 追加：变声器 = 第二技能（Y 切换）
- 设计 §7.3 里「酒狐赢 → 变声器」这个奖励暂按「开局即可用」放行（小鱼要先听感）；等音色定稿后再决定要不要加「赢棋才解锁」的门。
- 技能 id `xiaoyu:jiuhu_voice`，与 `xiaoyu:jiuhu_gomoku` 同属酒狐技能列表，顺序 = [五子棋, 变声器] → 官方 Y 轮换、G 释放。
- G 循环 1 → 2 → 3 → 关；档位在 `JiuhuRoleData.voiceLevel`，每 5 秒由 `JiuhuVoice.tick` 补一次效果（6.5 秒时长，死亡/退服自然过期）。
- 变声只作用于真人语音（SVC），不影响 25 条预录台词；要加共振峰层再单开一档，先不做。
## 17. 2026-11-30 追加：小鱼拍板的六条

- 吃蛋糕变酒狐：清空原职业物品，只留房间钥匙与信（金币不动）。
- 狐耳狐尾：放弃不做；主人赢棋仍为 100 金币 + 好感 +1。
- 好感度 HUD：粉色爱心 + 「好感度 x/5」，字也是粉色，底部居中，只画给自己。
- 墓碑碰撞箱不调（0.8×1.2）；19 套换装不做（只带基础款 winefox）。
- 旧职业 RoleData 残留不处理；处决/会议的 forceKill 确认也会留墓碑（预期行为）。
