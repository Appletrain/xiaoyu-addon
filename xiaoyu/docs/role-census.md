# 平民阵营（好人）角色全量普查 + 技能外部可调用性（A/B/C）报告

- 生成日期：2026-11-01
- 分析方式：**纯只读静态分析**（未修改任何 `.java`，未运行 gradle，未联网）
- 官方源码根：`E:\yuanma\StarRailExpress-master\src\main\java\`
- 本工程（addon）：`E:\yuanma\xiaoyu\src\main\java\net\xiaoyu\addon\role\`

---

## 1. 结论摘要

| 指标 | 数量 |
|---|---|
| **平民阵营角色总数** | **81** |
| 其中官方（StarRailExpress 4.3.0） | 79 |
| 其中本工程 addon（xiaoyu） | 2 |
| **带技能（找到主动技能入口）** | **40**（另有 2 个无法判定，见 §7） |
| **A 类（可机械调用）** | **15** |
| **B 类（需要改造）** | **25** |
| **C 类（无技能/未发现主动技能入口）** | **39** |
| 待定（不确定） | 2 |
| 模仿者白名单 `ALLOWED_ROLES` | 18（全部是平民阵营） |

校验：15 + 25 + 39 + 2 = **81** ✓

---

## 2. 判定口径（先看这一节，否则数字对不上）

### 2.1 阵营怎么判

一律看**角色构造器的布尔参数**，不看注释、不看文件名、不看包名：

- `new NormalRole(id, color, isInnocent, canUseKiller, ...)`
- `new EggRole(id, color, isInnocent, canUseKiller, ...)`
- `new TouhouRole(id, color, isInnocent, canUseKiller, moodType, maxSprintTime, canSeeTime)`
- `new ExtraEffectRole(id, color, isInnocent, canUseKiller, ...)`
- 自定义子类（`MeatballRole` / `ChefRole` / `FoolRole` / `MonokumaRole` …）——参数位置一致，但**必须打开文件看**，光 grep `new NormalRole` 会漏。
- 警长阵营额外看 `.setVigilanteTeam(true)`（它**不改变** innocent 布尔，只是追加阵营标签）。

### 2.2 「技能」有 **两套通道**（这是本报告最关键的发现）

| 通道 | 注册位置 | 覆盖角色 |
|---|---|---|
| **① 统一技能 API（新）** | `RoleSkill.register(...)` / `RoleSkill.skill(...)`，全仓库只出现在 6 个文件 | 58 处 register / 76 处 skill |
| **② 旧式主动技（G 键 if 链）** | `org\agmas\noellesroles\AbilityHandler.java`（499 行，`handler(ServerPlayer)` 是一条 `isRole(...)` if 链） | 17 处 `isRole` 分支 |
| ③ 专用网络包 / 物品驱动 | `org\agmas\noellesroles\init\ModPacketsReciever.java`（21 处 `isRole`）等 | 零散 |

`RoleSkill.*` 只出现在这 6 个文件里（计数含 1 处方法声明）：

| 文件（完整路径） | `register(` | `skill(` |
|---|---|---|
| `E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\init\ModRolesInitialEventRegister.java` | 45 | 63 |
| `E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\handler\TouhouHandlers.java` | 9 | 11 |
| `E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\role\ModRoles.java` | 1 | 0 |
| `E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\game\roles\vigilante\guard\GuardPlayerHandler.java` | 1 | 0 |
| `E:\yuanma\StarRailExpress-master\src\main\java\io\wifi\starrailexpress\customrole\CustomRoleLoader.java` | 1 | 1 |
| `E:\yuanma\StarRailExpress-master\src\main\java\net\exmo\sre\gooseduck\GooseDuckSabotage.java` | 1 | 1 |

> ⚠️ **如果只按「RoleSkill 有没有绑定」统计，模仿者白名单 18 个里有 12 个会被错判成「无技能」**——它们的主动技在 `AbilityHandler` / 专用包里。本报告已把这条通道算进来。

### 2.3 A/B/C 怎么判

看**技能 handler 的开头几行**有没有「要求施放者本人就是那个角色」的检查：

- **A 类（通用，可机械调用）**：handler 只依赖「施放者这个玩家本身」。典型是 `TimeStopEffect.tryTriggerStart(player, ticks, title)` 这种独立静态入口，或者组件方法内部**完全不校验角色**（可以内联重写）。
- **B 类（认角色，外部调用必然静默失败）**：handler 内部有 `SREGameWorldComponent...isRole(player, X)`、`RoleData.getNullable(XRoleData.class, player)`、或走 `AbilityHandler` 那种「先 `isRole` 再分派」的入口。
  - 注意：**入口在 `AbilityHandler` 里就天然是 B**，因为那个 if 链第一件事就是 `isRole(player, X)`。
- **C 类（无技能）**：在上述通道里都没有找到主动技能入口。
  - ⚠️ **不确定声明**：C 类只代表「我没找到主动技能入口」。官方有些角色靠**物品驱动 / 纯被动**（例如工程师撬棍、调酒师的药剂）存在能力，但我没有逐一把 39 个 C 类角色的物品与被动都验证一遍。标 C 的语义是「无统一技能（RoleSkill）绑定、且未发现主动技能入口」。

---

## 3. 逐文件角色条数（计数来源）

| 文件（完整路径） | 角色条数 | 其中平民 | 备注 |
|---|---|---|---|
| `E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\role\ModRoles.java` | **132** | **63** | 63 好 / 37 杀手 / 31 中立 / 1 未解析（`MONOKUMA` 无参构造，实为中立） |
| `E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\role\touhou\RedHouseRoles.java` | 8 | 5 | daiyousei / maid_sakuya / baka / hoan_meirin / pachuri |
| `E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\role\touhou\THMiscRoles.java` | 7 | 2 | shikieiki / hinanawi_tenshi |
| `E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\role\touhou\MountainRoles.java` | 3 | 1 | hatate |
| `E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\role\touhou\THLostForestRoles.java` | 2 | 1 | huziwara_no_mokou |
| `E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\role\touhou\THMagicForestRoles.java` | 1 | 1 | kirisame_marisa |
| `E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\role\BounsRoles.java` | 8 | 4 | 彩蛋角色文件；4 个平民全是 `EggRole` |
| `E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\role\ModMeetingRoles.java` | 4 | 2 | canada_goose / politician |
| `E:\yuanma\StarRailExpress-master\src\main\java\pro\fazeclan\river\stupid_express\constants\SERoles.java` | 5 | **0** | AMNESIAC/ARSONIST/AVARICIOUS/NECROMANCER/INITIATE 全非平民 |
| `E:\yuanma\StarRailExpress-master\src\main\java\io\wifi\starrailexpress\game\roles\SpecialGameModeRoles.java` | 4 | **0** | SEEKER/CUSTOM_PENDING/SUPER_LOOSE_END/DIRT 全非平民 |
| **官方小计** | **174** | **79** | |
| `E:\yuanma\xiaoyu\src\main\java\net\xiaoyu\addon\role\AddonRoles.java` | 1（changhong_xian） | 1 | 同时是总入口，调用下面各文件 |
| `…\xiaoyu\src\main\java\net\xiaoyu\addon\role\YaqiRoles.java` | 1（yaoji） | 0 | 杀手 |
| `…\xiaoyu\src\main\java\net\xiaoyu\addon\role\TaiyuanRoles.java` | 1（taiyuan_shangqing） | 0 | 杀手 |
| `…\xiaoyu\src\main\java\net\xiaoyu\addon\role\YouhunRoles.java` | 1（youhun） | 0 | 杀手 |
| `…\xiaoyu\src\main\java\net\xiaoyu\addon\role\HuangRoles.java` | 2（huang / huang_thrall） | 0 | 杀手+中立 |
| `…\xiaoyu\src\main\java\net\xiaoyu\addon\role\GaoxiaodiRoles.java` | 1（gao_xiaodi） | 1 | 警长阵营彩蛋 |
| **addon 小计** | **7** | **2** | |
| **总计** | **181** | **81** | |

> 不在任务清单内、但存在角色构造的其它官方文件（只做备注，未计入）：`E:\yuanma\StarRailExpress-master\src\main\java\net\exmo\sre\repair\role\RepairRoles.java` 12 个（其中 `REPAIR_SURVIVOR` / `REPAIR_MECHANIC` / `REPAIR_MEDIC` / `REPAIR_RUNNER` 是 `true,false` 平民）、`E:\yuanma\StarRailExpress-master\src\main\java\net\exmo\sre\gooseduck\role\GooseDuckRoles.java` 2 个（`GOOSE` 是平民）。若把它们算进来，平民总数会是 79 + 5 = 84。

---

## 4. 主表（仅平民阵营，81 行）

列说明：
- **阵营**：`好人` = 乘客阵营；`好人/警长` = 另外 `.setVigilanteTeam(true)`；`彩蛋` = `EggRole`。
- **技能 id**：`starrailexpress:*` / `noellesroles:*` / `xiaoyu:*` 等为真实 `ResourceLocation`；`（无 id）` 表示用 `RoleSkill.register(role, handler)` 直接绑 handler 的旧形态；`（旧式）` 表示走 `AbilityHandler` if 链、没有技能 id。

| 角色常量 | id | 阵营 | 技能数 | 技能 id | A/B/C | 在白名单 |
|---|---|---|---|---|---|---|
| PILOT | `noellesroles:pilot` | 好人 | 1 | （旧式）`ModPacketsReciever:1119` / `JetpackItem` | B | ✅ |
| MEATBALL | `noellesroles:meatball` | 好人 | 0 | — | C | ❌ |
| MORTICIAN | `noellesroles:mortician` | 好人 | 0 | — | C | ❌ |
| GREAT_DETECTIVE | `noellesroles:great_detective` | 好人 | 0 | — | C | ❌ |
| BUILDER | `noellesroles:builder` | 好人 | 2 | `starrailexpress:builder_ability`、`starrailexpress:builder_toggle_mode` | B | ✅ |
| JADE_GENERAL | `noellesroles:jade_general` | 好人/彩蛋 | 1 | （旧式）`AbilityHandler:355` | B | ❌ |
| GUEST_GHOST | `noellesroles:guest_ghost` | 好人/警长 | 0 | — | C | ❌ |
| JOJO | `noellesroles:jojo` | 好人/警长/彩蛋 | 1 | `starrailexpress:jojo_timestop` | **A** | ❌ |
| LOCKSMITH | `noellesroles:locksmith` | 好人 | 0 | — | C | ❌ |
| OLDMAN | `noellesroles:oldman` | 好人 | 1 | （旧式）`AbilityHandler:402` | B | ❌ |
| FORTUNETELLER | `noellesroles:fortuneteller` | 好人 | 1 | `starrailexpress:fortuneteller_protect` | **A** | ❌ |
| DIVINER | `noellesroles:diviner` | 好人 | 0 | — | C | ❌ |
| SALTED_FISH | `noellesroles:salted_fish` | 好人 | 1 | `noellesroles:salted_fish_sunbathe` | B | ❌ |
| RETURN_TRAVELER | `noellesroles:return_traveler` | 好人/彩蛋 | 2 | `noellesroles:return_traveler_ability`、`starrailexpress:return_traveler_toggle_mode` | B | ❌ |
| LEATHER_PIG | `noellesroles:leather_pig` | 好人/彩蛋 | 1 | `noellesroles:leather_pig_frenzy` | B | ❌ |
| ELF | `noellesroles:elf` | 好人/警长 | 0 | — | C | ❌ |
| GUARD | `noellesroles:guard` | 好人/警长 | 1 | （无 id）`GuardPlayerHandler::useSkill` | **A** | ❌ |
| SHERIFF | `noellesroles:sheriff` | 好人/警长 | 0 | — | C | ❌ |
| GHOST_EYE | `noellesroles:ghost_eye` | 好人/警长/彩蛋 | 1 | （旧式）`AbilityHandler:492 isGhostEyeRole` | B | ❌ |
| CHEF | `noellesroles:chef` | 好人 | 0 | — | C | ❌ |
| CAKE_MAKER | `noellesroles:cake_maker` | 好人 | 1 | （旧式）`AbilityHandler:394` | B | ❌ |
| ADVENTURER | `noellesroles:adventurer` | 好人 | 1 | （旧式）`AbilityHandler:398` | B | ❌ |
| CONDUCTOR | `noellesroles:conductor` | 好人 | 0 | — | C | ❌ |
| BARTENDER | `noellesroles:bartender` | 好人 | 0 | — | C | ❌ |
| NOISEMAKER | `noellesroles:noisemaker` | 好人 | 1 | `starrailexpress:noisemaker_ability` | **A** | ✅ |
| AWESOME_BINGLUS | `noellesroles:awesome_binglus` | 好人 | 0 | — | C | ❌ |
| VOODOO | `noellesroles:voodoo` | 好人 | 0 | — | C | ❌ |
| RECALLER | `noellesroles:recaller` | 好人 | 1 | （旧式）`AbilityHandler:338` | B | ✅ |
| BETTER_VIGILANTE | `noellesroles:better_vigilante` | 好人 | 0 | — | C | ❌ |
| BROADCASTER | `noellesroles:broadcaster` | 好人 | ? | 未找到入口（白名单里走 `executeMessage`） | 待定 | ✅ |
| GHOST | `noellesroles:ghost` | 好人 | 1 | `starrailexpress:ghost_invisibility` | **A** | ✅ |
| DOCTOR | `noellesroles:doctor` | 好人 | 1 | （组件级）`ToxinItem` / `HedinghongItem` 均 `isRole` 校验 | B | ✅ |
| ATTENDANT | `noellesroles:attendant` | 好人 | 1 | `starrailexpress:attendant_light` | **A** | ❌ |
| PATROLLER | `noellesroles:patroller` | 好人/警长 | 0 | — | C | ❌ |
| LEON | `noellesroles:leon` | 好人/警长 | 1 | （旧式）`AbilityHandler:255` | B | ❌ |
| RESCUER | `noellesroles:rescuer` | 好人 | 0 | — | C | ❌ |
| FIREFIGHTER | `noellesroles:firefighter` | 好人 | 0 | — | C | ❌ |
| ACCOUNTANT | `noellesroles:accountant` | 好人 | 2 | `starrailexpress:accountant_ability`、`starrailexpress:accountant_toggle_mode` | **A** | ✅ |
| ALCHEMIST | `noellesroles:alchemist` | 好人 | 2 | `starrailexpress:alchemist_craft`、`starrailexpress:alchemist_switch_potion` | **A** | ✅ |
| DIVER | `noellesroles:diver` | 好人 | 1 | （旧式）`AbilityHandler:214` | B | ❌ |
| SWAST | `noellesroles:swast` | 好人/警长 | 0 | — | C | ❌ |
| MARTIAL_ARTS_INSTRUCTOR | `noellesroles:martial_arts_instructor` | 好人/警长 | 0 | — | C | ❌ |
| SEA_KING | `noellesroles:sea_king` | 好人/警长 | 1 | `starrailexpress:sea_king_aoe` | **A** | ❌ |
| TAMER | `noellesroles:tamer` | 好人 | 0 | — | C | ❌ |
| CORONER | `noellesroles:coroner` | 好人 | 0 | — | C | ❌ |
| AVENGER | `noellesroles:avenger` | 好人 | 0 | — | C | ❌ |
| ENGINEER | `noellesroles:engineer` | 好人 | 0 | — | C | ❌ |
| FIGHTER | `noellesroles:fighter` | 好人 | 1 | （组件级）`BoxerPlayerComponent:137` `isRole` | B | ✅ |
| AGENT | `noellesroles:agent` | 好人 | 0 | — | C | ❌ |
| ATHLETE | `noellesroles:athlete` | 好人 | 1 | （组件级）`AthletePlayerComponent:118` `isRole` | B | ✅ |
| SUPERSTAR | `noellesroles:star` | 好人 | 1 | （组件级）`SuperStarPlayerComponent:130` `isRole` | B | ✅ |
| VETERAN | `noellesroles:veteran` | 好人 | 1 | （组件级）`VeteranKnifeHandler:78` `isRole` | B | ✅ |
| SINGER | `noellesroles:singer` | 好人 | 1 | （组件级）`SingerPlayerComponent:168` `isRole` | B | ✅ |
| PSYCHOLOGIST | `noellesroles:psychologist` | 好人 | 0 | — | C | ❌ |
| PHOTOGRAPHER | `noellesroles:photographer` | 好人 | 0 | — | C | ❌ |
| PAINTER | `noellesroles:painter` | 好人 | 1 | （组件级）`PainterPlayerComponent:151/252/361` `isRole` | B | ✅ |
| MONITOR | `noellesroles:monitor` | 好人 | 0 | — | C | ❌ |
| GLITCH_ROBOT | `noellesroles:glitch_robot` | 好人 | 1 | （旧式）`AbilityHandler:192` | B | ✅ |
| MAGICIAN | `noellesroles:magician` | 好人 | 0 | — | C | ❌ |
| CLOCKMAKER | `noellesroles:clockmaker` | 好人 | 1 | `starrailexpress:clockmaker_use_skill` | B | ✅ |
| FITTER | `noellesroles:fitter` | 好人 | 0 | — | C | ❌ |
| THE_FOOL | `noellesroles:the_fool` | 好人/警长 | 1 | （无 id）`FoolPlayerComponent::useSkill` | **A** | ❌ |
| COURIER | `noellesroles:courier` | 好人 | 0 | — | C | ❌ |
| DAIYOUSEI | `th_redhouse:daiyousei` | 好人 | 1 | `starrailexpress:daiyouse` | **A** | ❌ |
| MAID_SAKUYA | `th_redhouse:maid_sakuya` | 好人 | 1 | `starrailexpress:maid_sakuya_timestop` | **A** | ❌ |
| BAKA | `th_redhouse:baka` | 好人 | 1 | （旧式）`ModPacketsReciever:275/287` | B | ❌ |
| HOAN_MEIRIN | `th_redhouse:hoan_meirin` | 好人 | 1 | （旧式）`AbilityHandler:148` | B | ❌ |
| PACHURI | `th_redhouse:pachuri` | 好人 | 0 | — | C | ❌ |
| SHIKIEIKI | `th_misc:shikieiki` | 好人 | 1 | `starrailexpress:shikieiki` | **A** | ❌ |
| TENSHI（HINANAWI_TENSHI） | `th_misc:hinanawi_tenshi` | 好人 | 0 | — | C | ❌ |
| HATATE | `th_mount:hatate` | 好人 | 0 | — | C | ❌ |
| MOKOU（HUZIWARA_NO_MOKOU） | `th_lost_forest:huziwara_no_mokou` | 好人 | 0 | — | C | ❌ |
| KIRISAME_MARISA | `th_magic_forest:kirisame_marisa` | 好人 | 1 | `starrailexpress:marisa_magic` | **A** | ❌ |
| BASEBALL_PLAYER | `bouns:baseball_player` | 好人/警长/彩蛋 | 0 | — | C | ❌ |
| WRITER | `bouns:writer` | 好人/彩蛋 | 0 | — | C | ❌ |
| TELEGRAPHER | `bouns:telegrapher` | 好人/彩蛋 | ? | 只找到 `setComponentKey(TelegrapherPlayerComponent.KEY)`，无主动技入口 | 待定 | ✅ |
| BEST_VIGILANTE | `bouns:best_vigilante` | 好人/警长/彩蛋 | 0 | — | C | ❌ |
| CANADA_GOOSE | `meetingrole:canada_goose` | 好人 | 0 | — | C | ❌ |
| POLITICIAN | `meetingrole:politician` | 好人 | 0 | — | C | ❌ |
| CHANGHONG_XIAN | `xiaoyu:changhong_xian` | 好人/警长/彩蛋 | 2 | `xiaoyu:moon_sun_wheel`、`xiaoyu:changhong_guanri` | **A**（子技能 guanri 为 B） | ❌ |
| GAOXIAODI | `xiaoyu:gao_xiaodi` | 好人/警长/彩蛋 | 1 | `xiaoyu:false_realm` | B | ❌ |

---

## 5. A 类（可机械调用）角色清单 —— 15 个

判定依据：handler 里**没有**「施放者必须是本角色」的校验，效果只依赖 `player` 参数本身。

| # | 角色 | id | 技能 id | 为什么是 A |
|---|---|---|---|---|
| 1 | GUARD（警卫） | `noellesroles:guard` | （无 id）`RoleSkill.register(ModRoles.GUARD, GuardPlayerHandler::useSkill)` | `GuardPlayerHandler.useSkill(RoleSkillContext)` 只切换自己的副手武器（RIOT_SHIELD），全文件无 `isRole` |
| 2 | THE_FOOL（愚者） | `noellesroles:the_fool` | （无 id）`FoolPlayerComponent::useSkill` | `useSkill(ctx)` 只有一句 `TarotAssemblyManager.startAssembly(player)`，静态入口 |
| 3 | SEA_KING（海王） | `noellesroles:sea_king` | `starrailexpress:sea_king_aoe` | 内联 handler 只取 `context.player()`，遍历 20 格内水下玩家加 MOVE_BANED/GLOWING/USED_BANED/TURN_BANED |
| 4 | NOISEMAKER（噪音制造者） | `noellesroles:noisemaker` | `starrailexpress:noisemaker_ability` | `NoiseMakerPlayerComponent.useAbility()` L127 起无施放者角色校验（唯一 `isRole` 是跳过 WIND_YAOSE 目标） |
| 5 | GHOST（小透明） | `noellesroles:ghost` | `starrailexpress:ghost_invisibility` | `GhostPlayerComponent.useAbility()` L157 只查 `abilityUnlocked` + 150 金币，不查角色 |
| 6 | ATTENDANT（乘务员） | `noellesroles:attendant` | `starrailexpress:attendant_light` | `AttendantHandler.openLight(ServerPlayer)` → `openLight(player, player.position(), 5)`，无 `isRole` |
| 7 | ACCOUNTANT（会计） | `noellesroles:accountant` | `starrailexpress:accountant_ability` + `accountant_toggle_mode` | `useAbility()` L245 只按 `currentMode` 分流到 executeIncomeSkill/executeExpenseSkill，无角色校验 |
| 8 | ALCHEMIST（炼金术士） | `noellesroles:alchemist` | `starrailexpress:alchemist_craft` + `alchemist_switch_potion` | `craftPotion()` L240 只查自己 potionCraftCounts / 素材 / 金币 |
| 9 | FORTUNETELLER（占卜师） | `noellesroles:fortuneteller` | `starrailexpress:fortuneteller_protect` | `protectPlayer(Player target)` L82 只往自己 `protectedPlayers` 加一条 |
| 10 | MAID_SAKUYA（十六夜咲夜） | `th_redhouse:maid_sakuya` | `starrailexpress:maid_sakuya_timestop` | `TimeStopEffect.tryTriggerStart(player, 20*5, title)` —— **正是「独立静态入口」的范本** |
| 11 | JOJO（乔乔） | `noellesroles:jojo` | `starrailexpress:jojo_timestop` | 同上，同一个 `TimeStopEffect.tryTriggerStart` |
| 12 | KIRISAME_MARISA（雾雨魔理沙） | `th_magic_forest:kirisame_marisa` | `starrailexpress:marisa_magic` | 内联 handler 只遍历 `player.level().players()` 对 6 格内活人上减速 + 点燃 |
| 13 | DAIYOUSEI（大妖精） | `th_redhouse:daiyousei` | `starrailexpress:daiyouse` | 内联 handler 只校验 `context.target()`（存在/非旁观/非创造），然后改目标的 task/mood/minigame 组件 |
| 14 | SHIKIEIKI（四季映姬） | `th_misc:shikieiki` | `starrailexpress:shikieiki`（key `skill.noellesroles.shikieiki.instinct`） | 内联 handler 只读通用 `SREAbilityPlayerComponent` + `GameUtils.getPlayerLastKillInfo(target)`；`.noCastCCA(true)` |
| 15 | CHANGHONG_XIAN（长虹仙，本工程） | `xiaoyu:changhong_xian` | `xiaoyu:moon_sun_wheel` | handler 只做 `AddonRoles.startMoonSunAura(player)` + 给灵矢 + `RoleData.getNullable(...)` 空判（null 也不中断）；觉醒技 `changhong_guanri` 是 **B**（`data == null \|\| !data.isAwakenUnlocked()` 直接 `return false`） |

---

## 6. B 类（需要改造）清单 —— 25 个

| # | 角色 | id | 技能 id | 卡在哪一行 |
|---|---|---|---|---|
| 1 | BUILDER | `noellesroles:builder` | `builder_ability` / `builder_toggle_mode` | `BuilderPlayerComponent.useBuildAbility()` L162 `if (!gameWorld.isRole(player, ModRoles.BUILDER)) return false;` |
| 2 | CLOCKMAKER | `noellesroles:clockmaker` | `clockmaker_use_skill` | `ClockmakerPlayerComponent.useSkill()` L111 同款 `isRole` 校验 |
| 3 | SALTED_FISH | `noellesroles:salted_fish` | `salted_fish_sunbathe` | `SaltedFishPlayerComponent.useSkill(sp)` L119 同款 |
| 4 | LEATHER_PIG | `noellesroles:leather_pig` | `leather_pig_frenzy` | `LeatherPigPlayerComponent.useSkill(sp)` L179 同款 |
| 5 | RETURN_TRAVELER | `noellesroles:return_traveler` | `return_traveler_ability` / `return_traveler_toggle_mode` | `useAbility()` L217 `if (!gameWorld.isSkillAvailable \|\| !gameWorld.isRole(serverPlayer, ModRoles.RETURN_TRAVELER))` |
| 6 | GAOXIAODI（本工程） | `xiaoyu:gao_xiaodi` | `xiaoyu:false_realm` | `FalseRealmManager.start(caster)` L187 `RoleData.getNullable(GaoxiaodiRoleData.class, caster)` 为 null 直接 false |
| 7 | JADE_GENERAL | `noellesroles:jade_general` | （旧式） | `AbilityHandler.handler` L355 `isRole(player, ModRoles.JADE_GENERAL)` |
| 8 | OLDMAN | `noellesroles:oldman` | （旧式） | `AbilityHandler` L402 |
| 9 | CAKE_MAKER | `noellesroles:cake_maker` | （旧式） | `AbilityHandler` L394 |
| 10 | ADVENTURER | `noellesroles:adventurer` | （旧式） | `AbilityHandler` L398 |
| 11 | RECALLER | `noellesroles:recaller` | （旧式） | `AbilityHandler` L338 |
| 12 | LEON | `noellesroles:leon` | （旧式） | `AbilityHandler` L255 |
| 13 | DIVER | `noellesroles:diver` | （旧式） | `AbilityHandler` L214 |
| 14 | GLITCH_ROBOT | `noellesroles:glitch_robot` | （旧式） | `AbilityHandler` L192 |
| 15 | GHOST_EYE | `noellesroles:ghost_eye` | （旧式） | `AbilityHandler` L492 `isGhostEyeRole()`（比对 `role.identifier().equals(GHOST_EYE_ID)`，grep `isRole` 抓不到） |
| 16 | PILOT | `noellesroles:pilot` | （旧式） | `ModPacketsReciever` L1119 + `PilotPlayerComponent` L77 + `JetpackItem` L87 三处 `isRole` |
| 17 | BAKA | `th_redhouse:baka` | （旧式） | `ModPacketsReciever` L275 / L287 |
| 18 | HOAN_MEIRIN | `th_redhouse:hoan_meirin` | （旧式） | `AbilityHandler` L148（`RoleSkill` 里那条 `hoan_meirin_levitation` 在 L880 被注释掉了） |
| 19 | SUPERSTAR | `noellesroles:star` | （组件级） | `SuperStarPlayerComponent` L130 `isRole` |
| 20 | VETERAN | `noellesroles:veteran` | （组件级） | `VeteranKnifeHandler` L78 `isRole` |
| 21 | ATHLETE | `noellesroles:athlete` | （组件级） | `AthletePlayerComponent` L118 `isRole` |
| 22 | FIGHTER | `noellesroles:fighter` | （组件级） | `BoxerPlayerComponent` L137 `isRole` |
| 23 | SINGER | `noellesroles:singer` | （组件级） | `SingerPlayerComponent` L168 `isRole` |
| 24 | PAINTER | `noellesroles:painter` | （组件级） | `PainterPlayerComponent` L151 / L252 / L361 `isRole` |
| 25 | DOCTOR | `noellesroles:doctor` | （组件级） | `content\item\ToxinItem.java` L92 / `HedinghongItem.java` L81 都先 `isRole(player, ModRoles.DOCTOR)` |

> 说明：第 7–18 行的「旧式」通道本身就是一个巨大的 `isRole` if 链，**B 是结构性的**，不是某一行漏写。要变成 A，得把每个角色分支里的效果逻辑抽成「只依赖 player 的静态方法」，再让 if 链和外部调用共用同一份实现。

---

## 7. 待定（2 个，标「不确定」而不是猜）

| 角色 | id | 现象 | 为什么不定 |
|---|---|---|---|
| BROADCASTER（广播员） | `noellesroles:broadcaster` | 在模仿者白名单里（走 `executeMessage` 分支），但全仓库搜 `isRole(..., ModRoles.BROADCASTER)` 只有 `init\events\NRDeathEvents.java:987` 一处（死亡善后，不是主动技） | 找不到「角色本体主动技」的入口；可能技能就是「发一条广播」，没有独立 handler |
| TELEGRAPHER（电报员） | `bouns:telegrapher` | 在模仿者白名单里（`MESSAGE_SKILLS`），`BounsRoles` 里挂了 `.setComponentKey(TelegrapherPlayerComponent.KEY)` | 全仓库**没有**任何 `isRole(..., TELEGRAPHER)`，也没有 `RoleSkill` 绑定；其技能入口疑似只在网络包/客户端侧，我没定位到 |

---

## 8. 非平民阵营数量统计（不进主表）

| 阵营 | 数量 | 说明 |
|---|---|---|
| 官方 · 杀手阵营（`false, true`） | 44 | ModRoles 37 + touhou 8（remilia/furandoru? 见下）+ BounsRoles 3 + ModMeetingRoles 1 |
| 官方 · 中立阵营（`false, false`） | 33 | ModRoles 31 + touhou 4 + BounsRoles 0 + ModMeetingRoles 1 |
| 官方 · SERoles 5 个 | 5 | 全非平民（AMNESIAC/ARSONIST/AVARICIOUS/NECROMANCER/INITIATE） |
| 官方 · SpecialGameModeRoles 4 个 | 4 | 全非平民（SEEKER/CUSTOM_PENDING/SUPER_LOOSE_END/DIRT） |
| addon · 杀手/中立 | 5 | `yaoji`、`taiyuan_shangqing`、`youhun`、`huang`、`huang_thrall` |

> 具体拆比：官方总共 174 个角色条数 = 79 平民 + 95 非平民（ModRoles 69 个非平民 + touhou 11 + BounsRoles 4 + ModMeetingRoles 2 + SERoles 5 + SpecialGameModeRoles 4 = 95）✓
>
> ⚠️ touhou 的 11 个非平民与 10 个平民是按布尔逐个数出来的；`REMILIA`(false,true)、`KOAKUMA`(false,false)、`FURANDORU`(false,false)、`IBUKI_SUIKA`、`HAKUREI_REIMU`、`REIUJI_UTSUHO`、`KOMACHI`、`RINNOSUKE`、`NITORI`、`AYA`、`KAGUYA` 共 11 个。

---

## 9. 模仿者白名单 18 个（`ImitatorSkillRegistry.ALLOWED_ROLES`）

文件：`E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\game\roles\killer\imitator\ImitatorSkillRegistry.java`（683 行）

18 个全部是**平民阵营**：

| # | 角色 | id | 本报告分类 |
|---|---|---|---|
| 1 | RECALLER | `noellesroles:recaller` | B（旧式） |
| 2 | SUPERSTAR | `noellesroles:star` | B（组件） |
| 3 | VETERAN | `noellesroles:veteran` | B（组件） |
| 4 | TELEGRAPHER | `bouns:telegrapher` | 待定 |
| 5 | BROADCASTER | `noellesroles:broadcaster` | 待定 |
| 6 | ATHLETE | `noellesroles:athlete` | B（组件） |
| 7 | FIGHTER | `noellesroles:fighter` | B（组件） |
| 8 | GHOST | `noellesroles:ghost` | **A** |
| 9 | NOISEMAKER | `noellesroles:noisemaker` | **A** |
| 10 | SINGER | `noellesroles:singer` | B（组件） |
| 11 | GLITCH_ROBOT | `noellesroles:glitch_robot` | B（旧式） |
| 12 | CLOCKMAKER | `noellesroles:clockmaker` | B |
| 13 | ALCHEMIST | `noellesroles:alchemist` | **A** |
| 14 | PILOT | `noellesroles:pilot` | B（旧式） |
| 15 | PAINTER | `noellesroles:painter` | B（组件） |
| 16 | BUILDER | `noellesroles:builder` | B |
| 17 | ACCOUNTANT | `noellesroles:accountant` | **A** |
| 18 | DOCTOR | `noellesroles:doctor` | B（组件） |

其它事实：

- `MESSAGE_SKILLS` = TELEGRAPHER、BROADCASTER，走 `executeMessage(roleId, player, message, comp, isPermanent)`。
- `SKILL_COOLDOWNS` 对这 18 个统一 `put(90*20)`（= 1800 ticks）；**注释里写的 30/60/90 秒与代码值不一致**，实际全是 90 秒。
- `execute(...)` 是 if 链，18 个角色**各自有独立实现**（`executeRecaller` / `executeStar` / `executeVeteran` / `executeAthlete` / `executeBoxer` / `executeGhost` / `executeNoiseMaker` / `executeSinger` / `executeGlitchRobot` / `executeClockmaker` / `executeAlchemist` / `executePilot` / `executePainter` / `executeBuilder` / `executeAccountant` / `executeDoctor` + `executeMessage`），**不复用原角色组件**；失败返回 `SkillResult.FAIL`。
- 类注释写「只允许复制 8 个好人角色」，**已过期**，实际 18 个。

---

## 10. 统计时踩到的坑（都实际踩过）

1. **构造器形态有 5 种，不止一种**
   `NormalRole` / `EggRole` / `TouhouRole` / `ExtraEffectRole` / 自定义子类（`MeatballRole`、`ChefRole`、`FoolRole`、`MonokumaRole`、`SeekerRole`、`InitiateRole`、`RainbowCreeperRole` …）。
   ModRoles.java 的 132 个常量里，**只有 111 个是 `new NormalRole|EggRole(`，另外 21 个是自定义类构造**。用 `new NormalRole` 做全量统计会直接漏 21 个（我第一次就漏了 `OLDMAN`，它是 `ExtraEffectRole`）。

2. **布尔参数中间夹着行内注释**
   ```java
   new MeatballRole(MEATBALL_ID, new Color(217, 173, 143).getRGB(),
       true,   // isInnocent = 乘客阵营
       false,  // canUseKiller
   ```
   任何跨布尔的裸正则都会失败或吞掉别处的 `true, false`。正确做法：**先剥 `//.*$`，再按「每个常量声明到下一个声明」切片**。我先用全文件正则得到 53/30/28（错），切成 132 段后才是 63/37/31 + 1 未解析（对）。

3. **注释会骗人，只信布尔值**
   - `th_redhouse:maid_sakuya`：`true, // isInnocent = 非乘客阵营（杀手）` —— 注释说杀手，值是 `true` 且 `canUseKiller=false`，**实际是平民**。
   - `th_mount:ayayaya`：`false, // isInnocent = 乘客阵营` + `true, // canUseKiller = 无杀手能力` —— 注释两处都错位，实际是**杀手**。
   如果按注释统计，会同时错判这两个。

4. **`SUPERSTAR` 的 id 不叫 superstar**
   `SUPERSTAR_ID = Noellesroles.id("star")` → `noellesroles:star`。按常量名推 id 会错。

5. **有跨行声明和「看不见布尔」的构造**
   - `BANDIT` 的常量声明跨 3 行（L2320-2322），单行正则抓不到。
   - `MONOKUMA` 是 `new MonokumaRole()` **无参构造**，两个布尔藏在 `MonokumaRole` 类内部 —— 我这套正则永远解不出，只能人工判定为中立。

6. **「技能」不等于 `RoleSkill`**
   官方还有第二套旧式主动技通道 `E:\yuanma\StarRailExpress-master\src\main\java\org\agmas\noellesroles\AbilityHandler.java`（`handler(ServerPlayer)`，一条 `isRole(...)` if 链），以及 `ModPacketsReciever.java` 里的专用包。
   **模仿者白名单 18 个里有 12 个没有任何 `RoleSkill` 绑定** —— 只按任务给的「63 处 / 11 处」两处注册表统计，这 12 个会被错判成「无技能」。

7. **`isRole` 不是唯一的角色判定方式**
   `GHOST_EYE` 用 `isGhostEyeRole()`（比对 `role.identifier().equals(GHOST_EYE_ID)`），`RoleData.getNullable(SomeRoleData.class, player)` 也是隐式判定（`FoolPlayerComponent` / `GaoxiaodiRoleData` / `ChanghongXianRoleData` 都这么用）。grep `isRole` 找不到它们。

8. **`setVigilanteTeam(true)` 不等于独立阵营**
   ModRoles 里 12 处 `setVigilanteTeam(true)`（GUEST_GHOST / JOJO / ELF / GUARD / SHERIFF / GHOST_EYE / PATROLLER / LEON / SWAST / MARTIAL_ARTS_INSTRUCTOR / SEA_KING / THE_FOOL）**全部本来就是 `innocent=true`**，没有「非平民却打了警长标」的情况。它是追加标签，不改变 innocent。
   ⚠️ 本条只覆盖 ModRoles，**漏了另外 7 个**（touhou 3 个 + 本工程 2 个 + Bouns 2 个），实际警长角色 19 个 —— 见 §12.2，本条的「12 处」口径已作废。

9. **`new NormalRole(...)` 不等于官方角色**
   本工程 addon 走 habitrain v2：`RoleDefinition.builder(...).faction(RoleFactionProfile.builder().innocent()...)` + `roleFactory` 返回 `NormalRole/EggRole`，**同一角色的阵营写了两遍**（definition 的 faction 与工厂的构造布尔），两处必须一致（SKILL.md 要求）。按其中一个统计会对不上。

10. **行数统计的坑（Windows PowerShell 5.1）**
    `Get-Content | Measure-Object -Line` 在本机把 `ModRoles.java` 报成 2177 / 2504 行（真实 2634 行），中文还会乱码。必须用
    `([System.IO.File]::ReadAllText($p,[System.Text.Encoding]::UTF8)) -split "\`n"`。
    本报告所有行号/条数都来自这条路径。

11. **不在任务清单里、但确实是角色定义的文件**
    `…\net\exmo\sre\repair\role\RepairRoles.java`（12 个，4 平民）、`…\net\exmo\sre\gooseduck\role\GooseDuckRoles.java`（2 个，1 平民）。任务清单没列，本报告未计入主表（已在 §3 备注）。

---

## 11. 给「外部调用」的落地建议（基于上表）

- **A 类 15 个**：可以直接从外部调 handler 等价逻辑（把 handler 里的内联体抽成 `static void doX(ServerPlayer)`），不需要改官方源码。
- **B 类 25 个**：卡点集中在 3 类，改造成本从低到高：
  1. 组件方法里只有一行 `isRole` 前置校验（BUILDER / CLOCKMAKER / SALTED_FISH / LEATHER_PIG / RETURN_TRAVELER / SUPERSTAR / VETERAN / ATHLETE / FIGHTER / SINGER / PAINTER / DOCTOR）→ 抽出一个「跳过校验」的内部方法即可。
  2. 旧式 `AbilityHandler` if 链里的分支（JADE_GENERAL / OLDMAN / CAKE_MAKER / ADVENTURER / RECALLER / LEON / DIVER / GLITCH_ROBOT / GHOST_EYE / HOAN_MEIRIN）→ 需要把每个分支的效果逻辑外提，链本身保留。
  3. 网络包入口（PILOT / BAKA）→ 入口在 `ModPacketsReciever`，需要绕开包层直接调组件。
- **C 类 39 个**：按本报告口径「没有统一技能」，若某个角色其实有物品驱动能力，需要单独再查物品注册表。

---

## 12. 补正（2026-11-01）：按「复制/继承 = 平民阵营、不含警阵营」重算

### 12.1 口径（用户 m00963 定案）

> 「复制是能复制平民阵营的，不是警阵营，继承也一样」

代码侧**已经是这个口径**：`E:\yuanma\xiaoyu\src\main\java\net\xiaoyu\addon\role\InheritedSkills.java:117-122`

```java
public static boolean isInheritable(SRERole role) {
    return role != null
            && role.isInnocent()
            && !role.isVigilanteTeam()
            && isUnlockable(role.identifier());
}
```

万法符（`item\WanfaTalismanItem.java`）与万业真血（`role\WanyeBloodMechanic.java`）都调这一个函数。所以 §4 的「81 平民」是**角色池**，不是**可复制池**；可复制池还要再过一道 `!role.isVigilanteTeam()`。

### 12.2 §10.8 作废：警长角色实际 19 个，不是 14 个

| 来源 | 角色 |
|---|---|
| `ModRoles.java`（12） | GUEST_GHOST / JOJO / ELF / GUARD / SHERIFF / GHOST_EYE / PATROLLER / LEON / SWAST / MARTIAL_ARTS_INSTRUCTOR / SEA_KING / THE_FOOL |
| `BounsRoles.java`（2） | BASEBALL_PLAYER / BEST_VIGILANTE |
| `THMiscRoles.java:67`（1） | SHIKIEIKI —— 链上写，**§4 表漏标为「好人」** |
| `RedHouseRoles.java:147`（1） | HOAN_MEIRIN —— 链上写，**§4 表漏标为「好人」** |
| `role\touhou\roles\THTenshiRole.java:53`（1） | HINANAWI_TENSHI —— **写在构造器里**，链上看不到，§4 表漏标为「好人」 |
| 本工程 addon（2） | `xiaoyu:changhong_xian` / `xiaoyu:gao_xiaodi` |

`THTenshiRole` 是最容易被漏的一种：`setVigilanteTeam(true)` 在构造器里，凡是 `new THTenshiRole(...)` 的实例都自动带警长标 —— 按「注册链上有没有 setVigilanteTeam」抓会漏。

另外 `TMMRoles.java:44` 还有一处（基础警长角色），它不在本报告的 81 里。

### 12.3 重算数字

| 项目 | 原报告（81 全量） | 修正（62 平民非警） |
|---|---|---|
| 角色总数 | 81 | **62** |
| 带主动技能 | 40 | **30**（A 9 / B 21） |
| 待定（BROADCASTER / TELEGRAPHER） | 2 | 2 |
| 无技能（C） | 39 | **30** |
| A 类 | 15 | **9** |
| B 类 | 25 | **21** |
| 今天可复制 | 19 | **19**（白名单 18 + 女仆 1，全部是平民） |
| 补完 A 类后 | 28 | **23** |
| 再补 B 类（天花板） | 42 | **32** |

校验：9 + 21 + 2 + 30 = 62 ✓；19 + 4 + 9 = 32 ✓

### 12.4 A 类里被警长剔掉的 6 个

`GUARD`、`THE_FOOL`、`SEA_KING`、`JOJO`、`SHIKIEIKI`、`CHANGHONG_XIAN` —— 全部过不了 `!role.isVigilanteTeam()`，不能接进门禁表。

### 12.5 剩下 4 个 A 类新增的可行性

| 角色 | 技能 | 能否直接调 | 备注 |
|---|---|---|---|
| ATTENDANT（乘务员） | `starrailexpress:attendant_light` | ✅ | `AttendantHandler.openLight(player)`；无目标、无角色校验；CD 60s |
| KIRISAME_MARISA（雾雨魔理沙） | `starrailexpress:marisa_magic` | ✅ | 6 格内除自己全员缓慢 II + 点燃 5 秒；CD 60s |
| FORTUNETELLER（占卜师） | `starrailexpress:fortuneteller_protect` | ⚠️ 需要 target | 要 `context.target()` 的 UUID，还要扣 200 金币；CD 120s |
| DAIYOUSEI（大妖精） | `starrailexpress:daiyouse` | ⚠️ 需要 target | 要 `context.target()` 的 UUID，清目标任务 / 小游戏、加心情；CD 60s |

`InheritedSkills.Skill.cast` 现签名是 `BiFunction<ServerPlayer, String, Result>`，**没有 target 参数** —— 要接这两个得先扩签名（加 `UUID target`），并定「目标怎么选」（准星射线最省事，与太渊标记同一套）。

### 12.6 其余结论不变

- §10 除第 8 条外的各条仍然成立（两套技能通道、注释不可信、id 不按常量名推、`THTenshiRole` 式构造器写法只是新增一类坑）。
- `RepairRoles`（4 平民）/ `GooseDuckRoles`（1 平民）仍未计入；若计入，平民总数 62 → 67，其余数字要重算。
- B 类 21 个里 12 个已在白名单（今天就能复制），真正要写适配器的 9 个：`SALTED_FISH`、`LEATHER_PIG`、`RETURN_TRAVELER`、`JADE_GENERAL`、`OLDMAN`、`CAKE_MAKER`、`ADVENTURER`、`DIVER`、`BAKA`。
