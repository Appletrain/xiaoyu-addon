# AGENTS.md

管辖范围：**本仓库根（= 工程根，工作区里是 `mods/xiaoyu`）**。仓库外只读参考目录见 §1 的「本机参考」列。
工作目录落在本目录或其任意子目录时，本文件生效。

> 来源：Mike 的规则文件（2026-10-22）+ 小鱼本机实测修正。
> 本文件只写「该怎么做」。**改动历史、踩坑过程写进 `README.md`，不要往本文件追加流水账。**

---

## 0. 用户与语言

- 称呼用户为 **小鱼**。
- 中文回答；代码注释、日志、提交说明用中文。
- `tools\*.ps1` 与校验器**必须纯 ASCII**（PowerShell 5.1 解析雷，见 §6）。
- **只问会改变实现的缺失信息**（玩法细节、规则取舍、视觉取向）。能从源码/README 直接确认的，自己查，别问。

---

## 1. 工程地图（小鱼说这个词 = 这个实物）

| 关键词 | 是什么 | 路径 | 可写 |
|---|---|---|---|
| **官方 / 上游 / 本体 / dlc** | StarRailExpress **5.0.0**（Fabric 1.21.1，Mojang mappings，含 `starrailexpress`/`noellesroles`/`stupid_express`/`harpymodloader`/`net.exmo`） | `E:\yuanma\StarRailExpress-master\`（本机参考，仓库外） | ❌ **只读**，`src\**\*.java` 一个字节都不能动 |
| **core / 核心 / api** | `habitrain_core` **2.1.2**（API 2.3 / role_api 2.0），角色扩展 API v2 的宿主（编译可用 2.1.0；2.0.39 / 2.0.26 仅留作回滚） | `libs\habitrain_core-2.1.2.jar`、旧版 `_core39\`、`_hbcore\`、`_corejar\` | ❌ 只有 jar，无源码 |
| **抽奖 / lottery / 补齐** | `habitrain_lottery` **1.1.58**（皮肤/邮件/资产/角色卡/每日任务，MIT） | `E:\yuanma\habitrain_lottery-1.1.58.jar` | ❌ 只有 jar |
| **小鱼 / xiaoyu / 本工程** | **Xiaoyu Addon**（`id=xiaoyu`，**1.1.0**，`depends: starrailexpress >=5.0.0 + habitrain_core >=2.1.0 + wathe + cloth-config + geckolib`） | 本仓库根 | ✅ 唯一可改的工程 |
| **接口文档 / SKILL** | 角色扩展 API v2 官方接入文档 + `SKILL.md` + 12 篇 references | `E:\yuanma\哈比列车角色接口v2接入包-2.0.25\...\using-habitrain-role-extension-api\` | ❌ 只读 |
| **字节码事实** | 2.0.25 的 v2 API 字节码核对结论 | `habitrain-v2-api-facts.md` | 只读 |
| **本工程现状** | 全量实现说明、踩坑、太渊设计 | `README.md`（1806 行）、`docs\taiyuan-shangqing-design.md` | 只读，可追加 |

已注册角色（path 全局唯一，**不可复用**）：`xiaoyu:changhong_xian`（长虹仙，警长阵营）、`xiaoyu:yaoji`（妖姬，杀手）、`xiaoyu:youhun`（游魂，太渊中间形态，不随机生成）、`xiaoyu:taiyuan_shangqing`（太渊上卿，杀手）。

---

## 2. 文件访问边界（Mike 规则，按本机修正）

- **可写**：本仓库根内（工作区 `mods/xiaoyu`）；`E:\yuanma\` 旧目录只作参考。
- **只读参考**：`E:\yuanma\StarRailExpress-master\`（官方源码）、`E:\yuanma\哈比列车角色接口v2接入包-2.0.25\`、`E:\桌面\整合包\`（JDK/游戏）、`D:\` 根与 `E:\桌面\` 里的素材 jar/皮肤包。
- **禁止**：改官方 `StarRailExpress-master\src\` 的 Java（验证器断言「源 Mod .java 零改动」）；读写 `_crash_*`、`_dumps`、`_jarcheck*`、`.gradle`、`build` 里的临时物（排障需要时先问小鱼）。
- **本地部署写入**只允许一个位置：`E:\.minecraft\versions\列车自动更新\automodpack\modpacks\play.simpfun.cn-20674\mods\`（注意不是 `versions\列车自动更新\mods\`）。
- **远端服（简幻欢）**：SFTP `sfe4-connect.simpfun.cn:2011`，用户 `sfe3392995.70196258`，密码与 hostkey 见 `README.md` §9。工具：`tools\sftp_probe.ps1`（只读列表）、`sftp_get.ps1`（只读下载）、`sftp_put.ps1`（上传，`-Backup -VerifyHash` 必带）。
  - 远端**只许写** `/mods/xiaoyu-1.0.0.jar`（及回滚用的 `.bak-*`）；`config/`、`world/`、`server.properties` 等一律只读，要改先问小鱼。
  - 传 jar 前**必须确认服务器已停**（运行中传 → `ZipException: invalid LOC header`）。
  - **重启只能小鱼在面板点**，SFTP 做不到；传完就交给小鱼重启。
  - 服端 jar 会被 `automodpack` 打包下发给客户端 → 服端版本 = 客户端版本，改了必须传服端。

---

## 3. 构建、验证、交付（硬性，违反即返工）

**环境**：`JAVA_HOME=E:\桌面\整合包\java21`（系统 PATH 的 java 不是 21，必须每次显式设）。
本机已缓存 Gradle 9.6.1 + loom 1.17.13 + MC 1.21.1 映射，正常无需下载。

**一律 wrapper + `--no-daemon`**（Mike 规则）：

```powershell
$env:JAVA_HOME='E:\桌面\整合包\java21'
cd 'E:\yuanma\appletrain-workspace\mods\xiaoyu'
.\gradlew.bat build --no-daemon          # build → check → test → verify → assemble
```

- 改过源码 → **必须**跑 `build --no-daemon`（或 `test --no-daemon`，verify 是 test 的 finalizer，永不跳过）。
- 验证基线：**全绿**（2026-10-29 实测 884/884；断言条数随工程文件数浮动，以本次输出为准）。`docs\verification-status.md` 是上次运行写死的记录（2026-09-24 / 521 条），**已过期**，以本次输出为准。
- ⚠️ `tools\build_and_verify.ps1`、`tools\hermes-verify.ps1` 是既有脚本，**都没带 `--no-daemon`**。要用脚本就先把参数补上，或直接手跑上面的命令。
- **只编译通过 ≠ 完成**。静态层通过不等于游戏行为正确；实机没验证的，回复里写「未实机验证」。

**交付**：
1. 产物 `build\libs\xiaoyu-1.0.0.jar` → 复制到 `dist\`；
2. 部署到整合包 `mods\`：**必须在游戏完全退出后复制**（运行中复制会得到损坏 zip，启动报 `ZipException: invalid LOC header`）；
3. 整合包里 `star_rail_express >= 5.0.0` 与 `habitrain_core >= 2.1.0` 必须同时在（`depends` 硬依赖，缺了拒载）；`geckolib` 现在被打进 jar，整合包里的独立 geckolib 要删掉，否则同 id 重复。
4. **远端服**（要上线到多人服时才做，流程见 `README.md` §9）：服务器停 → `tools\sftp_put.ps1 -LocalFile build\libs\xiaoyu-1.0.0.jar -RemoteFile /mods/xiaoyu-1.0.0.jar -Backup -VerifyHash` → 让小鱼在面板点重启 → 从 `logs/latest.log` 确认四行 `Registered ADD role xiaoyu:*` 且无 `[xiaoyu]` 报错（有错就回滚 `.bak-*`）。

**Java 进程清理**：`--no-daemon` 的一次性 Daemon 应在命令结束自动退出。收工前确认本次 build 的 java 子进程已退出；有遗留先 `.\gradlew.bat --status` 查，只有确认同版本同用户目录无其他构建任务时才 `--stop`。**禁止按 `java.exe` 名称批量结束进程**，不得关掉游戏/IDE。查不到归属就如实说明。

---

## 4. 死亡处理铁律（红线，违反即返工）

> 这条被违反过**多次**（2026-10-20 ～ 10-22 反复纠正）。本游戏的「阵亡」是**直接判死**，不是血量机制。
> 只要任务沾到 死亡 / 击杀 / 复活 / 胜负 / 附身替抗 / 游魂，**动手前必须先按本节自检并说明走哪条路径**。
> 不要套用原版 MC 的死亡直觉。

### 4.1 三条路径（只有这三种）

| 路径 | 谁触发 | 该挂什么 | 用来做什么 |
|---|---|---|---|
| **A 官方判死**（唯一正常路径） | 刀右键、枪、警棍、处决、巫毒 → `GameUtils.killPlayer(...)` | `AllowPlayerDeathWithKiller` / `AllowPlayerDeath`（返回 `false` = 不让死）<br>`OnPlayerDeathWithKiller` / `OnPlayerDeath`（死已成定局） | 拦截、改判、转形态、善后 |
| **B 原版血量伤害** | 左键近战、摔伤、火、范围伤害等 MC 原生结算 | `ServerLivingEntityEvents.ALLOW_DAMAGE` | 免伤、伤害转发、状态判定。**不要在这里判死** |
| **C 被外部绕过的 `die()`** | 外部插件/决斗系统（日志 `X was killed while fighting ...`）直接 `player.die(...)` | `@Mixin(ServerPlayer.class)` 拦 `die` HEAD + `ci.cancel()`（本工程 `TaiyuanDeathGuardMixin`） | 兜底，把绕过 A 的死法拉回 A 的效果 |

### 4.2 禁止（出现即算 bug）

- ❌ 用 `player.die(...)`、`setHealth(0)`、`kill()`、`discard()` 当作「本局阵亡」。
- ❌ 用 `ServerLivingEntityEvents.AFTER_DEATH` 当阵亡回调 —— **永不触发**（源 Mod 只 `setGameMode(SPECTATOR)`）。
- ❌ 用 `getHealth() <= 0`、`isDeadOrDying()` 判断「本局阵亡」。
- ❌ 在 `ALLOW_DAMAGE` 里判死/转形态（会造成「既不死亡也不掉血」的卡状态，2026-10-21 已踩）。
- ❌ 把「原版伤害」和「伤害/阵亡」当同一件事 —— 本工程是两个词、两条链路（`TaiyuanEvents` 类注释有术语表）。

### 4.3 必须

- 判活人用 `GameUtils.isPlayerAliveAndSurvival(...)`，但要记住**它把 SPECTATOR 当死** → 自己的 `POSSESSING` / `GHOST` / `REALM` 状态必须单独算「活着」，否则胜负判定出错。
- 留不留尸由 `killPlayer(victim, spawnBody, killer, reason)` 第二参控制；尸体是 `PlayerBodyEntity`，**不是玩家**。
- 死因一律用 `GameConstants.DeathReasons.*`，不要自己编字符串。
- **`killPlayer` 是同步触发事件**的：先把角色状态改成「已处理」再调 `killPlayer`，否则事件里读到旧状态会重复触发（`TaiyuanMechanics.realDeath` 的注释就是这条）。
- **护盾不要自己预判**：官方扣盾发生在 `AllowPlayerDeath*` 之后、`AfterShieldAllowPlayerDeath*` 之前。要「有盾先碎盾、碎完才转形态」，就把逻辑挂在 **AfterShield** 两个事件上，别去判 `SREArmor` / `SREWeakArmor` / `Psycho` 三种盾（漏一种就会出现「盾还在却已经转形态」）。
- 两种伤害都要拦且规则一致：里世界两种都无效；附身替抗按攻击者阵营分流。

### 4.4 动手前自检（回答不了就别写代码）

1. 这次死亡来自 **A / B / C** 哪条？
2. 我拦的是「判死前」（改判）还是「判死后」（善后）？
3. 目标状态改在 `killPlayer` **之前**还是之后？
4. 非致死伤害（摔一下、被打退）会不会误触发？游魂只认**致死**伤害。

---

## 5. 做角色：唯一正确路径（v2 托管注册）

### 5.1 先读文档，别猜

| 任务 | 先读 |
|---|---|
| 新角色 / 初次接入 | `SKILL.md` §1–§5 + `references\01-setup-and-registration.md`、`02-definitions-and-patches.md` |
| 死亡、被动、胜利、tick | `references\03-hooks-and-win.md` |
| 状态 / 同步 / HUD 数值 | `references\04-state.md`（+`06-client.md`） |
| 按键、选人、网络技能 | `references\05-actions.md`、`06-client.md` |
| 从零做完整角色 | `references\10-complete-example.md` |
| 查包名/签名 | `references\11-api-index.md` |

### 5.2 链路（已迁移，不要回头）

```
fabric.mod.json: entrypoint "habitrain:role_extensions" → HabitrainRoleProvider
   → RoleExtensionEntrypoint.register(RoleExtensionRegistrar)
   → registrar.add(RoleDefinition)            ← 只能用回调参数里的 registrar
   → Core 内部替我们调 TMMRoles.registerRole()
```

- **禁止**再写 `TMMRoles.registerRole(...)`、禁止自己碰 `RoleExtensionApi.instance().registrar()`。
- provider 必须有 **public 无参构造器**；constructor/静态块里不许调运行时客户端 API。
- 注册批次是**事务**：抛异常会整批回滚且不一定留 INVALID 行 → provider 里**不要 catch**，让问题暴露。
- 注册期**只做声明**，不执行玩法副作用（不注册进 tick/SERVER_STARTED/按键）。
- `requiresClient()`：用了 Core 受管 HUD/Screen/Skin 才 `true`，且必须同时提供 `habitrain:role_client_extensions`；否则双方一致性校验失败。本工程角色目前都是 `false`，客户端表现自己写。
- **必须用 `roleFactory`**：`RoleDefinition` 覆盖不了 `setCanKillWithBowAndCrossbow`/`setServerGameTickEvent`/`setRoleData`/`getShopEntries()`/`getDefaultItems()` 等。工厂返回完整配置的 `NormalRole`，且**声明字段与工厂值必须一致**（Core 会再叠一层）。

### 5.3 新增角色 checklist（照抄现有角色改，别从零编）

1. **id**：`XiaoyuAddon.id("<path>")`，path 全局唯一（源 Mod 同步只用 path，重名互相顶替）。
2. **角色定义**：`RoleDefinition.builder(...)` + `roleFactory`，放进对应 `*Roles.java`，在该文件 `register(registrar)` 里 `registrar.add(...)`，并在 `AddonRoles.registerViaHabitrain()` 里按序调用。
3. **阵营**：`true/false`=乘客（好人）、`false/true`=杀手（自带刀）、`false/false`=中立；警长另有 `setVigilanteTeam(true)`。
4. **技能**：`RoleSkillSpec.of(RoleSkill.Definition)` 列表 → `RoleDefinition.skills(...)`。**一次全量**（整体替换，分两次注册会丢掉前一次）。
5. **状态**：继承 `SimpleRoleData`，`RoleData.getNullable(X.class, player)` 取；重要变更才 `sync()`；**只在服务端写**。
6. **商店**：重写 `getShopEntries()`。**不要用 `ShopContent.customEntries`**（源 Mod 在 `SERVER_STARTED` 会 clear）。
7. **刷新**：`setDefaultMax` / `setDefaultEnableChance` / `setDefaultEnableNeededPlayerCount` / `setDefaultSpawnMaps`，并在注册时调 `AddonSpawnInfoConfig.ensureEntry()` 幂等补写 `config\starrailexpress-spawninfo.json`（已有的手改值不覆盖）。
8. **文案**（缺一个就显示原始键名），`assets\xiaoyu\lang\zh_cn.json` **和** `en_us.json` 双份：

   | 键 | 用途 |
   |---|---|
   | `announcement.star.role.<path>` | 角色名 |
   | `announcement.star.goals.<path>` | 目标 |
   | `info.screen.roleid.<path>` | 角色介绍（可 `\n`） |
   | `info.screen.roleid.<path>.simple` | 一句话简介 |
   | `star.settings.role.<path>` | 设定面板（键存在才渲染） |
   | `star.story.role.<path>` | 故事页（键存在才渲染） |
   | `skill.xiaoyu.<角色>.<技能>` | 技能名 |
9. **客户端**：只在 `XiaoyuAddonClient` 注册 HUD/渲染/按键；资源放 `assets\xiaoyu\`。
10. **验证**：`build --no-daemon` 全绿（校验器含「源码里所有翻译键必须中英都存在」「新增物品不得占用 `assets/minecraft/**`」等断言），再实机。

> README §2/§4 是**迁移前**的老写法（`TMMRoles.registerRole` / `RoleSkill.register`）。以 `AddonRoles.java` + `AddonSkills.java` 的现状为准。

---

## 6. 已知硬坑（照做，别重踩；详情见 README §6）

1. **死亡相关问题一律先过 §4 自检**：源 Mod 的「死亡」只 `setGameMode(SPECTATOR)`，`LivingEntity.die()` 永不触发 —— 三条路径、禁止项、自检问题全在 §4。
2. **默认不写 Mixin、不改源 Mod**：缺事件先用现有事件绕（官方 `docs\api.md` §10 有全表）。本工程现有 **37 个 Mixin**（以下仅列部分，完整名单见两个 Mixin 配置。common 21：`VoiceIsolation` / `SkinBroadcast` / `TaiyuanDeathGuard` / `ForceDeathContext` / `UntargetableWhileHeld` / `NoPickupWhilePossessing` / `PossessingAliveCheck` / `XiaoNaoWhitelist` / `TraitorFaction` / `TraitorSurvival` / `TraitorLastStandCount` / `TraitorXiaoNao` / `RoleVisibilityTraitor`；client 16：`AnimalDisguiseRender` / `BlockedAction` / `ForceHidden` / `InventoryPlayerGrid` / `MarkedHighlight` / `MutePsychoDrone` / `NoShopWhilePossessing` / `PossessingNotSpectatorClient` / `SpectatorVisionWhilePossessing` / `TraitorHudRole` / `TraitorNightVision` / `TraitorSREClient` / `TraitorTimeRole` / `TraitorTrainHud` / 访问器 `ScreenInvoker`）。`ForceDeathContext` 用于在 `GameMode.killPlayer` 调用期间透传 `forceDeath`，因为 SRE 的死亡与护盾后事件没有该参数，且强制阵亡会忽略事件取消结果。
3. **`level.playSound(null,...)` 不是全图**：volume ≤ 1.0 时半径恒 16 格 → 要全图就**逐人**发 `ClientboundSoundPacket`（声源坐标写成接收者自己的坐标）。
4. **刷新概率是层层串联摇号**：普通角色要摇两次同一个 `enableChance`（`enableChance=200` 最终约 **0.04%**，要最终 p 取 `enableChance ≈ 10000×√p`，最终 2% → 1414）。**彩蛋角色（`EggRole`）前面还有一道彩蛋局门**：`玩家数 ≥ 12` **且** `random(0..100) ≤ 15` 才会摇号，最终概率 = `15% × enableChance`（长虹仙 3000 ⇒ 约 4.5%）。⚠️ 彩蛋角色的定义里**绝不能**再挂 `specialMapRole`（`specialMapRole(...)` 或 `setSpecialMapRole(...)`）：`applySpecialMapRoles` 会无条件把 `ROLE_MAX` 写回 `maxSpawn`，把彩蛋门整个覆盖成「每局必出」。
5. **模型 JSON 旋转角只许 ±45 / ±22.5 / 0**，否则物品变紫黑棋盘。
6. **换职业后要不要手动发刀，取决于目标职业有没有默认物品**：`changeRole` 只通过 `ModdedRoleAssigned → RoleInitialItems` 发放**目标职业 `getDefaultItems()` 里的东西**；原版 `TMMRoles.KILLER` 默认物品是空的，所以「转普通杀手」必须自己 `add(KNIFE)`（游魂 `usurp` 就是这么做的，别删）。
7. **`build\devlibs\*-dev.jar` 是历史产物**：校验器第 2 层（字节码事实）跑在旧 dev jar 上，新增类不在其中（已知缺口，别以为是 bug）。
8. **视觉/观感只能人眼判定**：模型朝向、贴图观感不要靠推算，做成可选变体让小鱼在游戏里切（`/xiaoyu bow 0-5` 就是为此）。
9. **`tools\*.ps1` 纯 ASCII** + PowerShell 5.1 四个雷：`[double]($x[0])` 要括号、别写链式括号断言、数组 join 别生成 `[,`、`ZipFile` 前先 `Add-Type`。
10. **别自动改版本号**：`mod_version` 由人手动改；改完必须同步 `tools\*.ps1` 里硬编码的 `xiaoyu-1.0.0`（4 个脚本、7 处），否则 verify 找不到 jar。

---

## 7. 代码改动规矩

- **大改先给方案**（玩法规则、状态机、新机制），小鱼确认后再动工；小修小补直接做。
- 注释解释**为什么**（尤其是和源 Mod 字节码/行为对齐的地方），不要复述代码做了什么。
- 不新增依赖；必须新增时走在线仓库，不要把 jar 直接丢进工程。
- 新逻辑优先事件/API，其次 `RoleData` tick，最后才是 Mixin。
- 每次改完自问：注册期有没有副作用？客户端/服务端是否都覆盖？失败路径会不会卡状态机？
- **不要往本文件追加历史**；变更写到 `README.md` 对应小节（带日期与原因）。

---

## 8. 当前进行中：太渊上卿（`xiaoyu:taiyuan_shangqing`）

- 设计定稿：`docs\taiyuan-shangqing-design.md`（2026-10-21，含状态机、数值、复用点、风险表）。
- **规则定稿 v2026-10-22（用户原话整理，以此为准；与旧记录冲突时以本节为准）**：

  - **标记**：按 G 标记**准星对准的那个人**（服务端 3 格射线 + 方块遮挡裁剪，照监察员的实现；不再是「身边 2 格扫描」），最多 3 人，被标记者在太渊眼里是**深绿色**框（`MARK_COLOR = 0xFF2E7D32`；小透明这类默认不出框的角色也能标出来）。
  - **附身**：E 开背包只列已标记者头像，点头像**远距离**附身。**附身靠每 tick 传送（TP）实现，这是预期行为——不要改成「不传送」**（README L1593 那条已作废）。
  - **附身（2026-10-24 改成真旁观，照鹈鹕）**：`POSSESSING` 状态 + `setGameType(SPECTATOR)` + 每 tick 把旁观相机挂到宿主身上 + `Attributes.SCALE × 0.45`（退出还原）。旁观会被源 Mod 当死人，所以**必须**同时挂三道兜底，缺一道就出 bug：① `mixin\PossessingAliveCheckMixin` 拦 `GameUtils.isPlayerAliveAndSurvivalIgnoreShitSplit` / `isPlayerEliminated*` / `isPlayerSpectatingOrCreative*`，让 `POSSESSING` / `GHOST` / `REALM` 算活着（否则胜负判定把太渊算死）；② `mixin\client\PossessingNotSpectatorClientMixin` + 客户端侧不被 `RoleNameRenderer` 当旁观者（否则附身中能看到全场身份）；③ 服务端 `UseEntityCallback` / `AttackEntityCallback` 对 `POSSESSING` 目标一律 `FAIL`（防作弊客户端直接发包）。**里世界不要跟着改旁观**，它保持 `ADVENTURE`（用户 2026-10-24 明确）。
  - **宿主被杀**：凶手是**杀手** → 太渊被迫脱离、进里世界；凶手是**其他阵营** → 替宿主挡下、转游魂。
  - **里世界**：G 主动脱离进入；隐身 **15 秒**；禁击杀/技能/道具（烟雾弹除外）；结束直接恢复，无后遗。
  - **游魂**：隐身 **25 秒**（2026-10-24 由 15 秒上调），**附身期间计时暂停**；一直不附身则 25 秒后阵亡；右键活人/尸体附身 30 秒；对视/蹲守可驱逐；**宿主阵亡 → 游魂跟着阵亡**；**非附身阵亡（含疯魔）→ 先由官方扣完护盾，仍会死才转游魂**（挂在 `AfterShieldAllowPlayerDeath*`，不预判护盾类型）；`forceKillPlayer`（会议/冻饿/处决）强制真死，不变游魂（2026-10-21 的「回游魂继续读秒」已作废，`backToWraith()` 已删）。
  - **夺舍**：30 秒未被驱逐 → 普通杀手 + **一把刀**（`changeRole(KILLER)` **不发刀**，`usurp` 里手动 add 的那一行不能删）+ 金币清零 + 继承皮肤（对局结束复原）；宿主不留尸，尸体宿主则清除尸体。
  - **能量**：附身平民/警长 +1/秒；刀杀非杀手 +50；满 300 按 **Shift+G** 开疯魔。**疯魔期间禁止附身、且不获得任何能量**（否则砍人回能 → 无限疯魔）。
  - **商店**：刀 105 / 黑灯 100 / 左轮 285 / 烟雾弹 35 / 开锁器 50。
  - **本文件与 README 里的「死亡」一律指阵亡（官方 `killPlayer` 判死），不是原版死亡。**
- 模块分布：

| 子系统 | 文件（行数，2026-10-25） |
|---|---|
| 角色声明 / 定义 | `role\TaiyuanRoles.java`（194） |
| 状态与同步 | `role\TaiyuanRoleData.java`（336） |
| 机制主体（标记/附身里世界/游魂/夺舍/清扫） | `role\TaiyuanMechanics.java`（1353） |
| 技能（含准星射线标记） | `role\TaiyuanSkills.java`（235） |
| 商店 / 出生音乐 | `role\TaiyuanShop.java`（80）、`TaiyuanSpawnMusic.java`（65） |
| 事件（死亡拦截/伤害接管/tick/右键/E 面板） | `event\TaiyuanEvents.java`（475） |
| 网络 | `network\TaiyuanPossessC2S.java`（32）、`TaiyuanDetachC2S.java`（26）、`TaiyuanFxS2C.java`（34）、`TaiyuanWatchS2C.java`（37）、`DisguiseNameS2C.java`（41）、`SkinClearS2C.java`（38） |
| 客户端 | `client\TaiyuanHud.java`（239）、`TaiyuanSkillListHud.java`（208）、`TaiyuanHeadWidget.java`（118）、`TaiyuanPossessScreen.java`（77）、`TaiyuanControlKeys.java`（107）、`TaiyuanInstincts.java`（73）、`TaiyuanWatchHud.java`（92）、`TaiyuanFxHud.java`（67）、`UsurpNameClient.java`（55）、`CameraWatchdog.java`（44）、`TaiyuanClientSupport.java`（44） |
| Mixin（太渊相关） | `mixin\TaiyuanDeathGuardMixin.java`（89）、`UntargetableWhileHeldMixin.java`（57）、`PossessingAliveCheckMixin.java`（72）、`VoiceIsolationMixin.java`（120）、`NoPickupWhilePossessingMixin.java`（28）、`client\PossessingNotSpectatorClientMixin.java`（40）、`client\SpectatorVisionWhilePossessingMixin.java`（26）、`client\MarkedHighlightMixin.java`（38）、`client\NoShopWhilePossessingMixin.java`（39）、`client\MutePsychoDroneMixin.java`（66） |
| 假名表（夺舍改名） | `role\DisguiseNames.java`（94） |
| 游魂（已独立成角色） | `role\YouhunRoles.java`（159）+ `YouhunMechanics.java`（535）+ `YouhunRoleData.java`（200） |

- 已知限制（README 尾节，5 条）：附身靠每 tick teleport 可能抖动；`USED_BANED` 是否连带屏蔽背包未实机确认；夺舍换皮未完整验证；游魂算活人的胜负判定；尸体附身 UUID 反查在大场景可能耗性能。
- **待修 bug**：暂无（2026-10-22 已按用户定稿逐条核对，实机测试中）。发现新 bug 先向小鱼要复现步骤，修完把根因写进 `README.md` 太渊小节，不留在这里。

**接手这类任务时**：先读设计文档 + `TaiyuanMechanics`，再定位 bug；**不要**在没有复现步骤时靠猜改状态机。

---

## 9. 每次新对话的开场动作

1. 读本文件（已在上下文就跳过）。
2. 认任务：角色相关 → 读 `SKILL.md` + 对应 references；实现细节 → 读 `README.md` 对应小节（§0b 注册、§1 目录、§2 加角色、§4 技能、§6 坑）。
3. 查环境：`JAVA_HOME` 是 21？`libs\` 里依赖齐？（`star_rail_express-5.0.0`、`habitrain_core-2.1.2`（2.1.0 亦可；2.0.39/2.0.26 留作回滚）、`geckolib-fabric-1.21.1-4.9.2`、`wathe-1.3.2`、`ratatouille-1.4.3-1.21.1`、`sre-lib-1.0.3`、`voicechat-api-2.6.0`）
4. 动手前说清楚要改哪些文件、为什么；大改等确认。**任务沾到死亡就先答 §4.4 那四个问题**，答不上来就别写代码。
5. 收尾：`build --no-daemon` + verify 全绿 → 复制 `dist\` → 需要时部署（游戏已退出）→ 清进程 → 如实报告「做过什么 / 验证到哪一层 / 没做什么」。

---

## 10. 版本库（git，2026-12-03 起）

- **仓库根 = 工程根**（2026-12-07 起）。`.git` 在工程根，`build.gradle`/`src`/`gradle` 与它同级；本地工作副本在团队工作区的 `mods/xiaoyu`。
- **历史**：初始提交 `bf810cb`（303 文件 / 7.0 MB）→ `4e767f1` 把原 `xiaoyu/` 子目录上移一层（纯重命名）。
- 本地身份：`pifu-dev <pifu-dev@localhost>`（与 `E:\pifu\pifu-mod` 一致，`git config` 是仓库级）。
- **跟踪**：`src`（Java + 资源 + 语言文件）、`docs`、`tools`、`README.md`、`*.gradle`、gradle wrapper、根 `AGENTS.md` / `habitrain-v2-api-facts.md` / `jiuhu-desc.txt` / `.gitignore` / `.gitattributes`、`jiuhu-model\*.py|*.json|*.txt`。
- **不跟踪**（`.gitignore` 里都有理由注释）：`libs\*.jar`（6 个依赖共 83.7 MB，**本地必须有，仓库里没有**）、`build\`、`.gradle\`、`dist\`（含 `rollback\*.bak`）、`StarRailExpress-master\`（官方源码 318 MB）、`_*` 草稿/解包（`_core39`/`_hbcore`/`_srejar`/`_ext_*`…）、`jiuhu-model\_models`（whisper 缓存 2.3 GB）/`sounds`/`preview`、日志与压缩包。
- 换行：`.gitattributes` 强制 LF，`core.autocrlf=false`（仓库级本地配置）。**别开 autocrlf**，否则 Windows 上 checkout 会把源码改成 CRLF，制造整文件假 diff。
- **提交信息**：Conventional Commits + 中文，照 `pifu-mod` 的写法——`feat(scope): 做了什么` / `fix(scope): …` / `docs(scope): …` / `chore(scope): …` / `refactor(scope): …`；一次提交一件事，body 写清「为什么」。
- 纪律：`git add -A` 前先 `git status` 扫一眼有没有大文件；不提交 jar/素材；提交前 `build --no-daemon` 全绿（§3）；远端为 `Appletrain/xiaoyu-addon`（私有，2026-12-07 起）；`E:\pifu\pifu-mod` 对应 `Appletrain/pifu-mod`（私有）。
- 副作用：`.git` 现在在工程根，DSH 的「项目根」判定落在 `mods/xiaoyu`；放技能请放工作区根或明确指定，不要再依赖 `E:\yuanma`。

### 10.1 动手前先同步上游（2026-12-07 起，硬性）

1. 本仓库（工作区 `mods/xiaoyu`）和 `E:\pifu\pifu-mod`（pifu）各跑一次 `git pull --ff-only`，确认在 `Appletrain/xiaoyu-addon`、`Appletrain/pifu-mod` 的最新 `main` 上；有本地改动先 `git status` 看清楚，**不许** `reset --hard` 抹掉。
2. 对照上游有没有新版本：
   - 主 mod：`git ls-remote https://github.com/Appletrain/StarRail-Express-Further-modifications main`，与本节的基线提交对比；
   - 官方 SRE / core：对照 `libs\` 里的 jar 与整合包/服端实际版本；官方出新 jar 先换 `libs\` 并构建通过。
3. 基线不一致时**先升级基线再写需求**：换 jar → `build --no-daemon` 全绿 → 提交 → 再动代码。

**当前基线（2026-12-16）**：SRE `5.0.0`（提交 `91248fc`）、core `2.1.2`（编译基线，提交 `3d82285`）、GeckoLib `4.9.2`；主 mod 基线提交 `3d82285`。

### 10.2 交付要推云端，但推送必须先经小鱼同意

- 流程 = `git commit` → **征求小鱼同意** → `git push origin main` → 打 tag → **再次征求同意** → `git push origin vX.Y.Z`。
- **AI Agent 不得自行执行 `git push`**（含 tag、force、跨仓库推送、往别人仓库提 PR/合并）。没有小鱼在对话里明确说「可以推 / 推送吧 / 推上去」，一律只提交到本地。
- 没推送的版本不算交付，但**什么时候推由小鱼决定**，AI 只负责把本地提交整理干净、把「待推」说清楚。
- 推送前 `build --no-daemon` 全绿（§3）；提交信息照本节格式。
- 主 mod / 官方 mod 大版本更新时，同步两个仓库后要更新 `libs\` 基线 + 本节 + `README.md` 的基线记录。
