# 优化方案（2026-12-03）——对照 habitrain_core 上游结构

> 依据：`https://github.com/Mike5321-working/StarRail-Express-Further-modifications`（哈比列车核心，默认分支 `master`）的 `AGENTS.md` 与 `src/main/java/com/habitrain/core/` 目录结构；本工程实测数据（153 个 Java 文件 / 23,707 行 / 27 个 Mixin / 41 处 `EVENT.register` / 53 个静态可变字段 / 14 个网络 payload）。
> **本文件只是方案，未改任何代码。**

---

## 一、上游结构给了我们什么信号

core 的 `role/` 包不是一个平铺文件夹，而是 15 个子包，按职责切：

```
role/  action  behavior  book  capability  catalog  change  client
       config  diag  extension  force  legacy  snapshot  state
```

对照我们的 `net.xiaoyu.addon.role/`：**30 个文件全部平铺**，11,249 行占全工程 47%，最大单文件 `TaiyuanMechanics.java` 1,580 行。这是最大的结构性问题——不是代码写得脏，而是**没有分层的物理边界**，任何人改一个角色都要在同一层里翻 30 个文件。

core 还有两点值得抄：

1. `src/test/java` 有 JUnit 5 测试（API 值对象 + 角色扩展 API v2），我们**单测为 0**；
2. 文档入口明确（`README.md` / `docs/API参考手册.md` / `docs/使用教程.md`），我们的 `README.md` 已经 295 KB、单文件当百科用。

---

## 二、代码优化方案（P0 → P2）

### P0-1 包结构按「职责」拆，不按「角色」拆（收益最高，风险最低）

```
role/
  catalog/     角色定义 + 注册入口（XxxRoles、AddonRoles、HabitrainRoleProvider）
  state/       所有 RoleData（XxxRoleData）
  behavior/    被动机制（XxxMechanics、WanyeBloodMechanic、Traitors、FalseRealmManager…）
  action/      技能（XxxSkills、JiuhuGomoku、JiuhuVoice…）
  client/      渲染/HUD/按键/界面
  config/      AddonSpawnInfoConfig 及 spawn 相关
  diag/        调试与自检（/xiaoyu … 命令、启动日志）
```

- 只做**移动 + package 声明 + import 修正**，不改逻辑；一次一个角色地搬，每搬完跑一次 `build --no-daemon`。
- 预估 2~3 小时，触点约 90 个文件，但全是机械改动；建议排在所有功能改动之前做，后面拆大文件才不打架。

### P0-2 静态可变状态收敛成「回合容器」

现在有 **53 个静态可变字段**，其中 **18 个是 `static Map<UUID, …>`**（`AnimalDisguiseRenderer.ANIMALS/FORMS`、`JiuhuFoxRenderSupport.FOXES/BOARD_PLACED`、`AddonRoles.AURA_LIT/CAST_AT`、`FalseRealmManager.ACTIVE`、`TaiyuanMechanics.POSSESSED_BY/SCALE_BACKUP` …）。

风险不是性能，是**漏清理**：`AddonRoundCleanup.fullSweep` 现在是手工一项项调，新加一个 Map 忘了加一行，就会跨局残留（客户端那侧尤其隐蔽，因为玩家不重连就不清）。

方案：新增 `role/state/RoundStateRegistry`，所有回合级 Map 注册进去：

```java
RoundStateRegistry.register("jiuhu.foxes", () -> JiuhuFoxRenderSupport.clearAll());
RoundStateRegistry.clearAll();   // fullSweep / DISCONNECT / 换地图 三处统一调
```

再配一条校验器断言：`role/` 下出现新的 `static final Map<UUID` 必须同时出现 `RoundStateRegistry.register`。

### P1-1 拆 `TaiyuanMechanics`（1,580 行）

按现有注释里的分段拆成 4 个：`TaiyuanMark`（标记/射线）、`TaiyuanPossess`（附身/相机/属性）、`TaiyuanRealm`（里世界/游魂）、`TaiyuanUsurp`（夺舍/换肤/清扫）。`TaiyuanMechanics` 保留成门面（静态方法转发），调用方零改动。

### P1-2 事件注册收敛

41 处 `EVENT.register` 散在各文件的 `register()` 里，排查「谁监听了 X 事件」要全局搜。改为每个角色一个 `XxxEvents#register(MinecraftServer)`（现在部分已经是了），并在 `AddonEvents` 里维护一张**显式清单**，启动时打印注册条数（对上 41 这个数）。

### P1-3 配置层与上游对齐

`AddonSpawnInfoConfig.java` 776 行、四份 JSON（旁路/整表/预启动/官方盘），逻辑正确但**只服务于 7 个角色**，体量与职责不匹配。拆成：

- `config/SpawnInfoStore`（读写 + 三份文件的合并规则）；
- `config/SpawnInfoRepair`（补条目 / 从盘回填 / 升级自动写入值）；
- 新增 `/xiaoyu spawn <role>` 诊断命令：打印内存值、盘上值、旁路值、最终生效值，以及「这一局摇到了没有」。

另外概率语义要写进注释：`enableChance` 是**万分比单次摇号**，不是百分比；`:1363` 的 `getRoundMaxCount` 只在 `autoRoleMaxCount` 里摇一次。

### P2 测试与验证

- 给 7 个 `XxxRoleData` 补 NBT 往返单测（`writeToSyncNbt` → `readFromSyncNbt` 字段一致），core 那边也是这么做的；成本低、能挡住「加字段忘了写 NBT」。
- `tools/verify_xiaoyu_jar.ps1` 2,200 行单文件，按「源码层 / 字节码层 / 资源层」拆三个脚本，主脚本只做编排。

### 不建议做的

- 不要为了「对齐 core」去改 `RoleDefinition` 用法——我们是 DLC，`habitrain:role_extensions` 那条链是对的。
- 不要把 27 个 Mixin 合并/重写，`@Overwrite 0`、`require` 全默认，现状是健康的；只建议加一个启动自检（打印每个 mixin 的 `require` 计数）。

---

## 三、角色概率修改

### 3.1 代码事实（SRE 4.3.0，已逐行核对）

- `SRERole#getRoundMaxCount`（`SRERole.java:1363-1395`）：`maxSpawn == -1` 直接返回 -1；`minEnabledPlayer/maxEnabledPlayer` 过滤；`enableChance >= 0` 时 `random.nextInt(0, 10000) > chance → 0`，即**单次摇号，过门概率 ≈ (chance+1)/10000**；`enableChance = -1` 表示**不设概率门**。
- 非彩蛋角色：`InitModRolesMax#autoRoleMaxCount`（`:569-585`）每局调**一次** `getRoundMaxCount`，结果写进 `Harpymodloader.setRoleMaximum`。
  > 注：仓库 `AGENTS.md` §6.4 写的「普通角色要摇两次、200 ⇒ 0.04%」与当前源码不符，**以本节为准**，那条待复核。
- 彩蛋角色：先过局门 `players >= minPlayerForEggRoles(12) && random.nextInt(0,100) <= chanceOfEggRoles(15)` → **16%**（0..15 共 16 个数），再过自己的 `enableChance`。当前配置：`chanceOfEggRoles = 15`、`minPlayerForEggRoles = 12`。
- 过门只代表**进入候选池**；同阵营还有别的候选角色（杀手位/平民位按人数抽），所以真实出率 ≤ 过门率。

### 3.2 我们 7 个角色的现状（`config/starrailexpress-spawninfo.json` 实测值）

| 角色 | 类型 | maxSpawn | enableChance | 人数门 | 过门率（每局） |
|---|---|---|---|---|---|
| `xiaoyu:jiuhu` 酒狐 | 普通·平民 | 1 | 5000 | ≥8 | **50.0%** |
| `xiaoyu:huang` 荒 | 彩蛋·杀手 | 1 | 2500 | ≥10 | 16% × 25% = **4.0%** |
| `xiaoyu:changhong_xian` 长虹仙 | 彩蛋·警长 | 1 | 3000 | ≥8 | 16% × 30% = **4.8%** |
| `xiaoyu:gao_xiaodi` 高小弟 | 彩蛋·警长 | 1 | 0 | ≥10 | 0（只由荒绑定产出） |
| `xiaoyu:taiyuan_shangqing` 太渊 | 普通·杀手 | 1 | -1 | — | 必进杀手池 |
| `xiaoyu:yaoji` 妖姬 | 普通·杀手 | 1 | -1 | — | 必进杀手池 |
| `xiaoyu:youhun` 游魂 | 普通·杀手 | 0 | 100 | — | 0（不随机） |

**问题**：酒狐 50% 明显过高（一局一个、且是不可替代的角色），荒/长虹仙 4% 左右偏低（彩蛋里最容易见到长虹仙，荒要靠一把好刀才玩得到）。

### 3.3 建议值（三档，选一档我直接填）

| 角色 | 低 | 中 | 高 | 换算公式 |
|---|---|---|---|---|
| 酒狐 | 1200（12%） | 1800（18%） | 2500（25%） | `chance = 目标 × 10000 − 1` |
| 荒（彩蛋） | 2500（4%） | 3750（6%） | 5000（8%） | `chance = 目标 ÷ 0.16 × 10000` |
| 长虹仙（彩蛋） | 3000（4.8%） | 3750（6%） | 5000（8%） | 同上 |
| 太渊 / 妖姬 | -1 | -1 | -1 | 保持，靠杀手池竞争 |
| 高小弟 / 游魂 | 0 | 0 | 0 | 保持不变 |

落地方式：改各 `XxxRoles.java` 的 `SPAWN_CHANCE_PER_TEN_THOUSAND` 常量 + `AddonSpawnInfoConfig.ensureEntry` 的默认值；**不要直接改盘上的 JSON**，因为旁路存档（`xiaoyu-spawn-values.json`）才是权威，改代码后由 `ensureEntry` 幂等升级。

---

## 四、荒（及同族角色）的优化

### 4.1 删掉 `HuangRoles` 工厂里那两行过时写法

`HuangRoles.java:228-229` 的 `.setNeutrals(false).setNeutralForKiller(false)`——`setNeutralForKiller` 会把 `isNeutrals` 无条件置 true，再由 core 的 `applyCommonProfiles` 用 `.notNeutral()` 覆盖回 false。**当前结果是对的，但依赖的是 core 的覆盖顺序**（2.0.39 刚把这个顺序调换过一次）。删掉这两行，只保留声明里的 `.notNeutral()`，语义单一。

同时在 `HuangRoles.register()` 加一行启动日志：打印 `isInnocent / canUseKiller / isNeutrals / isNeutralForKiller / isKiller`，以后一眼就能看出阵营有没有被谁改过。

### 4.2 倒戈者的「判定」与「画面」必须统一（A/B 需你拍板）

- 判定：`TraitorFactionMixin` 让倒戈者算杀手存活（`canIncreaseSurvivingKillers → true`），杀手死光局还继续。
- 画面：`TraitorDisplayRole` 用 `setNeutralForKiller(true)` 造副本 → `isNeutrals = true` → 结算栏进**中立栏**。
- 皇冠：`TraitorWinCrownMixin` 只在杀手赢时给。

三种口径不一致。两个方案：

- **A（推荐）**：判定不变，画面也进杀手栏。做法是不用 `setNeutralForKiller`，改为副本显式 `setInnocent(false).setNeutrals(false).setCanUseKiller(true)`，再在客户端 HUD/商店处对倒戈者单独处理（商店货架本来就有 `TraitorShop` 之类的地方可以拦）。
- **B**：画面保持中立栏，删掉 `canIncreaseSurvivingKillers` 的注入。后果是「真杀手全灭 → 倒戈者立刻跟平民局判输」，玩法上等于倒戈者不顶杀手位。

### 4.3 万业真血：同一个人被拉两次

日志实测 `19:19:44` 与 `19:19:53` 对 `TheAnYanY` 完整走了两遍（第二次仍打印「名单 1 人」）。`HuangRoleData.addBloodTarget` 是 `Set`，所以 `bloodUsed` 不会虚增，但**刀、收纳袋、商店赠品、100 金币会发两遍**（第二次照扣钱）。

修法：`WanyeBloodMechanic.tryBlood` 在复活前加一句 `if (data.hasBloodTarget(dead.getUUID())) { 提示已拉过; return true; }`。3 行。

### 4.4 `xiaoyu:huang_thrall` 只剩「回放标签」

它已不在任何 `changeRole` 路径上，唯一用途是 `WanyeBloodMechanic.java:343` 把回放里的职业 id 换成它，让记录显示「倒戈者 / 中立栏」。对应地 `HuangThrallSkills`（继承之力）与 `HuangThrallRoleData` 是死代码，`enableChance = 0` 也永远刷不出来。

两个选择：
- 留着（现状）；把 `HuangThrallSkills`/`HuangThrallRoleData` 删掉，只保留 `thrallDefinition` 作为回放标签，注释写清「仅回放用，不可获得」；
- 或者干脆不用这个角色，回放直接写一个 `xiaoyu:traitor` 的虚拟 id——但回放端要能解析，改动面大，不建议。

### 4.5 其它角色的顺手项

- 长虹仙 / 妖姬 / 太渊：补 NBT 往返单测；太渊 `TaiyuanMechanics` 拆分见 P1-1。
- 酒狐：`JiuhuMechanics` 583 行、`JiuhuGomoku`/`JiuhuVoice`/`JiuhuHud`/渲染四条线，按 P0-1 归到 `action/` 与 `client/` 后基本就够用，不需要再拆。

---

## 五、建议执行顺序

1. **P0-1 包结构搬迁**（纯机械，先做，后面全都受益）
2. **4.1 + 4.3 两个小修**（各几行，风险最低）
3. **P0-2 回合状态容器**（挡住最隐蔽的跨局残留）
4. **3.3 概率填数**（等你选档）
5. **4.2 倒戈者口径**（等你选 A/B）
6. **P1-1 / P1-2 / P1-3**（拆分与收敛，可分批）
7. **P2 测试与脚本拆分**

每一步完都跑 `build --no-daemon`，绿了再 commit（一次提交一件事，`refactor(role): …` / `fix(huang): …`）。
