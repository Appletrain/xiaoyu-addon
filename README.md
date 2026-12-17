# xiaoyu —— StarRailExpress 附属模组（Addon）

> 位置：`E:\yuanma\xiaoyu`　产物：`build/libs/xiaoyu-1.0.0.jar`（交付副本 `dist\xiaoyu-1.0.0.jar`）
> 依赖：源 Mod `StarRailExpress`（`starrailexpress` ~4.3.0）+ **`habitrain_core` >= 2.0.25** + wathe + fabric-api + cloth-config
> 原则：**只扩展、不修改源 Mod**，不使用 Mixin，优先走源 Mod / Core 的公开 API。

> ⚠️ **2026-10-16 变更：角色注册已从「原生 SRE」迁到「habitrain_core 角色扩展 API v2 托管」。**
> 详见 §0b。角色本身的行为、数值、文案、商店、技能**一行未改**。
>
> ⚠️ **2026-10-16 变更 2：长虹仙已「移除彩蛋角色身份」。**
> 注册类从 `EggRole` 换回 `NormalRole`，不再要求「本局开彩蛋」；
> `AddonEggGate`（彩蛋门控）已**删除**。刷新概率已对齐鬼眼杨间：**5000/10000 + 至少 8 人**。
> 详见 §0b-2。
>
> 🆕 **2026-10-16 变更 3：新增第二个角色「妖姬」（杀手阵营，`xiaoyu:yaoji`）。**
> 能力①变形（开背包点头像）+ 能力②黑雾 + 专属商店（含妖姬领域 150）。
> **本项目首次引入 Mixin**（2 个客户端 Mixin + 1 个访问器），原因与限制见 §0c。

---

## 0. 构建流程（重要：必须先构建源 Mod）

附属模组依赖的是**源 Mod 的构建产物**（源 Mod 不在任何 Maven 仓库里），所以顺序固定：

```powershell
# 1) 构建源 Mod（只需一次；源 Mod 代码更新后重跑）
$env:JAVA_HOME='E:\桌面\整合包\java21'
cd 'E:\yuanma\StarRailExpress-master'
.\gradlew.bat build                      # 产物：build\libs\star_rail_express-4.3.0.jar

# 2) 把源 Mod 产物复制进本工程 libs\
Copy-Item 'E:\yuanma\StarRailExpress-master\build\libs\star_rail_express-4.3.0.jar' 'E:\yuanma\xiaoyu\libs\' -Force

# 3) 构建附属模组
cd 'E:\yuanma\xiaoyu'
.\gradlew.bat build                      # 产物：build\libs\xiaoyu-1.0.0.jar
```

Java 21 环境：`E:\桌面\整合包\java21`（系统 PATH 里的 java 不是 21，必须显式设 `JAVA_HOME`）。
本机已缓存 Gradle 9.6.1 + fabric-loom 1.17.13 + MC 1.21.1 映射，正常无需重新下载。

`libs\` 里需要有 5 个 jar：

| jar | 作用 | 来源 |
|---|---|---|
| `star_rail_express-4.3.0.jar` | 源 Mod | 上一步 1 的产物 |
| `habitrain_core-2.0.25.jar` | **角色扩展 API v2 宿主** | 见 §0b-3（版本冲突的正确解法） |
| `wathe-1.3.2.jar` | 源 Mod 前置 | |
| `ratatouille-1.4.3-1.21.1.jar` | 源 Mod 前置 | |
| `sre-lib-1.0.3.jar` | 源 Mod 前置 | |

**部署到整合包**：只把 jar 放进 `mods\`，
**必须在游戏完全退出后再复制**（游戏运行时复制会得到损坏的 zip，启动报 `ZipException: invalid LOC header`）。
另外整合包**必须同时装 `habitrain_core >= 2.0.25`** —— 它是 `depends` 里的硬依赖，缺了会拒绝加载本模组。

---

## 0b. habitrain_core 角色扩展 API v2 接入（2026-10-16）

### 改了什么

| 项 | 迁移前 | 迁移后 |
|---|---|---|
| 角色注册 | `XiaoyuAddon.onInitialize()` 里直接 `TMMRoles.registerRole(new NormalRole(...))` | `HabitrainRoleProvider`（Fabric 入口点 `habitrain:role_extensions`）→ `registrar.add(RoleDefinition)` |
| 技能注册 | `AddonSkills.register()` 里 `RoleSkill.register(角色, 两个定义)` | 声明进 `RoleDefinition.skills(...)`，由 Core 统一注册 |
| `fabric.mod.json` | 只有 `main` / `client` 入口 | 增加 `habitrain:role_extensions` 入口 + `habitrain_core` 依赖 |
| 构建依赖 | 4 个本地 jar | 增加 `libs/habitrain_core-2.0.25.jar` |

### ⚠️ habitrain_core 2.0.25 与 vanilla_override 的冲突（2026-10-16 实测定位）

用户把 habitrain_core 升到 **2.0.25** 后**服务端起不来**，`latest.log`：

```
java.lang.NoClassDefFoundError: com/habitrain/core/api/role/ReplaceRoleDefinition
  at com.habitrain.vanillaoverride.role.catalog.CreeperRole.register(CreeperRole.java:84)
  at com.habitrain.vanillaoverride.VanillaOverrideRoles.init(VanillaOverrideRoles.java:14)
  at com.habitrain.vanillaoverride.VanillaOverrideMod.onInitialize(VanillaOverrideMod.java:26)
Failed to start the minecraft server
```

**根因：2.0.25 删除了 v1 旧 API**（`api/role/*` 下的 `ReplaceRoleDefinition` /
`ModifyRoleDefinition` / `RoleOverrideApi` / `RoleOverrideEntry` / `OverrideStatus` 等），
而 **`vanilla_override-1.0.1.jar` 仍完全基于 v1**。

实测两个版本的 API 使用面（扫描 class 常量池里的 `com/habitrain/core/api/role/**` 引用）：

| vanilla_override | v1 引用 | v2 引用 | 与 core 2.0.25 |
|---|---|---|---|
| **1.0.1**（测试服在用的） | **10 个** | **0 个** | ❌ 崩 |
| **1.1.0**（官服测试包里的） | **0 个** | **37 个** | ✅ 兼容 |

并且逐一核对：**1.1.0 引用的 37 个 v2 类型在 habitrain_core 2.0.25 里一个不缺**。

**崩的是 `vanilla_override`，不是 xiaoyu** —— 日志里 xiaoyu 两个角色都注册成功了：

```
[xiaoyu] 角色注册完成（habitrain v2 托管）: xiaoyu:changhong_xian
[xiaoyu] 妖姬注册完成（habitrain v2 托管）: xiaoyu:yaoji
Registered ADD role xiaoyu:yaoji
```

#### 正确的修法（三选一）

1. **把 `vanilla_override` 升到 1.1.0**（推荐，治本）
   文件就在官服测试包里：
   `E:\.minecraft\versions\最新测试包（bug修复，优化，新角色\automodpack\modpacks\t9.sjcmc.cn-35400\mods\vanilla_override-1.1.0.jar`
   —— 但它必须放在**服务器侧**，见下面的 AutoModpack 说明。
2. **退回 habitrain_core 2.0.23**（临时绕过）
   本模组只用 v2 公开 API，实测在 2.0.23 下也能编译并 579/579 通过
   （见本文件 git 历史里的那次尝试），所以 xiaoyu 不阻碍这个方案。
3. 把 xiaoyu 的依赖放宽到 `>=2.0.23`（仅在选方案 2 时才需要）。

#### ⚠️ 为什么本地改 mods 不起作用（AutoModpack）

本实例是 **AutoModpack 整合包**，配置
`automodpack\automodpack-client.json` 里 `"updateSelectedModpackOnLaunch": true` ——
**每次启动都会从服务器重新同步 `/mods/*.jar`**（`automodpack-server.json` 的 `syncedFiles`）。
玩家侧真正加载的 mods 在：

```
E:\.minecraft\versions\列车自动更新\automodpack\modpacks\play.simpfun.cn-20674\mods\
```

（不是 `versions\列车自动更新\mods\`，那里只有 automodpack 自身 + carpet。）

所以在本地替换 jar 只会撑过一次启动，下次会被服务器的 1.0.1 覆盖 ——
**必须由服主把 `vanilla_override-1.1.0.jar`（并确认 habitrain_core 为 2.0.25）放进服务器的
`/mods/`**，客户端下次启动自动同步即可。

### 为什么角色必须用 `roleFactory` 而不是纯声明式字段

`RoleDefinition` 的 builder 只覆盖了**一部分** SRE 字段（presentation / faction / spawn /
compatibility / visibility / inventory / economy / relations）。长虹仙依赖的这些设置在 v2 builder 里
**根本没有对应方法**：

```
setCanKillWithBowAndCrossbow / setCanAutoAddMoney / setSpecialVigilante /
setRefreshableSpecialVigilante / setServerGameTickEvent / setRoleData /
setDefaultEnableChance / getDefaultItems() / getShopEntries()
```

一手核对 `habitrain_core` 字节码 `ManagedSRERole.compile(RoleDefinition)`（2.0.23 与 2.0.25 此段一致）：

```
roleFactory != null ?
    r = roleFactory.create(def)                       // 拿到我们的 NormalRole
    if (r == null) throw IllegalStateException("RoleFactory returned null for <key>")
    if (!r.identifier().equals(def.key().location()))
        throw IllegalStateException("RoleFactory returned id <x> but definition requires <y>")
    applyCommonProfiles(r, def)                       // ★ 声明里的 profile 仍会叠加
    return r
  : return from(def)                                  // 纯声明式：造一个 ManagedSRERole
```

所以正确做法是**两边都写、值保持一致**：工厂里返回完整配置的 `NormalRole`（兜底 + 保留两个重写），
`RoleDefinition` 里声明 Core 需要的元数据（供目录 / 诊断 / 冲突分析使用）。

### 三个必须知道的坑（都已实测确认）

1. **`roleFactory` 路径下 `presentation` / `inventory` / `economy` / `relations` / `book` /
   `maxSprintTime` / `canSeeTime` 不会被应用** —— 那些只走 `from(def)` 构造器。
   工厂路径必须自己保证（本工程由 `NormalRole` 的构造参数 + 两个重写覆盖）。
   另外 `relations` 在工厂路径下会被 Core **整个丢弃**（`activeRelationLinks()` 要求
   `instanceof ManagedSRERole`），本工程未使用 relations，暂无影响。
2. **RoleData 必须由工厂调 `setRoleData`** —— Core 全程**零引用** SRE `RoleData`，
   `ManagedSRERole` 也不调 `setRoleData`。纯声明式会让 `roleDataFunc == null`，
   于是 `RoleData.getNullable(ChanghongXianRoleData.class, player)` 恒返回 `null`
   （症状：觉醒/窗口/光环全部失效）。本工程在工厂里保留 `.setRoleData(ChanghongXianRoleData::new)`。
3. **技能是「整体替换」语义** —— Core 的 `registerSkills()` 最后调用的仍是
   `RoleSkill.register(ResourceLocation, Definition...)`，而 SRE 内部是
   `UNIFIED_SKILLS.put(role, List.copyOf(skills))`。所以两个技能**必须在同一次
   `.skills(...)` 里全量传入**；若还留着一句自己的 `RoleSkill.register(...)`，
   它会在 `SERVER_STARTED` 的 `freeze()` 里被 Core 再覆盖一次。

### 注册时序（一手核对字节码）

```
Fabric 主入口点：
  xiaoyu  : XiaoyuAddon.onInitialize()          ← 注册物品 / 音效 / 实体 / 构建技能定义
  habitrain_core : HabiTrainCore.onInitialize()
      RoleExtensionRegistry.init()
      CoreLifecycleScope.run(() -> RoleExtensionApi.loadProviders())   ← ★ 回调 HabitrainRoleProvider
          registrar.add(def)  →  Core 内部 TMMRoles.registerRole(NormalRole)  ← 长虹仙此刻真正进表
      registerDeclaredSkills()                                          ← 技能在此注册
  之后（SERVER_STARTED）：freeze() —— 再跑一次 registerDeclaredSkills()，然后冻结注册
```

⚠️ 因此 **`XiaoyuAddon.onInitialize()` 结束时角色还没进表**，那里不要断言角色已注册。

### 在游戏里验收

```
/habitrain roleapi providers                              # 应看到 provider = xiaoyu
/habitrain roleapi inspect role xiaoyu:changhong_xian      # 应为 VALID
/habitrain roleapi list xiaoyu
/habitrain roleapi config status
```

配置文件：`config/habitrain_role_v2.json`（全局开关 → provider → entry 三级门控）。
本工程未单独声明 entryKey，ADD 条目以角色 id 门控。

### 关于客户端

`HabitrainRoleProvider.requiresClient()` 返回 **false**，因为长虹仙的客户端表现
（转轮时钟 HUD、绿色透视框、弓朝向切换）全部由本模组自己的 `client` 入口点实现，
**没有**使用 Core 的受管 HUD / Skin / Screen 声明。声明 true 却没有对应的
`habitrain:role_client_extensions` provider 会导致客户端一致性校验失败。

---

## 0b-2. 彩蛋身份移除（2026-10-16）

### 改了什么

| 项 | 迁移前 | 迁移后 |
|---|---|---|
| 角色基类 | `EggRole`（extends `NormalRole`，打 `"bouns"` 标记 + 覆盖 `canBeRandomed()`） | **`NormalRole`** |
| 出现条件 | **彩蛋局**（玩家数 ≥ 12 且 `random(0..100) ≤ 15`）**且** 本角色万分比摇号 | 只要本角色万分比摇号过（**与彩蛋局无关**） |
| `AddonEggGate` | 在 `GameInitializeEvent` 末尾否决，把 `ROLE_MAX` 压回 0 | **已删除**（不再需要，留着反而会把概率额外压成 0） |
| `EGG_DEFAULT_CHANCE` | 彩蛋概率常量 | 改名 `SPAWN_CHANCE_PER_TEN_THOUSAND`，**值仍是 200** |

### 为什么删掉 `AddonEggGate`

它当初的存在理由很具体：源 Mod 只有对 `EggRole` 才走「摇彩蛋局 → 摇角色」双条件
（`InitModRolesMax.java:347` / `:372` 用 `instanceof EggRole` 分流），而**这之后**
还有 `applySpecialMapRoles`（:453）和 `applySpecialVigilanteRoles`（:466）两个 pass
会把 `ROLE_MAX` 重新写回 1 —— 于是「本局不开彩蛋」的结论被覆盖，长虹仙照样每局刷。
`AddonEggGate` 就是挂在同一个事件上的**最后一票**，专门把名额压回 0。

换回 `NormalRole` 后，`autoRoleMaxCount`（:569-585，它**跳过 EggRole**）会正常处理长虹仙，
两个特殊 pass 也只是在既有名额上做门控，**不再需要否决**。

### 2026-10-26：改回官方彩蛋角色（`EggRole`）——上面那段「换回 NormalRole」作废

作者要求「用官方的注册方式，和官方同步」。对照源 Mod 的四个彩蛋角色
（`amon` / `return_traveler` / `bouns:best_vigilante` / 以及 `ModRoles` 里其余 `EggRole`）
后确认官方写法就是**直接 `new EggRole(...)`**，彩蛋门由源 Mod 自己判：

| 环节 | 源 Mod 位置 | 行为 |
|---|---|---|
| 彩蛋局门 | `InitModRolesMax.java:343-352` | 玩家数 < `minPlayerForEggRoles`（默认 12）或 `random(0..100) > chanceOfEggRoles`（默认 15）⇒ 本局不是彩蛋局 |
| 彩蛋角色摇号 | `:372` | 只有 `instanceof EggRole` 才在彩蛋局里再摇一次 `enableChance` |
| 普通角色摇号 | `:569-585` | `autoRoleMaxCount` **显式跳过 `EggRole`** |

因此长虹仙（`SPAWN_CHANCE_PER_TEN_THOUSAND = 3000`、`NEED_PLAYER_COUNT = 8`）现在的
最终概率 ≈ **15% × 30% = 4.5%**，且**必须 ≥12 人**才会出现。

⚠️ 两个必须同时成立的条件（本次踩过）：

1. **工厂必须 `new EggRole(...)`**（`AddonRoles.buildRole`），不能再是 `new NormalRole(...)`；
   否则不进彩蛋门，`enableChance` 直接当普通角色摇。
2. **`RoleDefinition` 里不许再挂 `specialMapRole(CAN_JUMP)`**（`RoleCompatibilityProfile` 与
   `SRERole#setSpecialMapRole` 两处都算）。`applySpecialMapRoles`（`:453-463`）会对特殊地图角色
   **无条件**写回 `ROLE_MAX = maxSpawn`，把彩蛋门的结论整个覆盖 —— 这正是 10-16 那轮「每局必出」的真因。

校验器已按新结论断言：字节码里 `CAN_JUMP`/`setSpecialMapRole` 必须**不存在**，
源码可执行部分必须是 `new EggRole(` 且 `EggRole` import 在场（Javadoc 里的历史说明不计）。

### 刷新：对齐「鬼眼·杨间」（2026-10-17）

作者要求「把长虹仙的概率与刷新条件改成和鬼眼杨间一样」。对照源 Mod
`ModRoles.GHOST_EYE`（ModRoles.java:838-855）的实际配置：

| 项 | 鬼眼杨间 | 长虹仙（改后） |
|---|---|---|
| `setSpecialVigilante` | `true` | `true`（本来就有） |
| `setDefaultMax` | `1` | `1`（本来就有） |
| `setDefaultEnableChance` | **`5000`** | **`5000`** ← 由 200 改 |
| `setDefaultEnableNeededPlayerCount` | **`8`** | **`8`** ← 新增 |

即 `AddonRoles.SPAWN_CHANCE_PER_TEN_THOUSAND = 5000`、
`AddonRoles.NEED_PLAYER_COUNT = 8`。

**关于「串联摇两次」**：长虹仙与鬼眼**都**是特殊警长，源 Mod 的
`applySpecialVigilanteRoles` 会用同一个 `enableChance` 再摇一次：

```
① autoRoleMaxCount      → getRoundMaxCount() 摇一次 enableChance
② applySpecialMapRoles  → 只做地图门控，对齐 maxSpawn（不摇号）
③ applySpecialVigilanteRoles
      先备份 ROLE_MAX，只把「ROLE_MAX > 0」的特殊警长收进候选并清零
      ⇒ ① 没摇中的角色根本进不来（在 ③ 里保持 0）
      再对候选摇一次同一个 enableChance（:488-489），摇中才写回 1
```

因为两者走**完全相同的算法、相同的字面值**，所以最终概率自然一致
（`0.5 × 0.5`）。这一点不需要额外归一化。

要让最终概率接近目标值 `p`，取 `enableChance ≈ 10000 × sqrt(p)`：

| 想要最终概率 | `enableChance` 取值 |
|---|---|
| 25%（当前 5000 串联） | 5000 |
| 2% | ≈ 1414 |
| 1% | 1000 |
| 必定刷新 | 10000 |
| 从不刷新 | 0 |

> ⚠️ 长虹仙**仍保留** `setSpecialMapRole(CAN_JUMP)`（只在可跳跃地图刷新），
> 而鬼眼没有地图限制。作者只要求对齐「概率 + 人数门槛」，地图这一项**有意保持原状**
> —— 「鱼跃龙门」在不能跳的地图上没有意义。

> 注：源 Mod 每局开局都会用配置文件覆盖角色默认值（`applyRoleChanceFromConfig()`，
> 因为 `SRERole.canSetSpawnInfoInConfig` 默认 true），所以**服主改配置文件即可生效**，
> 不必改代码。`AddonSpawnInfoConfig` 只在条目「完全是上一版自动写入的样子」时才自动升级
> （`7000/200 → 5000`，且 `minEnabledPlayer → 8`），不会覆盖手改值。

---

## 0c. 妖姬（新增角色，2026-10-16）

杀手阵营 / 控制型。角色 id **`xiaoyu:yaoji`**。

### 能力一览

| 能力 | 触发 | 持续 | 冷却 | 效果 |
|---|---|---|---|---|
| **① 变形** | **打开背包 → 点击玩家头像** | 20 秒 | **75 秒** | 目标随机变鸡/猪/猫/狗；禁麦 + 禁技能 + 禁物品栏；仍可被击杀；鸡形态获得缓降 |
| **② 黑雾** | 技能键（G） | 10 秒 | 100 秒 | 隐身 + 白色烟雾粒子 + 速度 I；**攻击者**在 3 格内的阵亡免疫（豁免纵火/巫毒）；**可正常反击** |
| **妖姬领域** | 商店购买（**150**） | 20 秒 | — | 18 格内好人 → 缓慢 II；自身 → 速度 I |

- 刷新：**`enableChance = -1`（不设概率门，正常被随机抽到）**、每局 1 个、不限地图、不限人数。
  （2026-10-16 依次改过 200/2% → 5000/50% → **-1**）

  **-1 的准确语义**（`SRERole#getRoundMaxCount`，SRERole.java:1382-1388）：

  ```java
  int chance = this.spawnInfo.enableChance;
  if (chance >= 0) { ...摇号... }   // chance < 0 ⇒ 整段跳过
  ```

  即负数 = **概率那一段直接不执行**，角色照常参与本局分配。⚠️ 只免掉概率门，
  **每局上限仍是 `maxSpawn = 1`**（一局最多一个妖姬），人数门槛/地图白名单也仍生效（这里都没设）。

  ⚠️ 源 Mod 另有一处 `enableChance < 0` 的特殊处理（`InitModRolesMax.java:621-627`）
  会把 `-1` 的**杀手方中立职业**强制改成 `7500`。**妖姬是杀手（killer）不是中立，不受影响。**

  ⚠️ 妖姬是**杀手**不是警长，所以 `SRERole#isSpecialVigilante()` 为 false，
  **不会进入 specialVigilante 的二次摇号**（与长虹仙不同，见 §0b-2）。
- 重复变形：因 75 秒 CD > 20 秒持续，实际不会连续使用；
  若真出现（多个妖姬），第二个妖姬会**重新随机物种 + 重置 20 秒**。

### ⚠️ 改了代码里的刷新概率却不生效？（自动迁移机制）

**坑**：源 Mod 只在配置里**没有**该条目时才写默认值
（`SpawnInfoConfig.getSpawnInfo()` 返回 null 就跳过覆盖，
见 `InitModRolesMax.applyRoleChanceFromConfig()`）。而本模组会主动补写一次条目 ——
**于是之后改代码里的默认概率永远不会生效**，因为文件里已经躺着旧值了。

妖姬的概率被改过三次（200 → 5000 → -1），前两次都撞上这堵墙。

**解法**：`AddonSpawnInfoConfig` 里有一张**自动迁移表**：

```java
AUTO_WRITTEN_CHANCE_UPGRADES = {
    xiaoyu:changhong_xian -> { 7000 -> 5000, 200 -> 5000 },   // 且 minEnabledPlayer -> 8
    xiaoyu:yaoji          -> { 200 -> 5000, 5000 -> -1 },
}
```

**只在条目仍然是那次自动写入的样子时才迁移**（`maxSpawn == 1`、
人数门槛仍是 `-1/0`、`map` 为空），所以：

- 服主**手改过**的条目（动了上限/门槛/地图）→ **绝不覆盖**；
- 只是我们自动写进去的旧值 → 自动升级到当前默认值，并打日志告知。

> 新增一次默认值变更时，在这张表里补一行即可（保留旧键，方便跨版本升级）。

#### 人数门槛的「0 vs -1」也在同一批修掉

`SRERole#getRoundMaxCount`（SRERole.java:1368-1381）对人数门槛是**同一套 >= 0 判定**：

```java
int minPlayer = spawnInfo.minEnabledPlayer;
if (minPlayer >= 0) { if (玩家数 < minPlayer) return 0; }   // -1 ⇒ 整段跳过
int maxPlayer = spawnInfo.maxEnabledPlayer;
if (maxPlayer >= 0) { if (玩家数 > maxPlayer) return 0; }
```

源 Mod 自己的默认值是 **`-1`**（"未设置"，SRERole.java:177-178），
但本模组首次补写时读的是角色的 `defaultEnableNeedPlayerCount` 字段 ——
那个字段初始是 **`0`**，于是配置里写成了 `minEnabledPlayer: 0`。

`0` 行为上等价（"至少 0 人"永远成立），但**语义上骗人**：服主会以为设了门槛。
现在两处都统一成 `-1`：

- **新条目**：直接写 `-1`，不再读那个默认字段；
- **旧条目**：`normalizePlayerCount` 只把 `0 → -1`；真正设过门槛的正数**原样保留**。

### 技能冷却必须写在技能定义里（2026-10-16 修的实际 bug）

黑雾的 100 秒冷却走 SRE 统一技能系统的
`RoleSkill.Builder.cooldownSeconds(...)`，**不要再在 `YaqiRoleData` 里另存一份**。

原因：右下角技能 HUD 的「就绪 / 冷却剩 N 秒」读的是服务端的
`SREAbilityPlayerComponent`，而它由 `ability.markSkillUsed(definition)` 写入，
取的值正是 `definition.cooldownTicks()`。原先这里写 `cooldownSeconds(1)`、把
100 秒冷却放在 `YaqiRoleData` 自己递减 —— 结果：

- 技能系统认为 **1 秒后就好** → HUD 一直显示「就绪」
- 我自己的计时还有 100 秒 → **按了没反应**

两套计时互相打架。修法：删掉 `YaqiRoleData` 里那份 `mistCooldownTicks`，
只保留技能定义里的冷却（单一数据源）。校验器现在断言
`RoleData` 里**不存在** mist 冷却字段、且交付 jar 里 `cooldownSeconds` 收到的是 100。

> **变形（能力①）的冷却仍在 `YaqiRoleData`** —— 它由「开背包点头像」触发，
> 不是按键技能，技能系统的冷却管不到它。

### ⚠️ 禁道具改成「客户端源头拦截」（2026-10-20 二次修正）

**第一版的问题**（用户实测反馈）：
- 服务端 `UseItemCallback` 返回 FAIL 时，**客户端已经把使用动作跑完并进了冷却** → 出现**空白 CD**；
- **左键攻击根本不走那条路径** → 刀照样能砍人，有时拦不到。

**现在的做法**：在客户端把动作本身取消掉 —— 新增
`mixin/client/BlockedActionMixin`（目标 `MultiPlayerGameMode`）：

```java
@Inject(method = "useItem", at = @At("HEAD"), cancellable = true)   // 右键用枪/消耗品
@Inject(method = "attack",  at = @At("HEAD"), cancellable = true)   // 左键刀
```

判定在 `client/XiaoyuActionGate`：

| 情况 | 判定来源 |
|---|---|
| 妖姬的动物形态 | `AnimalDisguiseRenderer.isAnimal(self)`（客户端同步表） |
| 太渊附身 / 游魂 / 游魂附身 | 同步下来的 `TaiyuanRoleData.getState()` |
| 太渊里世界 | 同上，但**手里是烟雾弹时放行**（`case REALM -> !isSmoke(stack)`） |

**依然保留、且刻意不拦的两条**：

| 动作 | 走的路径 | 结果 |
|---|---|---|
| 右键**方块**（开门 / 开箱） | `useItemOn` | ✅ 不在注入范围，照常可用 |
| 右键**实体**（游魂附身玩家/尸体） | `interact` | ✅ 同样不受影响 |

服务端那道 `UseItemCallback` 仍然保留（防作弊客户端），
但正常客户端**根本不会发出这些包**，所以不再有空白 CD。

> 附带修掉一个洞：里世界用 `USED_BANED + NOSTALGIST_BACKWORLD` 时，
> **准星对着方块**会放行 `keyUse` → 进而可能走到 `useItem` 开枪。
> 现在 `useItem` 在客户端被取消，这个洞也堵上了。
### 形态限制与「开门」（2026-10-20 改定）

用户要求：**动物形态不再无敌**、道具与技能都禁用，但**门要能开**；**太渊的里世界也要能开门**。

#### 官方是怎么做的（`归途旅人` / `ReturnTravelerPlayerComponent:586-592`）

归途旅人进里世界时给自己挂的是一**组**效果：

```java
INVISIBILITY           // 隐身
NOSTALGIST_BACKWORLD   // ★ 里世界标记
USED_BANED             // ★ 禁攻击 / 丢弃 / 使用道具
CHAT_BAN               // 禁聊天
VOICE_SILENCE          // 禁语音
FOOTSTEP_VANISH        // 消除脚步
BACKWORLD_OUTLINE      // 里世界轮廓
```

**关键就是 `USED_BANED` + `NOSTALGIST_BACKWORLD` 这一对**。看 `MobEffectKeyMixin`：

```java
if (player.hasEffect(USED_BANED) || ...) {
    if (this.same(options.keyUse)) {
        // ← 特例：有 NOSTALGIST_BACKWORLD 且准星对着方块 ⇒ 放行
        if (player.hasEffect(NOSTALGIST_BACKWORLD) && isLookingAtBlock(instance)) return false;
        return true;   // 其余情况连"对方块使用"一起压制
    }
}
```

所以：**禁道具 + 能开门 = `USED_BANED` + `NOSTALGIST_BACKWORLD`**，
而且 `NOSTALGIST_BACKWORLD` 还顺带给两件事：
- `InvisbleHandItem:42` → **隐藏手持物品**
- `TimeStopShader:311` → **灰白滤镜**（里世界的视觉）

**技能**方面：归途旅人**没有**禁技能（它的里世界只禁道具/聊天/语音）。
真正禁技能的是 `SKILL_BANED`（服务端 `AbilityHandler:145` + 客户端 `MobEffectKeyMixin` 的技能键压制）。

#### 本工程的取舍

| 角色/状态 | 禁技能 | 禁道具 | 开门 | 做法 |
|---|---|---|---|---|
| **太渊 · 里世界** | `SKILL_BANED` | `USED_BANED` | ✅ | **照抄归途旅人**：`USED_BANED + NOSTALGIST_BACKWORLD`，连灰白滤镜和隐藏手持都一致 |
| **太渊 · 后遗** | `SKILL_BANED` | 服务端 `UseItemCallback`（烟雾弹豁免） | ✅ | 后遗**不能**用 `USED_BANED`，否则烟雾弹也用不了 |
| **妖姬 · 动物形态** | `SKILL_BANED` | 服务端 `UseItemCallback` | ✅ | 动物形态**不加** `NOSTALGIST_BACKWORLD`（不然会套上灰白滤镜、且隐藏手持很怪） |

> ⚠️ `NOSTALGIST_BACKWORLD` 必须在**每一条退出路径**上移除
> （`restoreBody` / `endRealmLock`），否则灰白滤镜和"手持看不见"会残留。
> 已有断言守这一点（≥3 处 removeEffect）。

#### 各状态的具体限制

| 状态 | 技能 | 道具 | 开门 | 背包 |
|---|---|---|---|---|
| 妖姬的动物形态 | 禁（`SKILL_BANED`） | 禁（服务端拦） | ✅ 可 | 禁（`INVENTORY_BANED`） |
| 太渊 · 附身中 | 允许（要按 G 脱离） | 禁 | ✅ 可 | ✅ 可（要点头像切换） |
| 太渊 · 里世界 | 禁 | 禁（**烟雾弹除外**） | ✅ 可 | ✅ 可 |
| 太渊 · 里世界后遗 | 禁 | 禁（**烟雾弹除外**） | ✅ 可 | ✅ 可 |
| 太渊 · 游魂 | 禁 | 禁 | ✅ 可 | ✅ 可（要右键玩家/尸体） |

> ⚠️ 游魂也不能加 `USED_BANED`：它会压制 `keyUse`，导致右键玩家/尸体发不出
> `interact` 包，**游魂就永远附身不了**。这是同一处坑的第二种表现。

#### 动物形态：不再无敌

原先 `AllowPlayerDeath` / `AllowPlayerDeathWithKiller` 里对动物形态直接 `return false`
（任何来源都挡死）。2026-10-20 已**移除**，现在动物可以被正常击杀，
只保留「禁言 + 禁技能 + 禁道具 + 禁背包」。

### 2026-12-16：效果所有权与鸡形态缓降

- 鸡形态施加缓降，持续时间跟随 20 秒变形；变形改成其他动物、结束、阵亡或对局结束时只撤除妖姬自己登记的缓降。
- 黑雾和变形限制效果只登记本系统实际施加的效果。若玩家已有未登记的外部效果，不冒领其所有权，避免状态结束时误删药水或其他职业的效果。
- 猪、猫、狗只改变外观，不额外改变移动能力。黑雾仍显示在官方技能 HUD，75 秒变形冷却显示在背包头像读数上。
### 变形冷却的显示：头像上的灰白读条（2026-10-19）

**不要**再在聊天框里提示冷却（`message.xiaoyu.yaoji.transform_cooling` 已删除）。
冷却改由 `YaqiPlayerHeadWidget` 直接画在头像上：

| 元素 | 做法 |
|---|---|
| 灰度 | 先 `setColor(0.25f,0.25f,0.25f,0.5f)` 再画底图+头像，**画完立刻 `setColor(1,1,1,1)` 复位** |
| 读条 | 头像底边 `16×2` 的灰白条（`0xFFE8E8E8` 填充 / `0xAA000000` 底），按 `1 - cd/总CD` 从左填满 |
| 秒数 | 白色居中压在头像内，先垫一层 `0x99000000` 保证任何皮肤上都看得清 |
| tooltip | 悬停时附带「冷却 N 秒」（`hud.xiaoyu.yaoji.cooldown_short`） |

> 源 Mod 的变形者（`MorphlingPlayerWidget`）与造尸者（`BodymakerPlayerWidget`）
> 只做「灰度 + 红色秒数」，**没有读条**；这里的读条是按你的要求额外加的。

**冷却值从哪来**：`RoleData.getNullable(YaqiRoleData.class, 本地玩家)`
—— `YaqiRoleData` 通过 `writeToSyncNbt / readFromSyncNbt` **已经同步到客户端**，
所以**不需要新开网络包**。取不到时（未同步 / 非妖姬）按 `0` 处理，头像显示为就绪，
并且整段包在 `try/catch` 里 —— 画 HUD 绝不能因为同步时序而崩客户端。

服务端仍然在 `YaqiEvents` 里做权威校验（冷却没好就直接 return），
只是**不再发 chat 提示**。
### ⚠️ habitrain_core 2.0.26 改了背包/选人 UI（2026-10-20 适配）

2.0.26 新增了这些类（相对 2.0.25）：

```
com.habitrain.core.client.gui.InventoryShopLayoutAccess
com.habitrain.core.client.mixin.PlayerSelectionShopLayoutMixin
com.habitrain.core.client.mixin.RoleSelectionShopLayoutMixin
com.habitrain.core.client.gui.TicketShopStyleButton
```

**新接口（官方定位的唯一正确来源）**：

| 方法 | 含义 |
|---|---|
| `InventoryShopLayoutAccess.centerY(screen)` | 选人区基准 Y。屏幕实现该接口时取 `habitrain$inventoryCenterY()`，**展开式商店 UI 会返回面板自己的 y**；否则回退 `(height - 32) / 2` |
| `InventoryShopLayoutAccess.offset(screen)` | `centerY - (height-32)/2`，整体位移量 |
| `reserveRoleSelection(screen)` | 预留选人区 |

`PlayerSelectionShopLayoutMixin` 会按这个 offset **自动搬移官方 `PlayerPaginationHelper` 的格子**
（它 mixin 的正是 `managedPlayerWidgets` / `managedButtons`）。

**所以**：我们自己画的东西**不能再用硬编码 `(height-32)/2 + 80`**，否则展开商店时会错位。
现在统一走：

```java
int centerY = InventoryShopLayoutAccess.centerY(screen);   // 失败时回退原版算法
int gridY   = centerY + 80;
```

- 妖姬的格子由官方 helper 创建 → Core 负责搬移（我们只管提示文字的坐标）
- 太渊的头像由我们自己创建 → 直接用 `centerY + 80`

**依赖同时升级**：`libs/habitrain_core-2.0.26.jar`，`fabric.mod.json` 改为 `">=2.0.26"`。
### 提示文字的位置（头像框下方，别挡住头像）

「你可以点击头像将它变成动物」这句提示由 `InventoryPlayerGridMixin#xiaoyu$drawHint` 画。

**坑**：头像底图（`ShopEntry.Type.POISON` 精灵）比头头像本身**向四周外扩 `FRAME_PAD = 7` 像素**
（画在 `x-7, y-7`，尺寸 `30×30`），所以「头像框的下边缘」是：

```
frameBottom(y) = y + SIZE + FRAME_PAD = y + 16 + 7 = y + 23
```

早期版本用 `centerY + 108`（= 框下边缘 + 5）来定位，**紧贴框的下边框**，
而「已死亡 / 杀手同伙」那行状态文字又从 `y+20` 开始画 —— 两者挤在一起，
视觉上就像压在头像框上（用户 2026-10-19 反馈）。

**现在的算法**（`YaqiPlayerHeadWidget.frameBottom()` + 动态避让）：

| 情况 | 提示文字 y |
|---|---|
| 单页（≤8 人，无分页按钮） | `frameBottom(gridY) + 13` —— 让开状态文字（到 +12 结束） |
| 多页 | `gridY + 64` —— 官方分页按钮固定在 `gridY+40..+60`，必须让到下面 |

另外屏幕太矮时用 `Math.min(y, height - 12)` 兜底，避免画到可视区外。

> 同一批改的还有状态文字（已死亡/杀手同伙）的起点：从「头像下边缘 + 4」改成
> 「**框**下边缘 + 2」（`yOffset = FRAME_PAD + 2`），否则它也会压住框的下边框。
### 杀手阵营的「内定能力」（2026-10-20 审计）

用户要求核对源 Mod 里杀手的隐性能力，并让妖姬对齐。逐条查过源码，分两类：

#### A. 按阵营**自动生效**（不用写任何 flag）

| 能力 | 判定位置 | 妖姬是否已有 |
|---|---|---|
| **免疫关灯**（失明 + 黑暗） | `SREWorldBlackoutComponent:173`：只对 `!canUseKiller() && !isNeutralForKiller() && !canIgnoreBlackout()` 施加效果 | ✅ 自动（`canUseKiller=true`） |
| **免疫黑暗致死** | `SREGameWorldComponent:987`：`role.isKillerTeam()` 直接 `return`，不累计黑暗时间 | ✅ 自动（`isKillerTeam()` = `!isInnocent && canUseKiller`） |
| 可看到杀手同伙身份 | `canSeeTeammateKillerRole` 默认 `true`；UI 侧用 `ModRoles.isVisibleKillerTeammate()` | ✅ 自动 |
| 可做破坏任务 | `SREPlayerMinigameTaskComponent:259`：`role.isKiller() \|\| role.canUseSabotage()` | ✅ 自动 |
| 无体力条（无限冲刺） | `StaminaRenderer:79` 只画 `0 < maxSprintTime < Integer.MAX_VALUE` | ✅ 已显式设为 `Integer.MAX_VALUE` |

> ⚠️ 这两条免疫**不能自己写** `setCanIgnoreBlackout(true)` / `setDarknessImmune(true)` ——
> 那样会绕开阵营判定、让角色在非杀手身份下也免疫。校验器特意断言这两行**不存在**。

#### B. 需要**显式设置**（本次给妖姬补上）

| 能力 | flag | 说明 |
|---|---|---|
| instinct 夜视 | `setCanUseInstinctAndNightVision(true)` | 按住 instinct 键时获得夜视（`IsNightVisionMixin:79`）。源 Mod 有 **36 个职业**这么配 —— 这才是真正对付「关灯后看不见」的东西 |
| 看回合计时器 | `setCanSeeTime(true)` | `TMMRoles.KILLER` 等杀手构造时都传 `true`，由 `TimeRenderer:47` / `MurderTimeHud:100` 读取 |

> ⚠️ 这两项在**两处都要写**：v2 的 `.visibility(...)` / `.canSeeTime(...)` 声明
> **加上** `playerFactory` 里对角色对象的 `.setXxx(...)`。
> 原因是 `playerFactory` 路径**不会**应用 `canSeeTime` / `maxSprintTime` 这类字段
> （见 `ManagedSRERole.compile`），只在 profile 上声明是**不生效**的。
### 体力条规则（用户 2026-10-19 定案）

**判定只看一个字段**：`SRERole#getMaxSprintTime()`。源 Mod 的
`StaminaRenderer.java:79`：

```java
float maxStamina = staminaProvider.getMaxStamina(player);   // = role.getMaxSprintTime(player)
if (maxStamina > 0 && maxStamina < Integer.MAX_VALUE) {
    stamina = ProgressProvider.of(staminaPercent);          // ← 只有这里才会画条
}
```

所以：

| 取值 | 含义 | 体力条 |
|---|---|---|
| `Integer.MAX_VALUE` | 无限冲刺 | **不显示** |
| 有限值（如 `CIVILIAN_MAX_SPRINT_TICKS` = 10 秒） | 有冲刺上限 | **显示** |

**阵营规则**（以后写新角色按这个来）：

| 阵营 | 体力条 |
|---|---|
| 平民 | **有** |
| 警长 | **有** |
| 中立 | 有些有、有些没有（按角色设计） |
| **杀手** | **一定没有**（用 `Integer.MAX_VALUE`） |

当前实现：

| 角色 | 阵营 | `maxSprintTime` | 体力条 |
|---|---|---|---|
| 长虹仙 | 乘客/警长 | `CIVILIAN_MAX_SPRINT_TICKS`（10 秒） | **有** |
| 妖姬 | 杀手 | `Integer.MAX_VALUE` | **无**（2026-10-19 由 10 秒改为无限） |

> ⚠️ 注意「没有体力条」同时意味着**无限冲刺** —— 源 Mod 的杀手就是这样
> （`Integer.MAX_VALUE` 既是"不画条"也是"体力无限"）。两者在这个 API 里无法拆开。
### 背包头像网格：直接复用源 Mod 官方的分页助手

2026-10-16 用户两次反馈 UI 不对（先是"太下面"，后是"样子不对，用变形者那样的"）。
**最终做法是不自己画网格，而是复用官方那两个类：**

| 复用 | 作用 |
|---|---|
| `org.agmas.noellesroles.client.PlayerPaginationHelper` | 8 人/页、间距 36、锚点 `(height-32)/2 + 80`、多页时自动生成上/下页按钮 |
| 语言键 `hud.pagination.page / prev / next` | 分页文案（与变形者同一份） |
| `ShopEntry.Type.POISON.getTexture()` 精灵 30×30 | 头像底图（Morphling 同款） |
| `PlayerFaceRenderer.draw(..., 16)` | 头像本体 |
| 三层 `fillGradient` 高光 + 名字 tooltip | 悬停效果（Morphling 同款） |

mixin 必须 `implements PlayerPaginationHelper.ScreenWithChildren`
（官方助手只会通过这个接口 `addDrawableChild / removeDrawableChild / clearChildren`，
而 vanilla 这几个方法在 `Screen` 上是 `protected`）。

**头像下方文字**（用户要求"显示杀手同伙"）：

| 情况 | 显示 |
|---|---|
| 目标非存活（`getGameMode() != ADVENTURE`） | `hud.general.dead`「已死亡」暗红 |
| 目标是**杀手同伙**（`ModRoles.isVisibleKillerTeammate(role)` 为真） | `hud.general.killer_friend`「杀手同伙」金色 |
| 其他 | 不显示 |

判定沿用源 Mod 那一份（`isKillerTeam() || isKiller() || isNeutralForKiller()`），
不自己另立一套阵营判断。

> 唯一的增强：皮肤查询加了 null 兜底（`DefaultPlayerSkin`）。变形者那边不判空，
> 但皮肤未同步时 NPE 会**直接崩掉整个背包界面**，比头像显示错严重得多。

> **未做**：变形者会把"冷却剩余秒数"画在头像左下角。妖姬的变形是点头像触发、
> 不是按键技能，其冷却统一显示在技能 HUD 上，所以这里**没有**那个数字。
> 需要同款的话告诉我，按 `MorphlingPlayerWidget` 的写法加。

### 免伤怎么实现的（关键）

源 Mod 的击杀是 `GameMode.killPlayer()` → `setGameMode(SPECTATOR)`，
**完全不经过血量/伤害**（`GameMode.java:720`）。所以：

- ❌ 拦 `hurt()` / 伤害值 —— 拦不住
- ✅ 拦**阵亡本身**：`AllowPlayerDeathWithKiller.EVENT`（`GameMode.java:484`）

```
AllowPlayerDeathWithKiller.EVENT.register((victim, killer, deathReason) -> {
    // 动物形态 -> 不挡（2026-10-20 起可被正常击杀）
    // 黑雾形态 -> 只在「killer 在 3 格内」且非纵火/巫毒时挡
    // 返回 false = 取消这次阵亡
});
```

⚠️ 这个事件**只在「该玩家作为受害者」时触发**，所以妖姬自己拿刀杀**完全不受影响** ——
正是需求要的「开技能后可以用刀杀人」。

### 为什么引入了 Mixin（本工程首次）

需求是「玩家模型真的变成动物」+「在背包界面里点头像」。这两件事源 Mod 自己是这么做的：

| 需求 | 参考实现 | 为什么必须 Mixin |
|---|---|---|
| 玩家模型换动物 | 皮革噶得 `LeatherPigDisguiseRenderer` + `LeatherPigPlayerRenderMixin` | Minecraft 没有「替换实体渲染器」的公开 API，皮革噶得自己也走 Mixin |
| 背包界面插头像网格 | 变形者 `MorphlingScreenMixin` inject `LimitedInventoryScreen` | 没有「往限定背包界面追加控件」的公开 API |

**本项目实际只用了 3 个 Mixin（全部 client、全部有源 Mod 先例）**：

| Mixin | 目标 | 作用 |
|---|---|---|
| `AnimalDisguiseRenderMixin` | `PlayerRenderer.render` HEAD / cancellable | 取消人形模型，改渲染客户端假动物实体 |
| `InventoryPlayerGridMixin` | `LimitedInventoryScreen.init` + `render` | 在商店下方追加玩家头像网格 |
| `ScreenInvoker` | `Screen.addRenderableWidget` | `@Invoker` 访问器（该方法在 `Screen` 里是 `protected`，无法强转调用） |

其余全部 Mixin-free：免伤走事件、碰撞靠隐身副作用、商店靠 `getShopEntries()` 重写。
目标类名在编译期已烘成 intermediary（`class_1007` / `method_4215`），
所以**不需要 refmap**，jar 里没有 refmap 是正常的。

### ⚠️ 与源 Mod「皮革噶得」的渲染冲突（priority 就是为它设的）

**问题**：皮革噶得的猪形态是**被动**的 —— `LeatherPigPlayerComponent.serverTick()` 只看
「对局进行中 + 我的职业是 `LEATHER_PIG`」，**不看任何技能状态**：

```java
boolean shouldDisguise = gameWorld.isRunning()
        && gameWorld.isRole(sp, ModRoles.LEATHER_PIG) && ...;
```

而妖姬的变形**不改变对方职业**（只加状态与效果），所以被变形者的
`isRole(LEATHER_PIG)` 仍是 true ⇒ 皮革噶得的
`LeatherPigPlayerRenderMixin` 照样会在**同一个注入点**
（`PlayerRenderer.render` @ HEAD + `cancellable`）抢着渲染那只猪。

| Mixin | 优先级 | 行为 |
|---|---|---|
| `LeatherPigPlayerRenderMixin`（源 Mod） | 默认 **1000** | 渲染假猪并 `ci.cancel()` |
| `AnimalDisguiseRenderMixin`（本模组） | **1500** | 渲染妖姬抽到的动物并 `ci.cancel()` |

两个 `@Inject(cancellable)` 挂同一处时**谁先执行并 cancel 谁就赢**，所以要显式设
`@Mixin(value = PlayerRenderer.class, priority = 1500)` 让我们先跑 —— 否则结果取决于
Mixin 加载顺序，**时对时错**。校验器会断言这个 `priority=1500` 存在。

**行为定案**：

- 被妖姬变形的皮革噶得 → 显示**妖姬抽到的动物**（鸡/猪/猫/狗）；
- 20 秒变形结束后 → **恢复成猪**（它的被动仍在），这符合预期：妖姬只是临时盖住它；
- ⚠️ **眼高仍会被压低**：皮革噶得的 `LeatherPigEyeHeightMixin` 改的是
  `Player.getDefaultDimensions`（实体尺寸），与谁渲染无关。若抽到的是鸡/猫/狗，
  相机位置会略低于该动物的"合理高度"，但碰撞箱不变（它本来就故意保持人的碰撞箱）。
  这是**观感问题、非功能问题**。**用户 2026-10-17 明确决定暂不修** ——
  要修的话需按当前动物动态算眼高（等于再加一个 Mixin），收益不抵改动风险。
  以后若有人重提：这不是遗漏，是有意保留的已知限制。
### 客户端假实体方案（照搬皮革噶得）

每个被变形的玩家，客户端持有一只**不入世界**的假实体
（`EntityType.CHICKEN/PIG/CAT/WOLF.create(level)`），每帧复制玩家的
位置 / 朝向 / `walkAnimation`，再交给**原版实体渲染器**绘制。好处：
不注册自定义实体、动画贴图全原版、同步只需要一个「谁 + 哪种」的包。

### 角色文案（三块面板）

与长虹仙同一套结构，**中英双份**（键缺失则整个面板不渲染，`RoleIntroduceScreen` 用
`Language.has(key)` 当开关）：

| 键 | 面板 | 妖姬内容 |
|---|---|---|
| `info.screen.roleid.yaoji` | 角色介绍 | 【介绍】/【简介】/【故事背景】+ 能力与商店列表 |
| `info.screen.roleid.yaoji.simple` | 一句话简介 | 开背包点头像变形 / 化黑雾免疫近身攻击 |
| `star.settings.role.yaoji` | 设定面板 | 标题 / 姓名 / 阵营：杀手 / 介绍 / 简介 |
| `star.story.role.yaoji` | 故事面板 | 雨夜黑伞与车厢尽头的雾，末尾带（阿卡 投稿） |
| `announcement.star.role.yaoji` | 公告角色名 | 妖姬 |
| `announcement.star.goals.yaoji` | 公告目标 | 协助杀手阵营获胜 |

> 署名规则：**长虹仙**（许长生 投稿）与**妖姬**（阿卡 投稿）各自出现在
> **介绍 + 设定 + 故事**共 3 处。校验器对两个角色分别断言"恰好 3 处"。
>
> ⚠️ 编辑语言文件时**不要用 PowerShell 的 `ConvertTo-Json` 回写值** —— 它会把中文/撇号
> 转成字符串内部的 `\uXXXX` 字面量，游戏会原样显示出来。校验器有一条断言专门守这个。

### 3 格免伤的边界（易误解，务必注意）

`isMistImmune` 的判据是**反着的**，这是需求本意：

| 攻击者距离 | 结果 |
|---|---|
| **≤ 3 格** | 免伤生效（取消阵亡） |
| **> 3 格** | **妖姬照常阵亡**（例如 3 格外的枪击仍然打死她） |

判据用 `killer.distanceToSqr(victim) <= 9`，取的是**攻击者位置**（需求原话），
不是子弹/伤害发生点。豁免：纵火（`IGNITED` / `FLAMETHROWER_BURNED`）与巫毒（`VOODOO`）。

### ⚠️ 未做 / 已知限制

1. **第一人称看不到自己的动物身体**：原版 `LevelRenderer#renderLevel` 会跳过
   「相机所在实体」，皮革噶得为此额外加了 `LeatherPigSelfRenderMixin`。
   需求没明确要求，所以**没有**引入第三个渲染 Mixin。想要的话告诉我。
2. **动物"行走方式"只是手感差异**：玩家是同一套移动代码，
   「鸡蹦跳 / 猪摇摆」那种动画差异来自假实体用的**原版模型动画**，
   不是改玩家移动逻辑（那需要再动移动代码）。
3. **名字牌**：隐身是原版效果，名字牌是否隐藏取决于源 Mod 自己的名字渲染逻辑，
   需实机确认。
4. **以上全部未做游戏内验收** —— 静态/编译层通过不等于游戏行为正确。

---

## 0d. 验证（本工程唯一权威命令）

```powershell
$env:JAVA_HOME='E:\桌面\整合包\java21'   # 构建需要 JDK21
cd 'E:\yuanma\xiaoyu'
.\gradlew.bat test           # 权威命令：test -> verify（finalizer；本项目无 JUnit 测试源，验证接在 test 上）
.\gradlew.bat build          # 构建 + 验证：build -> check -> test -> verify
.\gradlew.bat verify         # 只跑验证（需要已有产物）
.\tools\hermes-verify.ps1    # 等价入口：构建 + 验证 + 写 docs\verification-status.md（含覆盖度检查）
.\tools\verify_sound_scope.ps1   # 只校「音效作用范围」这一条决定（G 键不乱改 / 觉醒技逐人全图），源码 + 字节码双查
```

`verify`（Exec 任务，`build.gradle`，已设 `upToDateWhen { false }`，**永不跳过**）调用
`tools/verify_xiaoyu_jar.ps1`，覆盖五层断言：
1. **交付物**：zip 完整性、`fabric.mod.json`（展开后）、lang/模型/贴图/音效都在 jar 内、入口接线、**新增物品不覆盖原版资源**（`assets/minecraft/**` 条目数 = 0）；
2. **字节码事实**：在 `build/devlibs/*-dev.jar`（未重映射）上 javap —— 看得到真实 MC 名字（`MobEffects.JUMP`、`BELL_RESONATE`…），重映射后的 jar 只会显示 `class_xxxx`；
3. **源码级开关值**（字节码证不了的布尔/常量）：禁枪、弓弩击杀、`CAN_JUMP`、毒箭价 75/上限 2、技能一次注册、灵矢只在 G 技能发放、弓实现 `DropRevolverWhenDead`、`setDefaultMax(1)`；日月转轮跟随光环（10 秒 / 半径 5 / 每人 5 秒 / 4 秒续期阈值，由角色 tick 钩子驱动）、灵矢爆心 = 真实命中点 `result.getLocation()`（2026-09-15 修「打到玩家不阵亡」）、5×5×5 击飞含中心、**被直接命中者按「背离长虹仙」飞出**、命中玩家兜底自主扫描（原版 PvP/队伍门可能整条吞掉 `onHitEntity`）、破暗之光（清失明/黑暗 + 夜视 5 秒）、觉醒天色演出（白天 → 10 秒后回夜晚，钟表匠式 `setDayTime`）、加强版长虹弓（600 金币，附魔 力量 III/多重射击/冲击 II，附魔走源 Mod 猎人弓的 Holder 写法）；
4. **与源 Mod 对照**：毒箭价 == 游侠价、左轮掉落链、弓朝向姿态数、源 Mod `.java` 零改动；
5. **文案完整性**：源码里所有 `xxx.yyy.zzz` 形态的翻译键必须在 `zh_cn.json` **和** `en_us.json` 同时存在；三块角色文案（介绍/设定/故事）逐条断言。

当前基线：**761/761 通过**（`docs\verification-status.md` 每次运行按真实输出重写，含"没有任何 src 文件比已验证 jar 更新"的覆盖度结论）。

> ⚠️ **已知缺口（迁移前就存在）：本工程没有生成 `build\devlibs\*-dev.jar` 的 Gradle 任务。**
> 校验器第 2 层（字节码事实）依赖这个 dev jar，而它目前是**手工/历史遗留**产物
> （时间戳停在 2026-09-24）。因此那几项断言是在**旧 dev jar** 上跑的 ——
> 它们覆盖的类自那以后未改动，所以结论仍然有效，但**新增的 `HabitrainRoleProvider`
> 不在 dev jar 里**，相关断言改用交付 jar（已重映射，足以验证「类和接口接线」这一层）。
> 要彻底修掉，需要补一个产出 named jar 的 `devJar` 任务，并把 `V_DEVJAR` 指过去。

### 标准 JUnit 报告（供任何 JUnit 感知的工具读取）

校验器会把**同一批断言**逐条写成标准 JUnit XML：

```
build\test-results\test\TEST-xiaoyu-verifier.xml     # tests="761" failures="0" errors="0"
```

失败会写成 `<failure>` 节点且退出码仍为 1（**不是**伪造绿灯）。之所以需要它：本工程没有 JUnit 测试源，
`gradlew test` 是 `NO-SOURCE`，Gradle 会让 `build\test-results` 保持空 ⇒ 只看标准报告路径的工具会判定
"没有可用的测试命令"。因此 `build.gradle` 用 **finalizer** 接线：

```groovy
tasks.named('test') { finalizedBy 'verify' }   // test -> verify（verify 最后跑，报告才不会被 test 清掉）
```

> ⚠️ 踩过的坑：写成 `dependsOn 'verify'` 时，`test` 任务执行时会**清空** `build\test-results\test`
> （即使它是 NO-SOURCE）⇒ 校验器先写的 XML 被删掉，报告路径又变空。必须让 verify 在 test **之后**跑。

> 如需单独跑校验器（跳过构建）：设置 `V_JAR`/`V_DEVJAR`/`V_JAVA21`/`V_ADDON`/`V_SRC` 后
> `powershell -ExecutionPolicy Bypass -File tools\verify_xiaoyu_jar.ps1`。
>
> ⚠️ **所有 `tools\*.ps1` 必须纯 ASCII 且可解析**——PowerShell 5.1 读无 BOM 的 UTF-8 会按 ANSI 解码，
> 中文（哪怕只在注释里、哪怕是转述你的原话）会让解析器崩。`tools\hermes-verify.ps1` 有**两项预检**：
> 非 ASCII 字节 → `exit 3`；语法错误 → `exit 4`（脚本自己解析失败时无法自报，所以预检必须在外面）。
> ⚠️ 用 `Start-Process` 调 `gradlew.bat` 时必须给 `-WorkingDirectory`，否则 gradle 会跑错工程。

---

## 1. 目录结构

```
E:\yuanma\xiaoyu\
├── build.gradle / gradle.properties / settings.gradle   # 构建配置（verify 任务在这里）
├── libs\                                                # 本地依赖（源 Mod 产物 + habitrain_core + wathe/ratatouille/sre-lib）
│   ├── star_rail_express-4.3.0.jar                      # 源 Mod 构建产物
│   ├── habitrain_core-2.0.25.jar                        # 角色扩展 API v2 宿主（运行期硬依赖）
│   └── wathe / ratatouille / sre-lib                    # 源 Mod 前置
├── dist\xiaoyu-1.0.0.jar                                # 交付副本（与 build\libs 同字节）
├── docs\verification-status.md                          # 机器可读验证记录（自动生成）
├── tools\                                               # 纯 ASCII 工具链
│   ├── verify_xiaoyu_jar.ps1              # ★ 全部断言
│   ├── hermes-verify.ps1                  # 规范入口（预检 + 构建 + 验证 + 写记录）
│   ├── gen_moon_sun_clock.ps1             # 生成转轮表盘贴图（192x192 罗马数字盘面，按参考图重画）
│   ├── preview_moon_sun_hud.ps1           # 转轮时钟 HUD 效果预览（开发辅助，不入包）
│   ├── gen_xian_arrow_texture.ps1         # 由原版箭贴图重映射出灵矢贴图
│   ├── gen_bow_orientation_variants.ps1   # 生成 4 种朝向 × 4 拉弓档 = 16 个模型
│   └── fix_bow_orientation.ps1            # 手持档 +180°（历史修复，保留可复现）
└── src\main\
    ├── java\net\xiaoyu\addon\
    │   ├── XiaoyuAddon.java               # 主入口：音效 → 实体 → 物品 → 角色 → 技能 → 事件 → spawninfo
    │   ├── client\
    │   │   ├── XiaoyuAddonClient.java     # 客户端入口：透视框 / 物品描述 / 灵矢渲染 / HUD / 计时音 / 朝向切换
    │   │   ├── XiaoyuBowOrientation.java  # ★ 弓朝向切换器（/xiaoyu bow 0-3，实时生效）
    │   │   ├── XiaoyuClientSounds.java    # 转轮计时音（客户端本地播 = 只有自己听得见）
    │   │   ├── XiaoyuHudRenderer.java     # 转轮时钟 HUD（24 格刻度环 + 青→赤变色指针，一圈 = 20 秒窗口）
    │   │   └── XiaoyuInstincts.java       # 绿色透视框（源 Mod instinct 管线）
    │   ├── entity\XianArrowEntity.java    # 灵矢投掷物（拖尾 / 命中点 3×3×3 阵亡 / 5×5×5 击飞含中心）
    │   ├── item\                          # 长虹弓（implement DropRevolverWhenDead）、灵矢、毒箭
    │   ├── role\                          # 长虹仙角色 / 双技能 / RoleData / spawninfo 补写
    │   │   ├── HabitrainRoleProvider.java # ★ habitrain:role_extensions 入口（托管注册角色）
    │   │   ├── AddonRoles.java            # ★ 角色定义（RoleDefinition + roleFactory → NormalRole）
    │   │   ├── AddonSkills.java           # 双技能定义（经 skillSpecs() 声明进 RoleDefinition）
    │   │   ├── AddonSpawnInfoConfig.java  # 补写 config/starrailexpress-spawninfo.json
    │   │   └── ChanghongXianRoleData.java # SRE RoleData（觉醒/窗口/光环，由工厂 setRoleData 保留）
    │   ├── mixin\ChanghongPoisonArrowMixin.java # 毒箭命中时转交官方阵亡链路
    │   └── event\AddonEvents.java         # 黑灯阵亡破暗之光（清失明/黑暗 + 夜视 5 秒）+ 对局结束清理
    │   └── sound\AddonSounds.java         # 4 个自定义音效事件
    └── resources\
        ├── fabric.mod.json                # 模组元数据（id=xiaoyu）
        └── assets\xiaoyu\
            ├── lang\{zh_cn,en_us}.json    # ★ 所有文案（必须中英齐全）
            ├── models\item\changhong_bow*.json   # 4 源模型 + 16 朝向变体
            ├── textures\{item,gui}\       # 弓/灵矢贴图 + 金色表盘
            ├── sounds\*.ogg               # 按下 G 的音效 / 结束钟声 / 转动音 / 射箭音（EBU R128 归一化）
            └── sounds.json
```

---

## 2. 添加一个新角色（最小步骤）

在 `AddonRoles.java` 里复制示例角色，改三处：

```java
public static final ResourceLocation MY_ROLE_ID = XiaoyuAddon.id("my_role");   // ⚠️ path 必须全局唯一
public static SRERole MY_ROLE;

MY_ROLE = TMMRoles.registerRole(new NormalRole(
        MY_ROLE_ID,
        0xFF8800,                 // 公告颜色
        true,                     // isInnocent  乘客(好人)阵营
        false,                    // canUseKiller 是否有杀手能力
        SRERole.MoodType.REAL,    // 好人 REAL / 杀手 FAKE / 中立 NONE
        Integer.MAX_VALUE,        // 冲刺时长上限（tick）
        false                     // 是否可见游戏计时
))
        .setCanSeeCoin(true)          // 看得见金币
        .setRoleData(MyRoleData::new) // 角色数据（可选）
        .setDefaultMax(1);            // 每局最大刷新数 → config\starrailexpress-spawninfo.json 的 maxSpawn
```

阵营决定胜负与自带物品：`isInnocent=true/canUseKiller=false` = 乘客(好人)；
`false/true` = 杀手（自带刀）；`false/false` = 中立。
警长(治安官)额外链式 `.setVigilanteTeam(true)`。

**文案（必须补，否则角色面板显示原始 id）**——写进 `assets/xiaoyu/lang/zh_cn.json` 和 `en_us.json`，
键名是**固定格式**，`<path>` 用角色 id 的 path：

| 键 | 用途 | 缺失后果 |
|---|---|---|
| `announcement.star.role.<path>` | 角色名 | 公告里显示原始键名 |
| `announcement.star.goals.<path>` | 目标 | 同上 |
| `info.screen.roleid.<path>` | **角色介绍**（`SRERole.getDescription()`，可 `\n` 多行） | 显示 `info.screen.role.desc.error` |
| `info.screen.roleid.<path>.simple` | 一句话简介 | — |
| `star.settings.role.<path>` | **设定面板**（`RoleIntroduceScreen.java:1485`，标题/姓名/阵营/介绍） | 整个设定页不显示 |
| `star.story.role.<path>` | **故事背景页**（`RoleIntroduceScreen.java:1461`） | 整个故事页不显示 |
| `skill.xiaoyu.<角色>.<技能>` | 技能名 | HUD/提示显示原始键名 |

> 两个 `star.*` 面板是**键存在才渲染**，所以文案既是内容也是开关。

---

## 3. 自定义商店（角色专属商品）

**重写角色的 `getShopEntries()`**，不要依赖 `ShopContent.customEntries`——
源 Mod 在 `SERVER_STARTED` 会 `customEntries.clear()` 把附属注册冲掉；
`getShopEntries()` 优先级最高（`role.getShopEntries()` → `customEntries` → 默认杀手刀），重写它才稳定。

```java
entries.add(new ShopEntry(AddonItems.poisonArrow(), 75, dev.doctor4t.wathe.util.ShopEntry.Type.WEAPON) {
    @Override public boolean onBuy(Player player) {
        return SREItemUtils.countItem(player, Items.TIPPED_ARROW) < 2
                && SREItemUtils.insertStackInFreeSlot(player, AddonItems.poisonArrow());
    }
});
```

---

## 4. 添加技能（推荐：统一技能系统 RoleSkill）

写进 `AddonSkills.java`，**在 `AddonRoles.register()` 之后调用**（技能要引用角色实例）：

```java
RoleSkill.register(AddonRoles.MY_ROLE,   // ⚠️ 一个角色只调用一次，见 §6.8
    RoleSkill.skill(XiaoyuAddon.id("my_skill"), "skill.xiaoyu.my.skill", ctx -> {
        ServerPlayer p = ctx.player();
        if (p == null || p.isSpectator()) return false;   // false = 不消耗冷却
        // ... 技能效果 ...
        return true;                                      // true = 消耗冷却
    }).shifted(false).cooldownSeconds(80).showOnHud(true).announceToSelf(true).build(),
    RoleSkill.skill(XiaoyuAddon.id("my_awaken"), "skill.xiaoyu.my.awaken", ctx -> { ... })
        .shifted(true)      // 潜行 + G，且不参与 V 键轮换
        .cooldownSeconds(80).build());
```

- 默认绑定 **G 键**；`.shifted(true)` = 潜行+G 的副技能；多个非 shifted 技能用 V/Y 键切换。
- 旁观者拦截、`SKILL_BANED` 效果拦截由统一管线自动处理，不用自己写。
- 冷却 HUD **不要自己画**（除非要做进度/资源条）。

---

## 5. 其他机制入口速查（源 Mod API）

| 想做的事 | 用这个 |
|---|---|
| 角色状态持久化（同步） | 继承 `SimpleRoleData`，`RoleData.getNullable(X.class, player)`；重要变更才 `sync()` |
| 判断/取角色 | `SREGameWorldComponent.KEY.get(world).getRole(player)` / `.isRole(player, role)` / `.isRunning()` |
| 金币 | `SREPlayerShopComponent.KEY.get(player).balance` / `.addToBalance(n)` |
| 击杀玩家 | `GameUtils.killPlayer(victim, spawnBody, killer, deathReason)`（死亡 = 变旁观，⚠️ 见 §6.1） |
| **本局阵亡时做事** | `OnPlayerDeath.EVENT` / `OnPlayerDeathWithKiller.EVENT`（**不要**用原版 `LivingEntity.die` 系事件） |
| 阵亡掉左轮 | 物品 `implements io.wifi.starrailexpress.content.item.api.SREItemProperties.DropRevolverWhenDead` |
| 复活 | `GameUtils.revivePlayer(serverPlayer, x, y, z)` |
| 给物品 | `SREItemUtils.insertStackInFreeSlot(player, stack)` |
| 事件（优先用事件，别写 Mixin） | `io.wifi.starrailexpress.event.*`：`OnPlayerDeath(WithKiller)` / `AllowPlayerDeathWithKiller` / `OnKillPlayerTriggered` / `OnRoleSkillUse` / `AllowShootRevolverDrop` … |
| 限制类状态效果 | `org.agmas.noellesroles.init.ModEffects`：`MOVE_BANED` / `USED_BANED` / `INVENTORY_BANED` / `SKILL_BANED` / `TURN_BANED` / `BLACK_MONITOR` |
| 独立胜利（中立职业） | `RoleUtils.customWinnerWin(level, WinStatus.CUSTOM, roleId.getPath(), OptionalInt.of(role.color()))` |
| 黑灯状态 | `SREWorldBlackoutComponent.KEY.get(level).isBlackoutActive()` |
| 客户端 HUD | `HudRenderCallback.EVENT` 或 `RoleHudRenderCallback.EVENT.register(roleId, ...)`，注册在 `XiaoyuAddonClient` |
| 客户端命令（推荐，免按键冲突） | `ClientCommandRegistrationCallback.EVENT` + `ClientCommandManager.literal(...)` |
| 物品模型实时切换 | `ItemProperties.register(item, id, (stack, level, entity, seed) -> 值)` + 模型 `overrides`（谓词每帧求值） |
| 每局刷新数量/概率/地图 | `setDefaultMax` / `setDefaultEnableChance` / `setDefaultEnableNeededPlayerCount` / `setDefaultSpawnMaps`；地图限定另有 `setSpecialMapRole(SpecialMapRoleMap.CAN_JUMP)` |
| 网络包 | `record XxxC2SPacket(...) implements CustomPacketPayload` + `PayloadTypeRegistry.playC2S()/playS2C().register(...)`，服务端 `ServerPlayNetworking.registerGlobalReceiver` |

---

## 6. 已踩过的坑（照做即可）

1. **源 Mod 的"死亡"不是原版死亡**：`GameMode.killPlayer()` 只做 `setGameMode(SPECTATOR)`（`GameMode.java:720`），
   没有 `setHealth(0)`/`kill()`/`die()` ⇒ **`LivingEntity.die()` 与 Fabric 的 `ServerLivingEntityEvents.AFTER_DEATH` 永不触发**。
   要在"本局阵亡"时执行逻辑，必须挂源 Mod 的 `OnPlayerDeath` / `OnPlayerDeathWithKiller`（触发器唯一：`GameMode.java:738/:740`）。
2. **角色 id 的 path 必须全局唯一**：源 Mod 同步角色时只用 `identifier().getPath()`，重名会互相顶替。
3. **不要用 Mixin**，不要改源 Mod 代码；缺事件就用现有事件绕（`docs/api.md` §10 有全部事件表）。
4. **文案禁止硬编码**，一律 `Component.translatable(key, args...)`，中英双份（缺失会显示原始键名）。
5. **注释/日志用中文，但 `tools\*.ps1` 必须纯 ASCII**（见 §0 的警告）；校验器里连转述玩家的中文原话都不行。
6. **商店必须重写 `getShopEntries()`**（见 §3），`customEntries` 会被源 Mod 清空。
7. **给杀手角色换职业后不要再手动发刀**（`changeRole` 已自带）。
8. **`RoleSkill.register(role, ...)` 是整体替换**：源 Mod 内部 `UNIFIED_SKILLS.put(role, List.copyOf(skills))`，
   分两次注册会**丢掉前一次**（症状：技能键空转、技能 HUD 里没有该技能）。一个角色只能调用一次，全量传入。
9. **模型 JSON 的元素旋转角只允许 ±45 / ±22.5 / 0 步进**，否则 MC 拒绝加载 → 物品显示紫黑棋盘（"马赛克"）。
10. **`starrailexpress-spawninfo.json` 不会自动收录新角色**：Cloth 配置已存在时只读不写，
    所以第三方角色永远不出现。本工程用 `AddonSpawnInfoConfig.ensureEntry()`（幂等，条目已存在则 **不覆盖手改值**）
    在注册时/服务器启动/客户端启动各补写一次。
11. **给角色发初始物品 ≠ 阵亡掉落**：别用初始左轮凑数，用 `DropRevolverWhenDead` 物品标记（§5），
    源 Mod 的通用死亡链 `NRDeathEvents:752-760` 会把标记物品换成掉落的左轮。
12. **PowerShell 5.1 的四个固定雷**（本工程都踩过，已写进校验器/包装脚本的断言）：
    - `[double]$obj.prop[0]` 被解析成 `([double]$obj.prop)[0]` ⇒ 必须写 `[double]($obj.prop[0])`；
    - `(($x = @(...)).Count -eq N)` 这类链式括号极易缺一个右括号 ⇒ **先取计数再断言**；
    - `@(...)` 数组拼接注意 join 的逗号位置（把 `"key": [` 和元素一起 join 会生成 `[,` = 非法 JSON）；
    - `[IO.Compression.ZipFile]` 前必须 `Add-Type -AssemblyName System.IO.Compression.FileSystem`。
13. **视觉/美术类改动不要靠推算**：模型朝向、贴图观感只能由人眼判定。做法是**把候选做成可选变体**，
    让作者在游戏里实时切（本工程的 `/xiaoyu bow 0-3` 就是为此，见 §7），而不是反复猜一个方向。
14. **`level.playSound(null, x, y, z, ...)` 不等于"全图"**：`except` 传 `null` 只是「不排除某一名玩家」，
    **传播半径仍由音量决定** —— 1.21.1 `ServerLevel#playSeededSound` 把 `SoundEvent#getRange(volume)`
    当作 `PlayerList.broadcast` 的距离，而可变距离事件的 `getRange` 在 `volume ≤ 1.0` 时恒为 **16 格**
    （只有 `volume > 1.0` 才是 `16 × volume`）。所以 volume = 1.0 时，只有声源 16 格内的玩家收得到包
    （实机症状：站在长虹仙身边的人能听见觉醒音效，远处的完全听不到）。
    要「无论在哪都听得见」，照**源 Mod 自己的全局音效写法**（`SREWorldBlackoutComponent#playBlackoutSound`
    `SREWorldBlackoutComponent.java:167-186`、`SREMonitorWorldComponent#triggerBroken` `:53-64`）：
    **逐人** `connection.send(new ClientboundSoundPacket(holder, source, player.getX(), player.getY(),
    player.getZ(), volume, pitch, seed))` —— 声源坐标写成「**接收者自己的坐标**」，收听距离恒为 0，
    没有任何距离衰减（音量照旧 1.0 即可，音源已归一化）。见 `AddonSkills#broadcastSoundGlobally`。

---

## 7. 长虹弓朝向切换器（`/xiaoyu bow`）

长虹弓有 **6 种** 180° 姿态候选。前 4 种对**全部八个视角**一起翻，后 2 种把「手持（一/三人称）」与「物品栏/地面」**分成两组各自设置**——因为作者分别指出了「物品栏」与「拿在手中（别人看到的）」两个视角的问题，而单一全局翻转无法只翻其中一个。

```powershell
# 重新生成（改了模型源文件后跑；脚本自带校验：24 个变体、角度合法、基础模型 24 条 overrides）
.\tools\gen_bow_orientation_variants.ps1
```

```mcfunction
/xiaoyu bow        # 查询当前姿态（结果记在 config\xiaoyu-client.txt）
/xiaoyu bow 0      # 全原版值（物品栏未镜像，手持=原版弓手持值）
/xiaoyu bow 1      # ← 默认：全部 Y+180（物品栏镜像=正确，手持前后面互换）
/xiaoyu bow 2      # 全部 X+180（不镜像，但上下颠倒）
/xiaoyu bow 3      # 全部 Z+180（镜像 + 上下颠倒）
/xiaoyu bow 4      # ← 默认（作者指定）：物品栏/地面镜像；**手持（一/三人称）保持原版值**（= 把手持再翻 Y 180）
/xiaoyu bow 5      # 只翻手持；物品栏保持原版值
```

- 切换**立即生效**（谓词每帧求值，不用重启、不用重载资源）。
- 基础模型已烤入姿态 1（谓词未注册时的回退显示也是对的）。
- 判断某姿态"镜像/颠倒"要用旋转矩阵算（模型 +X→世界 X 的符号 / +Y→世界 Y 的符号），不要只看某一个欧拉分量（`Rz(180)` 会同时翻 Y）。
- 三人称（别人看到的）验收：手持弓按 F5 切换镜头，或让别人看；最稳的 A/B 是**同姿势下拿原版弓对照**。

---

## 7b. 可视化调整手持姿势（`/xiaoyu bowpos`）

**用途**：作者自己要调"弓拿在手里的位置/角度/大小"。助手看不到游戏画面，所以不再猜——给一套命令，
边看边调，**实时生效**（无需重启、无需重载资源）。

```mcfunction
/xiaoyu bowpos                       # 查看当前偏移与作用视角（动作栏）
/xiaoyu bowpos target hands|first|third|gui   # 作用视角（默认 hands = 一/三人称；third = 别人看到的）
/xiaoyu bowpos add  t <x> <y> <z>    # 平移增量（模型单位：1 = 1/16 格，常用 ±1..±4）
/xiaoyu bowpos add  r <x> <y> <z>    # 旋转增量（度，常用 ±5）
/xiaoyu bowpos add  s <x> <y> <z>    # 缩放倍率增量（1.0 = 不变，常用 0.95 / 1.05）
/xiaoyu bowpos t|r|s <x> <y> <z>     # 直接设为绝对偏移
/xiaoyu bowpos reset                 # 恢复默认
/xiaoyu bowpos dump                  # 聊天栏输出一行数值 → 发给助手即可固化为出厂默认
```

- 数值持久化在 `config\xiaoyu-bow-offset.txt`（纯文本，可手改）。
- 实现：`XiaoyuBowAdjust`（模型加载期用 `modifyModelAfterBake` 把弓的已烘焙模型包进 `XiaoyuBowModel`，
  后者只改写 `getTransforms()`），**一/三人称与物品栏都走同一个方法** ⇒ 一处覆盖全部视角。
  MC 每帧都会重新读取该变换，所以改数值立即上屏。
- **固化方式**：偏移是**加在模型 JSON 的 display 数值上**的（`ItemTransform.apply` = 平移 → 四元数旋转 → 缩放，
  所以 `rotation/translation` 相加、`scale` 相乘即可等价表达）⇒ 调好后可以直接把数值加进
  `models/item/changhong_bow*.json` 的 `display` 条目，或写进 `XiaoyuBowAdjust.DEFAULT_*` 常量。

---

## 8. 本附属实现清单（长虹仙）

| 内容 | 位置 |
|---|---|
| 角色「长虹仙」（警长阵营 / 特殊警长 / 仅可跳跃地图 / 每局 1 个 / 阵亡弓→左轮） | `role\AddonRoles.java` |
| 被动【鱼跃龙门】常驻跳跃 I（对局结束必清） | `role\AddonRoles.java` |
| 技能【日月转轮】G 键 80s：按下 G 的音效（新视频背景音，**替换原版钟声**；齿轮声与结束钟声不变）+ **跟随光环 10 秒**（光环内走到哪，身边 5 格内玩家就被点亮 **5 秒**，全场可见；**阵亡/旁观即停光环并撤掉已点亮的高亮**）+ 凝唤灵矢 + 20 秒窗口 + 累计 3 次解锁 | `role\AddonSkills.java`、`role\AddonRoles.java` |
| 觉醒技【长虹贯日】潜行+G：20 格全员绿色透视 10 秒 + 3 秒速度 III（不发放灵矢）+ **全图音效**（钟声 + 信标激活 + 背景音乐，**逐人发 `ClientboundSoundPacket`**，任何距离都能听见；2026-09-17 由「16 格内可听」改定）+ 全体玩家 1 秒标题「长虹将至」+ 只给自身的破暗之光（清自身失明/黑暗各一次，自身夜视 5 秒；2026-09-15 由「全体」收窄）+ 天色演出（立刻转白天，**10 秒后回到夜晚**，写法照源 Mod 钟表匠） | `role\AddonSkills.java`、`sound\AddonSounds.java` |
| 黑灯阵亡 → 全体破暗之光（清除失明/黑暗各一次 + 夜视 5 秒；窗口内 + 关灯双条件） | `event\AddonEvents.java` |
| 仙弓灵矢：命中/落地在**真实命中点**炸开 3×3×3 阵亡（走源 Mod 击杀链路）+ 5×5×5 内活体一律向外击飞两格（含中心；**被直接命中者背离长虹仙方向**） | `entity\XianArrowEntity.java` |
| 加强版长虹弓（商店 600 金币，名字「加强版」）：同款弓 + 附魔 力量 III / 多重射击 I / 冲击 II；创造栏与商店展示都带附魔 | `item\AddonItems.java`、`role\AddonRoles.java` |
| 毒箭命中即阵亡（无阵营过滤，误杀反噬保留） | `mixin\ChanghongPoisonArrowMixin.java` |
| 长虹弓 / 仙弓灵矢 / 毒箭 / 创造栏 | `item\`、`entity\` |
| 转轮时钟 HUD（64px 罗马数字表盘：象牙盘面 / 金珠花边 / 分钟轨 / 中央暗纹 + 24 格刻度环 + 黑色叶形指针与金色轴心帽 + 青→赤变色光环，一圈 = 20 秒）+ 四音效 | `client\`、`sound\` |
| 角色文案三处（介绍 / 设定 / 故事，含署名） | `assets\xiaoyu\lang\` |

## 二点五、太渊上卿（杀手 · 附身/夺舍）

> 完整设计见 [`docs/taiyuan-shangqing-design.md`](docs/taiyuan-shangqing-design.md)。
> 角色 id：`xiaoyu:taiyuan_shangqing`；阵营：杀手；刷新 `-1`（不设概率门）；每局 1 个。

### 机制速查

| 能力 | 规格 |
|---|---|
| **标记（G）** | 身前 **2 格** + 视线朝向；最多 **3** 个；**只在目标死亡时移除**；可标记杀手同伙 |
| **标记变色** | 被标记者在杀手 instinct 里**绿 → 紫**（`CommonInstinctEvents` / `OBSERVER_HIGHLIGHT_EVENT`，纯客户端） |
| **附身（E → 点头像）** | 只显示**已标记**玩家的头像；**远距离**；附身中再点头像 = 切换宿主，**CD 15 秒** |
| **替抗** | 宿主被伤害性攻击命中 → **宿主不掉血**（护盾保留），太渊替抗并**转游魂** |
| **里世界** | 主动 G 脱离 / 强制脱离后进入，**15 秒**：隐身、不可被攻击、移动拖尾、**HUD 倒计时**；禁止击杀与技能；结束后全部恢复 |
| **里世界后遗** | 再 **25 秒**禁用刀 / 枪 / 技能（烟雾弹可用） |
| **游魂** | 受到**致死**伤害先转游魂 **15 秒**（隐身、可被击中、禁言、禁技能武器、**HUD 倒计时**）；非致死伤害不算 |
| **游魂附身** | 右键活人 / 尸体 **30 秒**；活人对视 **10 秒** / 尸体 5 格内蹲 **10 秒** 可打断（打断 = 太渊真死留尸） |
| **夺舍** | 30 秒无人打断 → 变**原版 killer**、得刀、**金币清零**、商店恢复默认、**继承宿主皮肤**（活人取 `getUUID()`；尸体取 `PlayerBodyEntity.getPlayerUuid()`，且必须在 `discard()` 之前取） |
| **能量** | 附身平民/警长每秒 **+1**；非附身刀杀好人/中立 **+50**；满 **300** 时 **Shift+G** 开疯魔（附身中与里世界中不可用） |
| **商店** | **只卖这 5 件**：刀 **105** / 黑灯 **100** / 左轮 **285** / 烟雾弹 **35** / **开锁器 50**（不再有手雷 / 短管 / 狂暴） |

### ⚠️ 关键实现决策（与源 Mod 不同之处）

**附身没有用「旁观者」模式。** 鹈鹕是把被吞的人设成 `SPECTATOR`，但那会导致：
- 旁观者按 **E 打不开背包** → "附身中点头像切换宿主"用不了；
- `SRERole` / 技能链对 `isSpectator()` 直接 return → 按 **G 主动脱离**也失效。

所以改成 **「隐身骑乘」**：保持 `ADVENTURE`，设**隐身 + 无碰撞 + 无敌**，
每 tick 把人**钉在宿主位置**（所以动不了），相机用 `ClientboundSetCameraPacket` 切到宿主
（所以看到的是宿主视角）。这样 **E / G / 背包交互全部正常**。

**对视参数照抄 `look_my_eyes`**（反编译 habitrain_core 得到的实测值）：
半径 **3 格**、双方视线点积 **> 0.8**（约 37° 锥）、每 **5 tick** 采样、不满足即清零。
原任务上限 140 tick（7 秒），这里按要求改成 **200 tick（10 秒）**。

### 文案终稿（用户 2026-10-21 修订版）

```
附身他人夺取身体——风月辨皮囊真假，破笼见神魂本真

【标记】按 G 标记身边 2 格内的玩家，最多 3 人，被标记者在你眼里是紫色。
【附身】按 E 开背包，里面只有已标记者的头像；点头像即可远距离附身。附身后可以按 G 主动进入里世界脱离；
        如果宿主被杀，凶手是杀手则你被强行脱离、进入里世界，凶手是其他阵营则由你替宿主挡下，然后进入游魂状态。
【里世界】隐身 15 秒，不能杀人、不能用技能和道具（烟雾弹除外）。
【游魂】隐身 15 秒，附身期间计时暂停；若一直没附身，15 秒后死亡。右键活人或尸体可附身 30 秒，
        期间别人与宿主对视、或在被附身的尸体旁蹲守，就能把你驱逐。
【夺舍】附身满 30 秒且未被驱逐即成功：变成普通杀手，获得一把刀，金币清零，继承宿主皮肤（对局结束自动复原）。
        宿主不会留下尸体；若宿主本身是尸体，则该尸体被清除。
【能量】附身平民或警长每秒 +1；刀杀非杀手 +50；满 300 开疯魔。
【商店】刀 105 / 黑灯 100 / 左轮 285 / 烟雾弹 35 / 开锁器 50

投稿：许长生
```

**机制核对结果：全部一致**，只有一处措辞差异需要说明 ——

| 文案 | 实现 |
|---|---|
| 「宿主**被杀**且凶手是杀手 → 你进里世界」 | 实际是「宿主**被杀手打中任何一下**就立刻进里世界」 |

这是因为你在 2026-10-21 更早的规则里明确写过
「宿主收到伤害，该伤害源是杀手，太渊进入里世界」—— 所以是**按伤害**而不是按击杀触发。
如果你要改成「必须真的打死宿主才进里世界」，一句话我就改回按死亡触发。

### ⚠️ 术语约定：「伤害」vs「原版伤害」（2026-10-22 用户明确）

| 叫法 | 来源 | 事件 |
|---|---|---|
| **「伤害 / 阵亡」** | 官方 mod 的**刀右键**（`KnifeItem.use → releaseUsing → role.onUseKnife`）、枪（`GunShootPayload`）、警棍/骨杖（`AttackEntityCallback`） | `GameUtils.killPlayer(...)` → `AllowPlayerDeathWithKiller` / `AllowPlayerDeath` |
| **「原版伤害」** | 左键近战掉血、摔伤、火、范围伤害等 MC 原生血量结算 | `ServerLivingEntityEvents.ALLOW_DAMAGE` |

**两条路都必须拦，且规则一致**：

| 状态 | 「伤害 / 阵亡」 | 「原版伤害」 |
|---|---|---|
| 里世界 | 取消死亡（免死） | 取消伤害（免伤） |
| 附身本体 / 宿主 | 非杀手 → 替抗转游魂；杀手 → 里世界 | 非杀手 → 替抗转游魂；杀手 → 里世界 + 转发给宿主 |

代码里已按这个口径加注释：
- `TaiyuanEvents` 类头有完整术语表；
- `TaiyuanMechanics#handleBodyHit` 标注为**原版伤害**分支；
- `TaiyuanEvents#handleTaiyuanDeath` 标注为**伤害/阵亡**分支。
### 护盾优先 + 疯魔禁附身（2026-10-21）

#### ① 有护盾时**先扣盾**，不立刻变游魂

问题：疯魔有护甲，但被攻击时**直接变游魂**，护盾等于白给。

原因在源 Mod 的死亡流程顺序（`GameMode.killPlayer`）：

```
472/484  AllowPlayerDeath / AllowPlayerDeathWithKiller   ← 我们的拦截挂在这里
498+     扣除 SREArmorPlayerComponent 护甲（酒保）
542+     扣除 SREPlayerPsychoComponent 护甲（疯魔）
600/612  AfterShieldAllowPlayerDeath*
```

**护盾消耗在拦截之后**。所以拦截器看到"要死"时盾还在，却抢先把他变游魂。

修法：拦截器开头先查盾，有盾就 `return null`（不处理），让官方流程把盾扣掉；
下一次真正致命（无盾）才转游魂。

```java
public static boolean hasActiveShield(ServerPlayer player) {
    SREArmorPlayerComponent.KEY.get(player).getArmor() > 0      // 酒保护甲
    || SREPlayerPsychoComponent.KEY.get(player).getArmour() > 0 // 疯魔护甲
}
```

#### ③ 里世界结束后附加 30 秒附身冷却

```java
// TaiyuanMechanics.endRealm()
data.setPossessCooldownTicks(Math.max(data.getPossessCooldownTicks(), 30 * 20));
player.displayClientMessage("里世界结束，附身冷却 30 秒", true);
```

与疯魔的 10 秒冷却**共用同一个字段**（取较大值，不会互相覆盖）。
#### ② 疯魔状态下禁止附身；疯魔结束后附加 10 秒附身冷却

```java
if (isPsycho(player)) { 提示"疯魔状态下无法附身"; return false; }        // 疯魔期间
if (data.getPossessCooldownTicks() > 0) { 提示"附身冷却中：还有 X 秒"; return false; }
```

冷却的触发靠**检测疯魔结束的那一刻**：

```java
// TaiyuanMechanics.tick
boolean psychoNow = isPsycho(player);
if (psychoNow) PSYCHO_LAST.add(uuid);
else if (PSYCHO_LAST.remove(uuid)) {           // 刚刚结束
    data.setPossessCooldownTicks(10 * 20);
    player.displayClientMessage("疯魔结束，附身冷却 10 秒", true);
}
```

冷却值存在 `TaiyuanRoleData.possessCooldownTicks`（同步键 `TyPossessCd`），
会跟着 `tick()` 递减，重连也不会丢。


```java
if (isPsycho(player)) {
    player.displayClientMessage("疯魔状态下无法附身", true);   // 行动栏
    return false;
}
```

疯魔是「亲自下场砍人」的形态，不该还能躲进别人身体。
### 商店新增开锁器（2026-10-21）

`TaiyuanShop` 第 5 项：

```java
public static final int PRICE_LOCKPICK = 50;
result.add(new ShopEntry(TMMItems.LOCKPICK.getDefaultInstance(), PRICE_LOCKPICK,
        ShopEntry.Type.TOOL));
```

源 Mod 默认杀手商店里本来就带开锁器（价格读配置，默认 80），我们之前是**显式列清单**所以把它漏了。
### 角色介绍文案（2026-10-21 重写）

对齐官方格式（`info.screen.roleid.<id>` = **玩法说明**，末行 `投稿：XXX`）：

```
附身他人夺取身体——风月辨皮囊真假，破笼见神魂本真

【标记】按 G 标记身边 2 格内的玩家，最多 3 人，被标记者在你眼里是紫色。
【附身】按 E 开背包，里面只有已标记者的头像；点头像即可远距离附身……
【替身】凶手是杀手 → 里世界；凶手是平民/警长/中立 → 替你挡下，护盾不破，变游魂。
【里世界】按 G 脱离：隐身 15 秒，不能杀人/技能/道具（烟雾弹除外）。
【游魂】隐身 15 秒（附身时暂停），右键活人/尸体附身 30 秒，对视或蹲守可驱逐。
【夺舍】30 秒成功：普通杀手、一把刀、金币清零、继承皮肤（对局结束复原）。
【能量】附身平民/警长每秒 +1；刀杀非杀手 +50；满 300 开疯魔。
【商店】刀 105 / 黑灯 100 / 左轮 285 / 烟雾弹 35 / 开锁器 50

投稿：许长生
```

- **背景介绍（卷宗·长生宗观察录）不进游戏内介绍栏**，保存在
  `docs/taiyuan-shangqing-design.md` 的附录取。
- 校验器有断言守着：介绍**必须以那句话开头**、**必须含投稿行**、**不得混入卷宗正文**。

### 变成游魂会清空背包与金币（2026-10-21）

`YouhunMechanics.becomeWraith()`：

```java
player.getInventory().clearContent();     // 背包所有物品
SREPlayerShopComponent.KEY.get(player).balance = 0;   // 金币清零
```

夺舍成功后才重新发一把刀（`TMMItems.KNIFE`），金币保持 0。
### 破解进度条（行动栏，物品栏上方）（2026-10-21）

用户问题：对视时**不知道自己有没有对上**，也不知道还要坚持几秒。

**做法**：进度**按观察者分别计数**（不是全局一个数），并给该观察者推送**行动栏**消息
（`displayClientMessage(comp, true)` = 物品栏正上方，不进聊天栏）：

```
对视中 3.5 秒 / 还需 6.5 秒        ← 附身活人时
蹲守中 3.5 秒 / 还需 6.5 秒        ← 附身尸体时
驱散中断！                        ← 一旦松开/移开视线/站起来立即提示
```

| 细节 | 实现 |
|---|---|
| 按人分开 | `Map<游魂UUID, Map<观察者UUID, 已累计tick>>`（`WATCH`） |
| 只在附身期间显示 | 只有 `HOLD` 状态才会算与推送 |
| 只对有资格的人显示 | 必须是**第三方玩家**（排除游魂与宿主本身） |
| 采样频率 | 每 5 tick（0.25 秒），与判定同频，读秒保留 1 位小数 |
| 数字格式 | `Locale.ROOT`，避免某些语言环境出现 `3,5` |

对视阈值仍是 3 格 + 双方视线点积 > 0.8 + 有视线；蹲守仍是 5 格内按住 Shift。
### 阵营细分、护盾与「屏幕大字提示」（2026-10-21 补充）

#### ① 「平民」在判定里包含谁

用户确认：**除了杀手之外的全部玩家**都算替抗方 —— 平民、警长、其它正营、**中立**、杀手中立。
判定代码是 `!role.isKiller()`，所以：

| 攻击者 | 结果 |
|---|---|
| 平民 / **警长** / 其它正营 / 中立 / 杀手中立 | 太渊替抗 → **游魂** |
| 真杀手 | 伤害作用于宿主 → **里世界** |

#### ② 挡的是「阵亡」，不是"血量"

列车不是血量玩法，而是"让玩家阵亡"。所以替抗在两处同时生效：

1. `ALLOW_DAMAGE` 返回 `false` —— 伤害根本不进入 `hurt()`，**宿主护盾不会碎**
2. `AllowPlayerDeathWithKiller` 里再拦一次 —— 防止某些击杀**绕过伤害结算**直接判死

> 有护盾的被附身者也一样：护盾保持完整，那一下转由太渊承受（太渊转游魂）。

#### ③ 屏幕大字提示（原版 title，不需要客户端 mod）

别人不知道怎么破夺舍，所以附身一开始就给**全体玩家**打标题：

```
title    : 天梁拱月 客魂夺躯
subtitle : （与被附身者对视十秒，可驱散游魂）      ← 附身活人
           （在尸体五格内蹲下十秒，可驱散游魂）    ← 附身尸体
```

实现就是三个原版包（`ClientboundSetTitleTextPacket` /
`ClientboundSetSubtitleTextPacket` / `ClientboundSetTitlesAnimationPacket`，
动画 0.5s 淡入 / 4s 停留 / 1s 淡出）。标题用原版大字、做法放副标题小字，
字号就是原版默认比例，不需要额外调整。
### 完整规则定稿（2026-10-21 用户最终版）

#### ① 附身中宿主受到伤害 → 按伤害源阵营分流

| 伤害源 | 太渊 | 宿主 |
|---|---|---|
| **杀手** | **立刻进入里世界**（不等宿主死） | 照常吃这一下 |
| **非杀手**（平民/警长/中立） | 替抗 → **进入游魂** | **不掉血** |

#### ② 游魂计时：附身期间**暂停**

```
WRAITH ──剩余 15s 读秒──┬─ 归零 ──> 阵亡
   │ 右键附身            │
   v                     │
HOLD ── 30s ──> 夺舍成功 ┘（15s 全程冻结）
   │
   └─ 宿主阵亡 ──> 回到 WRAITH，**从暂停处继续读秒**
```

- `YouhunRoleData.tick()`：`HOLD` 只推 `holdTicks`，`ticks`（存活时间）**冻结**
- 打断规则：附身活人 → 第三方与宿主对视 10 秒；附身尸体 → 别人 5 格内蹲 10 秒（死亡）

#### ③ 夺舍结果

| 宿主类型 | 结果 |
|---|---|
| 活人 | 宿主**死亡但不留尸**（`killPlayer(host, false, ...)`）、太渊变**普通杀手**、继承宿主皮肤 |
| 尸体 | 尸体 `discard()` 清除、太渊变**普通杀手**、继承尸体原主皮肤 |

#### ④ 皮肤复原：直接复用切皮者的机制

用的是源 Mod 的 `SkinSplitPersonalityComponent`（切皮者同款），而它的**复原是自动的**：

```java
// PlayerResetMixin（源 Mod）
@Inject(method = "resetPlayer", at = @At("TAIL"))
→ clearAllComponents(player)
   → SkinSplitPersonalityComponent.KEY.get(player).clear();
   → SkinSplitPersonalityComponent.KEY.get(player).sync();
```

`resetPlayer` 在**对局结束/重置**时对每个玩家调用，所以夺舍来的皮肤会在对局结束后
自动复原，不需要我们额外写清理逻辑。
### 太渊 → 游魂 的角色切换兼容复查（2026-10-21）

游魂从「状态」变成「角色」后，**旧的 `TaiyuanRoleData` 不会随职业切换消失**（RoleData 按玩家存档），
所以逐条复查了太渊的运行时逻辑，抓出并修掉 4 个问题：

| # | 问题 | 后果 | 修法 |
|---|---|---|---|
| 1 | **G 技能只判断 `data != null`** | 游魂还能用太渊的**标记 / Shift+G 大招** | 技能入口加 `isTaiyuan(game, player)` 校验 |
| 2 | 太渊 tick 里仍保留 `GHOST / GHOST_HOLD` 分支 | 旧存档/异常残留会走"游魂 15 秒"老逻辑 | 分支改成**自愈**：直接归位 `NORMAL` + 清隐身/相机 |
| 3 | 游魂 tick 没有存活检查 | 死掉的游魂仍会走到 `usurp()`（死者夺舍） | 开头判 `isPlayerAliveAndSurvival`，死了就 `clear()` |
| 4 | 回合结束/职业被换后**没有收尾** | 隐身、相机锁定、`MOVE_BANED` 残留到大堂 | 全局 `END_SERVER_TICK` 兜底：有游魂标记但不是游魂角色 ⇒ `clear()` |

另外把游魂的同步节流了（原来每个 tick 都 `data.sync()`，15 秒 = 300 个包 ⇒ 改成每 10 tick）。

#### 复查后确认「不需要改」的几处

| 检查点 | 为什么安全 |
|---|---|
| `handleTaiyuanDeath` | 开头就 `isTaiyuan(game, sp)`，游魂的死亡**不会被拦截**，不会循环变游魂 |
| 客户端头像网格 / 能量条 HUD | 用 `SREClient.isRole(TAIYUAN)` 判定**真实职业**，切走后自动不显示 |
| `onRoleLost` 清理 | 加了 `isYouhun` 提前返回，不会清掉游魂刚挂的隐身/效果 |
| 里世界免伤 | 走 `isTaiyuan` + 状态判定，游魂不受影响 |
| 替抗（宿主被打） | `POSSESSED_BY` 在 `enterGhost` 里已释放，游魂不会替宿主抗伤 |

#### 已知的取舍

- **能量会清零**：能量存在 `TaiyuanRoleData` 里，切角色后不再生效（夺舍成功本来也是金币清零）。
- **标记会丢失**：标记同样存在 `TaiyuanRoleData`，变游魂后清空 —— 变成原版杀手后需要重新标记。

如果要保留（比如"变游魂也保留已标记的 3 个人"），需要在 `becomeWraith` 时把标记搬到别处；
当前按"死亡一次就清空"处理，需要保留的话告诉我。
### 游魂升级为独立角色 `xiaoyu:youhun`（2026-10-21）

用户要求：「**把游魂做成一个角色**，满足条件时太渊切换过去」。

#### 角色定义

| 项 | 值 |
|---|---|
| id | `xiaoyu:youhun` |
| 阵营 | **杀手**（用户定案） |
| 刷新 | **永不随机生成** |
| 商店 | **空列表**（`getShopEntries()` 返回空 ⇒ 什么都买不了；不额外禁 E 键） |
| 技能 | 无（只能右键附身） |
| 体力 | 无体力条 |

#### 「不可随机生成」用的是**官方机制**，不是自己写的判断

源 Mod 里隐藏职业（如 `Diver`）的标准配法：

```java
.setCanBeRandomedByOtherRoles(false)   // ① 不进其它职业的随机池
.setHiddenForRoleRotation(true)        // ② 不在角色轮换名单里显示（RoleRotationScreen 读这个 flag）
.setDefaultMax(0)                      // ③ 刷新数量 0
```

源 Mod 的池子构建条件（`InitModRolesMax:397`）是
`enableChance >= 0 || defaultMaxCount > 0` —— 数量 0 且概率为负 ⇒ **直接不进随机池**。

#### 状态机（数据在 `YouhunRoleData`，逻辑在 `YouhunMechanics`）

```
WRAITH(15s) ──到期──> 阵亡（留尸）
   │ 右键活人 / 尸体
   v
HOLD(30s) ──对视 10s / 蹲守 10s / 宿主消失──> 阵亡
   └── 30s 无打断 ──> 夺舍：变原版杀手 + 得刀 + 金币清零 + 继承皮肤
```

#### 触发切换

| 情况 | 处理 |
|---|---|
| 太渊附身的宿主被**非杀手**玩家击杀 | 太渊替抗 → `enterGhost()` → **切成游魂角色** |
| 太渊本人受到致死伤害 | 同上 |
| 游魂 15 秒内没附身 | 阵亡 |
| 夺舍成功 | 变原版杀手 |

`TaiyuanMechanics.enterGhost()` 现在只做一件事：`YouhunMechanics.becomeWraith(player)`。
`onRoleLost()` 里加了保护 —— 否则太渊"失去职业"的清理会把游魂刚挂上的隐身/效果清掉。

#### 客户端

- 禁道具：`XiaoyuActionGate` 新增「有 `xiaoyu:taiyuan_wraith` 效果 ⇒ 禁用使用/攻击」
- 倒计时：`TaiyuanHud` 新增游魂分支（`hud.xiaoyu.youhun.wraith` / `.holding`）
### 替抗的判定是「不是杀手」，不是「是平民」（2026-10-21 修正）

用户澄清：「除了**杀手之外的正营**」—— 不只是平民，**警长和其它正营角色也算**。

所以判定基准是 `!role.isKiller()`，**不能**用 `role.isInnocent()` 之类的正向判断：

| 攻击者 | `role.isKiller()` | 结果 |
|---|---|---|
| 平民 | false | **替抗 → 游魂** |
| **警长** | false | **替抗 → 游魂** |
| 其它正营角色 | false | **替抗 → 游魂** |
| 中立 / 杀手中立 | false | **替抗 → 游魂** |
| **杀手** | true | 不替抗，宿主可能死 → **里世界** |

#### 补上一条漏判：致死事件也要替抗

原来只在 `ALLOW_DAMAGE` 里替抗。但有些击杀**绕过普通伤害结算**直接判死
（例如警长处决、巫毒类直接致死），那种情况下宿主会死、太渊却进了里世界 —— 与规则矛盾。

现在在 `AllowPlayerDeathWithKiller` 里也加了一道：

```java
if (victim 是被附身的宿主
        && killer 是玩家 && !isTrueKiller(killer)) {
    absorbForHost(taiyuan, host);   // 太渊转游魂
    return false;                   // 宿主不死
}
```

> 环境致死（`killer == null`）**不替抗** —— 摔死/烧死这类宿主会正常死亡，太渊进入里世界。
### 附身的两种"固定"机制（2026-10-21 最终）

| 状态 | 怎么"不能动" | 视角 |
|---|---|---|
| **附身活人** | **每 tick 传送到宿主**（钉在身上；保留自己的朝向） | 锁宿主 |
| **游魂附身活人** | **每 tick 传送到宿主**（同上） | 锁宿主 |
| **游魂附身尸体** | **`MOVE_BANED`**（压掉 WASD/跳跃/潜行键，不传送） | 锁尸体 |

```java
// 活人：tick 里钉住（tickPossessing / tickGhostHold）
player.teleportTo(host.serverLevel(), host.getX(), host.getY(), host.getZ(),
        player.getYRot(), player.getXRot());

// 尸体：一次性上锁移动（applyHeldBody 的 lockMovement = corpse）
player.addEffect(new MobEffectInstance(ModEffects.MOVE_BANED, ticks, 0, false, false, false));
```

为什么尸体不能用传送：尸体是 `PlayerBodyEntity`，把玩家传进尸体会和尸体碰撞/被推挤，
所以尸体固定改用 `MOVE_BANED`；活人是玩家实体，传送钉住最稳（也是你现在玩的版本的做法）。

按 G 脱离 → 传送到宿主位置（尸体情况本来就在原地）→ 里世界 15 秒。
### 脱离位置 & 移动锁的适用范围（2026-10-21 二改）

| 项 | 规则 |
|---|---|
| **按 G 脱离** | **传送到宿主所在的位置**再进入里世界（与之前版本一致）；宿主已死也照搬其坐标 |
| **禁用移动 `MOVE_BANED`** | **只在附身尸体时生效**；附身活人 / 游魂附身活人**可以自由走动** |

```java
applyHeldBody(player, host, 20 * 120, false);                            // 活人：不锁移动
applyHeldBody(player, target, GHOST_HOLD_TICKS + 20, corpse);            // 尸体：锁移动
```

`detachToRealm()` 里先取宿主、再清 `possessTarget`，然后：

```java
player.teleportTo(host.serverLevel(), host.getX(), host.getY(), host.getZ(),
        host.getYRot(), host.getXRot());
```

所以「里世界 15 秒」是从**宿主脚下**开始的，不是从你站的地方开始。
### 附身与游魂附身：完全共用同一套身体处理（2026-10-21 最终定案）

用户定案：**游魂附身就是「附身」那一套，只多一层黑色粒子。**

所以两者现在共用同一个方法 `applyHeldBody(player, target, ticks)`：

```java
player.setInvisible(true);
player.setInvulnerable(true);
player.noPhysics = true;
player.addEffect(INVISIBILITY);                  // 硬隐藏（模型不渲染）
player.addEffect(XiaoyuEffects.HIDDEN);          // 连杀手同伙也看不见（自己的标记效果）
player.addEffect(MOVE_BANED);                    // 锁移动键（原地不能动，G 仍可脱离）
player.connection.send(ClientboundSetCameraPacket(target));   // 相机锁到目标
```

| | 附身活人 | 游魂附身活人 | 游魂附身尸体 |
|---|---|---|---|
| 身体处理 | `applyHeldBody` | `applyHeldBody` | `applyHeldBody` |
| 相机 | 宿主 | 宿主 | **尸体** |
| 黑色粒子 | — | 宿主 4 粒/5tick | 尸体 **12 粒/5tick** |

**没有旁观、没有传送**：
- 旁观会被源 Mod 当阵亡（会让"游魂算活着"失效）；
- 不传送 ⇒ 夺舍成功后你就在**那一刻所在的位置**直接切职业，尸体 `discard()`（相当于顶替那具尸体）。
### 游魂附身 & 附身：改用 `MOVE_BANED`，不传送、不旁观（2026-10-21 最终）

用户指出的两个关键点（都对）：

1. **不能旁观** —— 源 Mod 的存活判定/胜负结算把 `SPECTATOR` 当**阵亡**，
   用了会让"游魂算活着"直接失效；
2. **不需要传送机制** —— 夺舍成功后就是"你**夺舍那一刻站的位置**"直接切职业。

**最终做法**：

| 状态 | 隐身 | 不能移动 | 视角 | 传送 | 游戏模式 |
|---|---|---|---|---|---|
| 附身活人 | ✅ | **`MOVE_BANED`** | 锁宿主 | ❌ 不传送 | ADVENTURE |
| 游魂附身活人 | ✅ | **`MOVE_BANED`** | 锁宿主 | ❌ 不传送 | ADVENTURE |
| 游魂附身尸体 | ✅ | **`MOVE_BANED`** | 锁尸体 | ❌ 不传送 | ADVENTURE |

`MOVE_BANED` 是源 Mod 现成的效果，客户端 `MobEffectKeyMixin` 会压掉
WASD / 跳跃 / 潜行键 —— 所以"站在原地不能动"，但**按 G 脱离仍然有效**
（G 走的是技能键，不在被压制的列表里）。

退出时 `restoreBody()` 统一 `removeEffect(MOVE_BANED)` + 相机切回自己。

**夺舍位置**：不传送 ⇒ 你就是**夺舍成功那一刻所在的位置**。
尸体附身成功后尸体 `discard()`，相当于"你在原地顶替了那具尸体"。
### 游魂附身改成「鹈鹕原理」（2026-10-21）

用户要求：游魂附身活人/尸体时**不能移动、隐身、视角锁定**，跟鹈鹕吞人的原理一致。

| 附身对象 | 太渊自己的状态 | 视角 | 粒子 | 成功时 |
|---|---|---|---|---|
| **活人** | **旁观模式** + 隐身 + 传送到宿主处 | `ClientboundSetCameraPacket(host)` | 宿主身上黑色粒子（4/5tick） | 宿主死亡（留尸） |
| **尸体** | **旁观模式** + 隐身 + 传送到尸体处 | `ClientboundSetCameraPacket(corpse)` | 尸体黑色粒子（12/5tick，更浓） | 尸体被**收走**（`discard()`） |

**"原地切换职业"**：附身开始时会记录你当时站的位置（`GHOST_ORIGIN`），
夺舍成功 / 真死亡前会先 `restoreOrigin()` 把你**搬回原地**，
所以你不会出现在宿主或尸体旁边 —— 变职业、留尸都在你原来的位置。

- 旁观模式在 `restoreBody()` 里统一恢复成 `ADVENTURE`（所有退出路径都会经过）
- 粒子只在 `GHOST_HOLD` 状态里发，所以**夺舍成功/失败后自动消失**
- 相机每 40 tick 重发一次，防切维度/重连丢失
### ⚠️ 附身替抗：按攻击者阵营区分（2026-10-21 定案）

**之前的问题（自相矛盾）**：无论谁打宿主，太渊都替抗 → 但用户实测「宿主被杀手打死 →
太渊却进了里世界」，等于既没替抗、又走了错误分支。

**现在的规则**（`TaiyuanEvents` 的 `ALLOW_DAMAGE`）：

| 攻击者阵营 | 宿主 | 太渊 |
|---|---|---|
| **真正的杀手**（`role.isKiller()`） | **正常吃伤害，可能死亡** | 宿主死后 → **里世界** |
| **平民 / 中立**（含杀手中立、中立阵营） | **不掉血**（被替抗） | → **游魂** |
| 非玩家伤害（摔伤/火/怪） | 正常结算 | 不替抗 |

判定用的是**严格**的 `role.isKiller()`：

```java
// SRERole#isKiller()
return !isInnocent && !isNeutrals && !isNeutralForKiller && canUseKiller;
```

所以**中立阵营、杀手中立都不算"杀手"** —— 他们打宿主时太渊照样替抗（符合"平民或者中立"的要求）。

攻击者解析也更严谨了：远程武器（箭/子弹）的 `source.getEntity()` 是**弹射物**，
真正的人要用 `Projectile#getOwner()` 取，否则枪击会被误判成"非玩家伤害"而不替抗。
### ⚠️ 附身时「被看到」的原因与修法（2026-10-20）

**现象**：太渊附身/里世界/游魂时，仍然会被看见。

**根因**：源 Mod 在 `Entity#isInvisibleTo` 的 HEAD 处重写了规则
（`EntityMixinForInvisible`）：

```java
if (viewer 不是旁观者) {
    if (viewee 与 viewer 都是杀手阵营 && viewer 能看杀手同伙) {
        return false;      // ← 同伙看得见"隐身"的杀手（这是它给其它职业的设计）
    }
    return true;
}
```

所以**杀手同伙**能看见附身中的太渊（名字 + 轮廓）。只调 `setInvisible(true)` 挡不住。

**修法（两层）**：

1. 附身 / 里世界 / 游魂时挂 **`MobEffects.INVISIBILITY`** —— 走
   `InvisiblePlayer#shouldRender` 的"硬隐藏"分支（它优先看效果，直接不渲染模型）。
2. 再挂一个**自己的状态标记效果** `xiaoyu:taiyuan_hidden`（`XiaoyuEffects.HIDDEN`，
   纯标记、无任何 tick 逻辑），并用**优先级 1500** 的客户端 Mixin
   `ForceHiddenMixin` 覆盖 `isInvisibleTo`：

```java
@Mixin(value = Entity.class, priority = 1500)   // 源 Mod 是默认 1000
@Inject(method = "isInvisibleTo", at = @At("HEAD"), cancellable = true)
```

为什么必须自己造一个效果：**别的客户端拿不到对方的 RoleData**，只有同步过的
**药水效果**能用来判断"这个人是不是正处于我要隐藏的状态"。

为什么不用"隐藏所有隐身玩家"这种粗暴做法：会连带改掉**其它职业**的行为
（例如妖姬黑雾的同伙可见性）。标记效果只作用于挂了它的玩家。

> 每 40 tick 会检查并续一次这两个效果，防止切维度/重连后被清掉。
### 2026-10-20 第二轮调整

| 项 | 旧 | 新 |
|---|---|---|
| 刀杀能量 | 30 | **50** |
| 里世界时长 | 25 秒 | **15 秒** |
| 里世界结束后 | 25 秒禁用刀枪技能 | **立刻全部恢复** |
| 商店 | 默认杀手商店改价 | **只卖 4 件**（刀 105 / 黑灯 100 / 左轮 285 / 烟雾弹 35） |
| HUD | 只有能量条 | 能量条 + **里世界 / 游魂倒计时**（`hud.xiaoyu.taiyuan.countdown`） |

#### 修掉一个对视判定的逻辑错误

需求原文：「**被游魂附生玩家**和**别的玩家**对视十秒则会死亡」。

但我第一版写成了 **游魂 ↔ 宿主** 对视 —— 而**游魂是隐身的**，宿主根本看不见他，
等于**永远触发不了**。现在改成正确的：

```
宿主 ↔ 距离 3 格内的任意第三方玩家（双方视线点积 > 0.8）
   → 每 5 tick 采样，累计 200 tick（10 秒）
   → 游魂真死并留尸
```

#### 附身尸体：相机切到尸体实体

用户 2026-10-20 定案：**附身尸体时相机切到尸体实体上**（从尸体视角看）。

```java
// startGhostHold(...)
if (corpse) {
    player.connection.send(new ClientboundSetCameraPacket(target));   // target = PlayerBodyEntity
}
```

- 与活人宿主不同：活人是"隐身骑乘"，相机跟着宿主；尸体直接把相机挂到尸体实体
- `tickGhostHold` 里每 **40 tick 重发一次**相机包，防止切维度/重连后掉回自身视角
- 退出时由 `restoreBody()` 统一 `ClientboundSetCameraPacket(player)`，不会漏
- 整段包在 `try/catch` 里 —— 万一尸体实体不能当相机，立刻回退到自身视角并只记日志
#### 性能：附身目标改为缓存

`resolveEntity()` 在找不到玩家时会**扫描所有维度的全部实体**，而 `tickGhostHold`
原本**每 tick** 都调它 —— 尸体附身 30 秒 = 600 次全维度扫描，大场景会掉帧。
现在：开始附身时缓存实体，之后**每 20 tick** 才重新解析一次。
### ⚠️ 修掉一个死循环：游魂反复被巫毒判死（2026-10-20）

**现象**：附身中被人刀 → 进游魂 → 每 15 秒"被巫毒死亡"却又活下来，永远出不来。

**根因**（`realDeath` 的执行顺序）：

```java
cleanup(player, data);
data.setState(State.NORMAL, 0);        // ← 先把状态清零
data.sync();
GameUtils.killPlayer(player, true, killer, VOODOO);   // ← 它**同步**触发死亡事件
```

`killPlayer` 内部会调用 `AllowPlayerDeathWithKiller`。此时状态已是 `NORMAL`，
死亡拦截把它当成"**首次致死**" → 又调 `enterGhost` 取消死亡 → 15 秒后再 `realDeath`
→ **无限循环**。

**修法**：加一个瞬态标记 `REAL_DEATH`：

```java
UUID id = player.getUUID();
REAL_DEATH.add(id);
try {
    GameUtils.killPlayer(player, true, killer, VOODOO);
} finally {
    REAL_DEATH.remove(id);
}
```

死亡拦截器开头先看 `TaiyuanMechanics.isReallyDying(sp)`，是就**直接放行**。
（`killPlayer` 是同步调用，`finally` 里移除是安全的。）

### 里世界结束：直接恢复（无后遗症）

用户 2026-10-20 改定「**里世界结束后可以使用刀枪**」，所以 `endRealm()` 不再进入
`REALM_LOCK`，而是把隐身 / `SKILL_BANED` / `USED_BANED` / `NOSTALGIST_BACKWORLD`
**一次性全部清掉**，直接回 `NORMAL`。

`REALM_LOCK` 状态与 tick 分支仍保留（以后想加后遗症，把 `endRealm` 改回
`setState(REALM_LOCK, ...)` 即可）。
### 夺舍的皮肤继承（2026-10-20 补上）

夺舍成功后，太渊会用源 Mod 的**切皮者同款**机制换脸：

```java
var skin = SkinSplitPersonalityComponent.KEY.get(player);
skin.setSkinToAppearAs(skinFrom);   // skinFrom = 宿主的 UUID
skin.sync();                        // 必须 sync，否则客户端看不到
```

`skinFrom` 的取法：

| 宿主类型 | 取自 | 注意 |
|---|---|---|
| 活人 | `host.getUUID()` | 杀掉宿主之前取 |
| **尸体** | `PlayerBodyEntity.getPlayerUuid()` | ⚠️ **必须在 `target.discard()` 之前取** —— 尸体删掉后就拿不到原主 UUID 了 |

取不到（实体已消失 / 源 Mod 没这个组件）时**只记日志、不中断夺舍** ——
职业切换、给刀、清金币照常完成，因为换皮失败不该毁掉整次夺舍。

校验器有三条断言守着：`setSkinToAppearAs` 存在、尸体用 `getPlayerUuid()`、
且 `getPlayerUuid()` 在 `discard()` **之前**（用 `(?s).{0,2000}?` 的距离断言）。
### 已知限制 / 待实机验证

1. **附身时宿主视角、自己的行动被钉住** —— 依赖每 tick teleport，网络延迟下可能有轻微抖动。
2. **`USED_BANED` 是否会连带屏蔽背包** 未实机确认（若会，需要改用更细的拦截）。
3. **夺舍换皮**复用了 `setSkinToAppearAs` 思路，但未做完整皮肤同步验证。
4. **游魂算活着**：不调用 `killPlayer`，所以胜负判定仍把他算活人（符合"只剩游魂 = 杀手胜"）。
5. 尸体附身用 `UUID` 反查实体，跨维度时有兜底扫描，**大场景下可能有性能开销**（仅 30 秒窗口内触发）。

---

### ⚠️ 规则定稿 v2026-10-22（覆盖此前所有冲突记录，以此为准）

用户 2026-10-22 给出最终版规则。逐条核对结论：**代码基本已符合，只有一处提示文案写错、四处旧记录必须作废**。

| 项目 | 最新定稿 | 旧记录（**已作废**） |
|---|---|---|
| 附身固定方式 | **每 tick 传送（TP）** —— 用户原话「应该是要 tp 的」 | L1593「改用 MOVE_BANED、不传送」 |
| 宿主阵亡 | **游魂跟着阵亡**（游戏内角色介绍同款） | L1385「回游魂、从暂停处继续读秒」（`backToWraith()` 已删除） |
| 里世界时长 | **15 秒** | 设计文档 §2.4 的 25 秒（`message.*.realm_start` 文案已改） |
| 夺舍给刀 | 普通杀手 + **一把刀**；`changeRole(KILLER)` **不发刀**（`getDefaultItems()` 为空、`INITIAL_ITEMS_MAP` 无 KILLER 条目），所以 `usurp` 里手动 add 那行**必须保留** | §6.7「换职业后不要再手动发刀」只适用于有 `getDefaultItems()` 的 mod 职业，**不适用于原版 `TMMRoles.KILLER`** |
| 夺舍后宿主 | 不留尸（`killPlayer(host, false, …)`）；尸体宿主则 `discard()` | L1623「宿主死亡（留尸）」 |
| 术语 | 本文件所有「死亡」= **阵亡**（官方 `killPlayer` 判死），**不是原版死亡** | — |

**2026-10-22 逐条核对（已实现，无需改）**：标记（G / 2 格 / 3 人 / 紫色）、附身（E 头像 / 远距离）、宿主被杀按凶手阵营分流（杀手→里世界、其他→替抗转游魂）、里世界 15s 禁杀禁技禁道具（烟雾弹豁免）、游魂 15s（附身暂停）/右键附身 30s/对视·蹲守驱逐、夺舍（普通杀手/一把刀/金币清零/继承皮肤）、**Shift+G 疯魔**（300 能量、附身与里世界禁用）、能量（附身平民警长 +1/s、刀杀非杀手 +50）、商店五项。

---

### 护盾与游魂的判定顺序（2026-10-22 重构，修「盾没碎就变游魂」）

**旧实现的三个问题**（就是「打完太渊、盾还在却直接变游魂」那一版的根因）：

| 旧实现 | 后果 |
|---|---|
| 在 `AllowPlayerDeath*` 里自己判 `hasActiveShield` | 只认普通护盾 + 疯魔护甲，**漏了弱效护盾**（`SREWeakArmorPlayerComponent`）⇒ 带弱盾时判定「没盾」，盾没扣就先转游魂 |
| 同上；而官方普通护盾**只在 killer 是玩家时才扣** | killer 为空的致死「放行」后，盾不会被扣，人却真死 |
| `AllowPlayerDeath`（无 killer）里也调太渊判定 | 附身中的太渊被杀手打死时，先走这个回调且 killer=null ⇒ 误判成「替抗」转游魂，而应进里世界 |

**官方 `GameMode.killPlayer` 的真实顺序**（`GameMode.java`）：

```
AllowPlayerDeath(472) → AllowPlayerDeathWithKiller(484)
  → 扣普通护盾(496-526) / 弱效护盾(528-554) / 疯魔护甲(556-586)
    → AfterShieldAllowPlayerDeath(600) → AfterShieldAllowPlayerDeathWithKiller(612)
      → 真死
```

**现在的结构**：

- ① `AllowPlayerDeathWithKiller`：只处理 **宿主被杀 / 游魂附身免死 / 附身中本体 / 里世界免疫**（这些必须在扣盾前判）；
- ② `AllowPlayerDeath`：只处理游魂附身免死，**不再碰太渊**（它没有 killer）；
- 常态 / 后遗：直接 `return true`，**不预判护盾**；
- ⑦ `AfterShieldAllowPlayerDeath` + `AfterShieldAllowPlayerDeathWithKiller`（两个都注册，第二次因职业已切成游魂而自动空转）：到这里还死 ⇒ `enterGhost()` 并取消。

**结果**：

- 有盾 → 官方扣盾后 `return`，⑦ **根本不会触发** ⇒ 物理上不可能「盾没碎就变游魂」；
- 盾碎完仍会死 → ⑦ 才转游魂（即「第一刀碎盾、第二刀化魂」）；
- 以后新增任何护盾类型都自动兼容，我们不用改。

**例外（官方语义，别硬改）**：`GameUtils.forceKillPlayer`（会议、冻死/饿死/渴死、处决、掉线、滚石等）会强制 `canDeath = canDeath || forceDeath`，事件返回 false 也拦不住 ⇒ 这些死法太渊**真死**，不转游魂。

### 太渊 HUD（2026-10-22 重做）

```
        里世界 · 剩余 12 秒              ← 状态行（仅非 NORMAL；满能量时换成「Shift+G 疯魔就绪」）
   ▓▓▓▓▓▓▓▓░░░░░░░░░░  120/300          ← 能量条：132×8，5 段刻度，满 300 描边转亮紫
   ▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔                  ← 计时条：仅带时长的状态（里世界 15s）
```

- **位置**：屏幕底部**居中**（快捷栏正上方，`height - 58`）。原来是右下角，会和源 Mod 的统一技能 HUD（G 技能图标/冷却）抢位置。
- **能量条**：`hud.xiaoyu.taiyuan.energy` 数值画在条右侧；满 300 时条与边框都变 `0xFFC79BFF`，状态行显示 `hud.xiaoyu.taiyuan.ult_ready`。
- **状态行**：附身中会额外带「切换 N 秒」（`hud.xiaoyu.taiyuan.switch_cd_short`）；里世界画 3px 计时条。
- **读秒平滑**：服务端每 10 tick 才同步一次，HUD 按 50ms/tick 本地插值（新同步值到达即重置基准），避免「一秒跳一格」。
- **游魂**（独立角色）：同一张卡，条按剩余时间收缩（`hud.xiaoyu.youhun.wraith` / `.holding`）。
- **背包头像**：冷却中在头像正中叠 `hud.xiaoyu.taiyuan.cd_seconds`（0.7 倍字号），不再出现「点了没反应」。

### 破解进度 HUD（对视 / 蹲守，2026-10-22）

以前进度是 `displayClientMessage(…, true)` 打在**行动栏**（物品栏上方）：「对视中 3.4 秒 / 还需 6.6 秒」，
一秒刷 4 次、位置又在视线下方，观察者很难判断到底算不算对视中。现在改成**准星下方的进度条**：

```
                对视 4.2 / 10.0 秒
           ▓▓▓▓▓▓▓▓▓▓▓░░░░░░░░░░
```

- 数据通路：服务端每 5 tick 采样一次 → `TaiyuanWatchS2C(kind, ticks, total)`（S2C）→ 客户端 `TaiyuanWatchHud`。
  `kind = EYE(0) / CROUCH(1)`，`ticks = 0` 表示立即清空（中断/达成时发）。
- 位置：屏幕宽居中、高度 58%（准星下方），宽 132 / 高 5；对视青色 `0xFF66D9E8`，蹲守琥珀色 `0xFFE0A84B`。
- 平滑：两包之间按 50ms/tick 本地插值；超过 **900ms** 没收到新包自动隐藏（防断线/切维度残留）。
- **被附身的宿主也会收到**「对视进度」（取所有观察者里的最大值）—— 以前只有观察者能看到，宿主完全不知道自己正在被破解。
- 「驱散中断！」仍走行动栏一次性提示（`message.xiaoyu.youhun.watch_broken`），不占进度条。

### 标记计数 & 替抗闪光（2026-10-22）

- **标记计数**：能量条左侧三个 4×4 小方块，亮紫 = 已标记，暗紫 = 空位；满 3/3 一眼可见，
  不用再去翻行动栏的「标记已满」。
- **替抗闪光**：`absorbForHost()` 发一条 `TaiyuanFxS2C(ABSORB)` → 客户端 `TaiyuanFxHud` 画
  **金色屏幕边框 + 中央「替 抗」**，850ms 淡出（边框随时间变粗，像被震了一下）。
  - 不用原版 title：title 会占住中央 4 秒，而且游魂附身时正在打 title，会互相顶掉。
- **被附身提示**（宿主侧）：**保持行动栏**每 2 秒一条 `message.xiaoyu.taiyuan.held_notice`，
  不做常驻图标（用户 2026-10-22 定）。

### 皮肤复原：自己视角不生效的根因（2026-10-22）

实机现象：夺舍成功 → 对局结束 → **别人看你已经变回原皮，你自己第三人称看自己还是别人的皮肤**。

根因在官方组件的同步编码，不在清除逻辑：

```java
// SkinSplitPersonalityComponent（官方，只读）
writeToSyncNbt(tag) { if (skinToAppearAs != null) tag.putUUID("skin_to_appear_as", …); }  // null 时什么都不写
readFromSyncNbt(tag) { if (tag.contains("skin_to_appear_as")) skinToAppearAs = …; }        // 空 tag 什么都不做
```

「清空」被编码成**空 tag**，客户端读到空 tag 不会覆盖旧值。
别人看着正常，是因为对局重置时他们的实体被重建、组件跟着新建；
**你自己的实体不会重建**，本地那份组件就一直留着旧 UUID。

修法：清除时不走组件同步，改发显式包 `SkinClearS2C(uuid)`（S2C），客户端 `SkinBorrowClient`
收到后直接 `SkinSplitPersonalityComponent.KEY.maybeGet(player).clear()` 改本地副本。
服务端 `SkinBorrow.restore()` 会在对局结束时对**所有在线玩家**广播这条包。

### 疯魔音效：两段叠音的根因（2026-10-22）

官方「疯魔」只有两段音：

| 音效 | 出处 | 说明 |
|---|---|---|
| `starrailexpress:ambient.psycho_drone` | `SREClient:443`（`AmbienceUtil.registerBackgroundAmbience`） | 背景循环，判定是**全场** `psychosActive > 0`，不区分是谁 |
| `starrailexpress:item.psycho.armour` | `GameMode` 碎盾处 / `BreakArmorPayload` | 碎盾音，与开启无关 |

太渊的疯魔要换成专属音 `taiyuan_frenzy`，所以在「自己是太渊且疯魔中」时把官方 drone 静音 ——
拦截点是 `@Mixin(SoundManager.class)` 的 `play(SoundInstance)`。这条路径是对的：
`BackgroundAmbience.tryStarting` → `SoundManager.play`（intermediary `class_1144.method_4873`）。

**⚠️ 之前的 bug**：这个 mixin **写好了却从没注册** —— `xiaoyu.client.mixins.json` 的 `client`
列表里只有 5 项（AnimalDisguiseRender / BlockedAction / ForceHidden / InventoryPlayerGrid / ScreenInvoker），
漏了 `MutePsychoDroneMixin`，所以静音从未生效，`taiyuan_frenzy` 与官方 drone 叠在一起播。
已补注册，并加了两条断言守护：配置里**必须**出现 `MutePsychoDroneMixin`，且注解必须指向 `SoundManager.play`。

### ⚠️ 附身时能看到全場身份：旁观者视角泄漏（2026-10-24）

实机现象：太渊附身后（服务端 `GameType.SPECTATOR`），客户端头顶会显示**所有玩家真实角色名**、尸体名字/凶手、魔术师伪装、纵火犯状态等 —— 等于白嫖全場身份。

根因不在我们自己的 HUD：源 Mod 里这些渲染都以 `SREClient.isPlayerSpectatingOrCreative()` 为闸门，例如
`RoleNameRenderer#renderHud` 第 270 行那段：

```java
if (SREClient.isPlayerSpectatingOrCreative()) {   // 硬编码 if，没走 OnRenderRoleName 事件
    SRERole targetRole = SREClient.gameComponent.getRole(target);
    ... drawString(font, name, ...)              // 直接把目标角色名画在准星下方
}
```

我们之前只把 `GameUtils.isPlayerSpectatingOrCreativeIgnoreShitSplit` 等**服务端**判定按回「活着」，客户端那份缓存
（`SREClient.updateHudApiCache` → `cachedPlayerSpectatingOrCreative`）仍然为 true，所以旁观者专属渲染全部生效。

修法：客户端 mixin `SpectatorVisionWhilePossessingMixin` 注入 `SREClient#isPlayerSpectatingOrCreative` 的 HEAD，
附身中直接返回 false。

- 只改这一个静态方法，是因为 `RoleNameRenderer` 里角色名那段没有事件口子（`OnRenderRoleName` 只覆盖了名字/修饰/额外几段）；
- 命中后同一处闸门下的 `PlayerBodyHud`（尸体名字、凶手）、`InstinctManager`、魔术师伪装一起关掉，不会漏项；
- **真实 GameType 仍是 SPECTATOR**：自由视角、不可交互、躲子弹、`isSpectator()` 驱动的其它逻辑都不受影响，只是不再多画旁观者专属信息；
- 附身结束（脱离 / 转游魂 / 里世界 / 阵亡）后判定自动恢复；
- 顺带副作用：附身期间**杀手本能（instinct）也会关闭** —— 以前是靠「旁观或创造」那条分支开着，会看到队友高亮；现在按普通玩家处理，符合「附身不白嫖身份」。

鹈鹕的对照：`PelicanAliveCheckMixin` 只把 `isPlayerAliveAndSurvivalIgnoreShitSplit` 按回 true，`InstinctMixin` 对
`PelicanManager.isStashed` 关本能 —— 鹈鹕腹内玩家看不到外面，所以它不需要处理身份渲染；我们附身者是**接管宿主视角**，
必须自己堵这一层。

防护：`tools\verify_xiaoyu_jar.ps1` 新增 3 条断言（class 打包、client 配置注册、注解必须 `SREClient` + `isPlayerSpectatingOrCreative` + `isPossessingLocal`）。
基线 841/841。

### 附身语音 v2：耳朵放开、嗓子仍然只连一条线（2026-10-24）

v1（同日早些时候）做成了**双向完全隔离**：附身者与宿主互相能听，但听不到其他任何人。实机后发现太难受 ——
附身等于被关进小黑屋，宿主被人当面讨论也听不见。

v2 定稿：

| 关系 | 声音能不能到 |
|---|---|
| 附身者 ⇄ 宿主 | ✅ 互通（保留 `paranoidEvent` 改道：取消默认广播，只给配对者发「声源在对方身上」的定位语音） |
| 其他人 → 附身者 / 宿主 | ✅ 听得到（`shouldBanVoice` 在「接收者在附身关系里」时**不再覆盖**，交回源 Mod 规则） |
| 附身者 / 宿主 → 其他人 | ❌ 仍然私有（宿主被附身时不能向别人求救，太渊也不能顺着宿主的嗓子暴露自己） |

实现要点（`mixin\VoiceIsolationMixin.java` 的 `shouldBanVoice` 三段）：

```java
if (partners)                   cir.setReturnValue(false);   // 配对之间：放行
else if (senderPartner != null)  cir.setReturnValue(true);    // 说话者在关系里：嗓子私有
else /* receiverPartner != null */ log("listen(open)");      // 听众在关系里：不拦，走源规则
```

注意第三段是**故意不 setReturnValue** 的：沉默效果、死亡惩罚、亡命徒这些源 Mod 规则要继续生效，
只是不再被我们的「隔离」一刀切掉。基线 843/843（原「双向隔离」断言已按 v2 重写成三条）。

### ⚠️ 对局结束的残留：统一清扫入口（2026-10-24）

用户实测「很多效果结束对局还会残留，刚刚的语音连接就是一个」。逐个查下来是**四类漏口**：

1. **静态表是进程级的**。`POSSESSED_BY`（太渊→宿主）和 `HOLDING_BY`（游魂→宿主）都是 `static`，
   对局结束玩家实体还在，旧清理只处理「现在还是这个职业」的人 → 刚换职业 / 刚阵亡转旁观 /
   刚好那一 tick 脱离的那一对，entry 留着，下一局语音继续把他们当配对，于是**还能互相听到**。
2. **`cleanupForRoundEnd` 的门槛本身就是错的**：它先 `isTaiyuan(game, player)` 再清，可结算那一刻
   职业已被 Core 清掉 → 整段 `continue`，隐身 / 无敌 / 无碰撞 / 相机 / `SCALE×0.45` 一个都没还原。
3. **受害者身上的效果不归角色 tick 管**：妖姬变形的 `VOICE_SILENCE` / `SKILL_BANED` /
   `INVENTORY_BANED` 时长是「变形时长 + 20tick」，对局在变形中途结束 → 带着禁麦/禁技能/禁背包进大厅，
   客户端还画着动物模型（解除包从没发过）。
4. **短路径守卫漏项**：长虹仙的全局清理被 `hasTrackedPassive()` 短路，而它只判 `PASSIVE_APPLIED`；
   只有日月光环（`AURA_LIT`）或黑灯窗口（`CAST_AT`）在跑时直接跳过 → 发光残留。

修法：新增 `role\AddonRoundCleanup.java` 作为**唯一清扫入口**（`AddonEvents` 每 tick 调 `tick(server, running)`）：

- 只在 `running → false` 的**第一 tick** 跑一次 `fullSweep`（相机复位包每 tick 发会刷包，所以必须一次性）；
  之后每 tick 只跑 `TaiyuanMechanics.cleanupForRoundEnd` 的「按脏标记」轻量兜底。
- `fullSweep`：妖姬变形还原（`YaqiEvents.clearRoundAnimals`）→ 夺舍皮肤 → 长虹仙被动/觉醒/光环 →
  `stripRoundEffects`（穷举：HIDDEN/WRAITH/HELD、MOVE_BANED/CHAT_BAN/SKILL_BANED/USED_BANED/
  INVENTORY_BANED/VOICE_SILENCE/NOSTALGIST_BACKWORLD、INVISIBILITY/SPEED/JUMP/GLOWING/NIGHT_VISION）
  → 隐形/无敌/无碰撞复位 → 相机复位。
- `cleanupForRoundEnd` 重写成**只看玩家身上有没有残留**（不再看职业），并清空全部静态表
  （含 `YouhunMechanics.clearRoundState()`）；`sync()` 只在真的改过时发，避免每 tick 刷包。
- 语音侧再加一道硬拦：`TaiyuanMechanics.voicePartnerOf` 在 `!game.isRunning()` 时直接返回 null，
  结束那一 tick 状态还没清完也不会再接管语音。
- `AddonRoles.hasTrackedPassive()` 改为 `PASSIVE_APPLIED || AURA_LIT || CAST_AT` 三者任一。

基线 844/844。

### 夺舍改名：名字也要继承宿主（2026-10-24）

用户实测「夺舍成功后名字没有换，还是能发现被夺舍了」。先查了变形者（morphling）怎么改名，
结论是**官方根本没有「改名」这回事**：

- 变形者只同步「伪装目标 UUID + morphTicks」，真名一个字节都不动；
- 源 Mod 把原版名牌关掉了（`hideNameTag`），玩家看到的名字全部来自
  `client\gui\RoleNameRenderer.java` 里的准星/视线 HUD，它读的是 `Player#getName()`；
- 官方唯一的「换名」入口是事件 `event\client\OnRenderRoleName` 的 `RENDER_PLAYER_NAME`
  （变形者用它把准星名字渲染成目标名，`custom(...)` 返回自己的 `Component`，`pass()` 放行）；
  该事件是**纯客户端**的，没有任何网络侧改法 —— 改 `GameProfile` 会动登录态，不可取。

所以照变形者的做法实现一套「假名」：

| 文件 | 作用 |
|---|---|
| `network\DisguiseNameS2C.java` | 服务端 → 客户端推「这个 UUID 显示成这个字符串」，空串 = 解除 |
| `role\DisguiseNames.java` | `apply(player, name)` 逐个玩家发包（不是 `sync()`，否则别人看不到）、`clear(player)`、`restoreIfRoundOver(server, running)`；表是 `static`，所以结束必须显式清 |
| `client\UsurpNameClient.java` | 客户端存表 + 挂 `RENDER_PLAYER_NAME`：目标有假名就 `custom(Component.literal(name))`（**原样返回、不翻译**，否则 `%` 或 `translate` 会被当格式化串），否则 `pass()` |
| `client\XiaoyuAddonClient.java` | 初始化 + 断线时清表（防止进程级残留串到下一局） |

- 夺舍两个入口都接上：`TaiyuanMechanics.usurp`（活人取 `host.getName()`，尸体用
  `displayNameOf(player, body.getPlayerUuid())`）和 `YouhunMechanics.usurp`。
- 名字必须在 `cleanup()`/`target.discard()`/`killPlayer()` **之前**取，之后实体就没了。
- 复原两处：`AddonEvents` 的每 tick 结算检查（`running == false` 时）和
  `AddonRoundCleanup.fullSweep` —— 漏了就会顶着别人的名字进下一局。

基线 849/849。

### ⚠️ 小透明这类「看不见」的角色标记不出框（2026-10-25）

用户实测：给小透明这类**本身不产生透视框**的角色打标记，标记框（深绿）显示不出来。

第一次修（852/852）判断错了根因，以为卡在目标的 `beSeenInstinctType = NONE`
（`getCommonAliveInstinct` 第 2 步）。实测装了那版**仍然没有框** —— 真因更靠前：

源 Mod `org\agmas\noellesroles\client\RoleInstinctRegister.java` 的
`registerNormalLogic()` **自己也注册在 `ALIVE_COMMON_BEFORE_EVENT` 上**，而且是
`isTargetInvisibleToInstinct(...)` 为真就直接 `disallow()`：

```java
CommonInstinctEvents.ALIVE_COMMON_BEFORE_EVENT.register((self, target, hasInstinct) -> {
    ...
    if (target instanceof Player targetPlayer && isTargetInvisibleToInstinct(targetPlayer))
        return TrueFalseAndCustomResult.disallow();
```

而 `RoleInstinctRegister.isTargetInvisibleToInstinct` 写死了四个角色：
`GHOST`（小透明）/ `CANDLE_BEARER`（持烛者）/ `PRANKSTER`（捣蛋鬼）/ `GAMBLER`（赌徒）。

事件分发是「首个非 `pass` 的结果生效」（`CommonInstinctEvents` 里的 array-backed invoker），
官方监听器**注册得比我们早**（官方客户端初始化先跑），所以我们挂在 BEFORE 上的监听器
根本轮不到执行 —— 后面的 `NONE` 分支、`OBSERVER_HIGHLIGHT_EVENT` 全都无关。

事件 API 没有优先级参数，注册顺序也不受控（依赖加载顺序决定），**只能改分发入口**：

- 新增 `mixin\client\MarkedHighlightMixin.java`，`@Mixin(targets =
  "org.agmas.noellesroles.client.utils.InstinctManager")`，
  在 `getCommonAliveInstinct(LocalPlayer, Entity, boolean, Minecraft)` 的
  `HEAD` 注入（`cancellable`）：本地玩家是太渊且目标在他的标记表里 →
  `cir.setReturnValue(TrueFalseAndCustomResult.custom(MARK_COLOR))`。用 `targets =` 字符串
  是因为本工程编译期没有 noellesroles 的类引用需求。
- `client\TaiyuanInstincts.java` 把判定抽成 `public static Integer markColorOrNull(viewer, target)`
  （不是太渊/没标记 → `null`），Mixin 与两个事件监听器共用同一份判定；事件监听器保留作兜底。
- 代价：`getCommonAliveInstinct` 每帧每个实体都会被调一次，HEAD 里只做
  `game.getRole(viewer).identifier()` 对比 + 空标记表短路，非太渊玩家的开销是一次 map 查找。

副作用（预期内）：标记色现在会**优先于**目标角色自己的高亮色、也优先于目标侧的隐藏声明
（爱慕者/操纵者/小透明等），这也正是「打标就要看得见」的含义。

基线 861/861。

### 技能 HUD 改成自绘四行列表（2026-10-25）

用户要「标记 G / 脱离附身 G / 退出里世界 Y / 疯魔 Shift+G 从上到下排开」，理由是
源 Mod 的统一技能 HUD 只画得出 G，**没人知道 Y 键是干什么的**。

为什么不能直接往官方列表里塞四行：`org\agmas\noellesroles\client\hud\UnifiedSkillHud.java`
一行 = 一个 `RoleSkill.Definition`，键位文本只取自 `hud.sre.skill.ready` /
`ready_shift`（G / Shift+G 两种模板），`Y` 这种我们自注册的按键**没有表达位**；
而且标记与脱离附身共用 G、由状态机分流，拆成两个 definition 后槽位轮换（选中槽 + G）
还会派生出「选中的是脱离附身，但当前是 NORMAL，按 G 什么都不发生」这类怪状态。

所以：`role\TaiyuanSkills.java` 把唯一那条技能改成 `.showOnHud(false)`（否则右下角会多出
一行「太渊上卿 · G 就绪」，与自绘列表重复），改由
`client\TaiyuanSkillListHud.java` 自绘四行：

| 行 | 键位文本来源 | 可用条件（与 `TaiyuanSkills.handle` 分派一致） |
|---|---|---|
| 标记 | 官方 `NoellesrolesClient.abilityBind` | `NORMAL`/`REALM_LOCK` 且标记未满、技能冷却已过 |
| 脱离附身 | `TaiyuanControlKeys.detachKey()` | `POSSESSING` |
| 退出里世界 | `TaiyuanControlKeys.exitRealmKey()` | `REALM` |
| 疯魔 | `keyShift` + `+` + `abilityBind` | `NORMAL`/`REALM_LOCK` 且能量满 |

- 键位一律读**真实按键文本**（`getTranslatedKeyMessage()`），玩家改键后 HUD 跟着变。
- 可用行 = 金色呼吸侧边条 + 亮字（照官方「选中行」的观感），不可用行 = 灰字但**不隐藏**，
  否则玩家不知道这一局到底有哪些能力；右侧附注显示 `已标记/3`、`能量/300`。
- 位置、行高（13）、内边距（5）、右侧留白（6）、底部留白（20）都对齐官方面板，换掉后不像外挂 UI。
- 游魂（`WRAITH` 效果）不画这块（它是独立角色，没有这四个能力）；开界面或 `hideGui` 时也不画。
- 校验器新增 6 条断言（四行齐全、顺序、Y 用真实绑定、Shift+能力键、官方行已关、客户端已注册）。

基线 859/859。

### 附身中「旁观看到全场身份」的第二处漏洞（2026-10-25）

用户问「附身状态还能看到别人职业吗，因为是旁观模式」。第一层（2026-10-24）已把
SREClient.isPlayerSpectatingOrCreative() 在附身中按回 false，覆盖了最主要的泄漏：
头顶**角色名**（RoleNameRenderer L270 那段硬编码 if）、尸体名字/凶手（PlayerBodyHud）、
魔术师伪装（SREClientEvents L119 的 "magician are playing as X"）、旁观专属 instinct。

但还有一条走 GameUtils 的路没被挡住：PossessingAliveCheckMixin 是 **common** Mixin，
判定 TaiyuanMechanics.isPossessingBody(Entity) 要求 `player instanceof ServerPlayer`，
客户端拿到的是 `LocalPlayer` → 永远 false。于是 GameUtils.isPlayerSpectatingOrCreative(self)
在客户端仍为 true，RoleNameRenderer 里两处泄漏复现：

- `getPlayerRange`：旁观者准星 **8 格**就能读到名字，正常只有 2 格；
- `RENDER_PLAYER_MODIFIER` 默认分支：只有旁观者才把目标的修正者词条（爱慕者/操纵者…）
  拼在名字后面。

修法：新增 **client-only** Mixin `mixin\client\PossessingNotSpectatorClientMixin.java`
（`@Mixin(GameUtils.class)`，拦 `isPlayerSpectatingOrCreativeIgnoreShitSplit` 的 HEAD），
只对**本地玩家**且 `TaiyuanClientSupport.isPossessingLocal()` 为真时返回 false。
放在 `xiaoyu.client.mixins.json`，服务端不加载 → 判死/胜负/语音组这些服务端判定
仍由通用 Mixin 负责，不会被误伤。

附带结果：附身中 `SREClient.isInstinctEnabled()` 走的是裸 `player.isSpectator()`，
所以附身时**没有直觉视野**（也就看不到标记色），这是预期——附身看的是宿主视角。

校验器 +3 条（类已打包、已注册、目标方法与附身门闩）。基线 864/864。

### 标记为什么要「站同一水平高度」（2026-10-25）

用户报：G 标记必须和对方站同一高度才标得到。根因在 `TaiyuanSkills.findMarkTarget`：

- 用 `player.position()`（**脚底**）做 3D 距离，限 2.0 格；
- 再用 `getViewVector()` 与「脚底→脚底」向量点乘，阈值 `EYE_DOT = 0.8`（约 37° 的窄锥）。

对方只要高/低一个方块，竖直分量同时吃掉两份预算：距离立刻超限，点乘也掉到阈值以下，
于是只有同一水平面（且几乎正对着）才标得到。

参考：监察员（`monitor`）的标记是**客户端准星拾取**——`RicesRoleRhapsodyClient` L519
读 `client.hitResult` 的 `EntityHitResult` 发包，服务端 `ModPacketsReciever` 只校验
「活着 + 不在冷却」，**完全不做距离/高度校验**，所以准星指到就能标。

修法（不加准星网络包，保持服务端权威）：`findMarkTarget` 改为

- 视线起点用 `getEyePosition()`，目标点用**胸口**（`position + bbHeight*0.5`），去掉身高差放大；
- 距离改成**水平 XZ 距离** `Math.hypot(dx, dz) <= MARK_RANGE`（仍 2 格）；
- 新增竖直容差 `MARK_VERTICAL = 2.5`（台阶/一层楼/站箱子都行）；
- 朝向只比**水平点积** `MARK_FACING_DOT = 0.35`（±69.5°），俯仰角不再参与 —— 抬头低头不影响标记；
  垂直朝天时水平朝向退化，此时只按距离取最近。

校验器 +5 条（常量、水平距离、眼到胸口、旧 3D 点乘已移除）。基线 869/869。

### 标记改成「准星对准谁就标谁」（2026-10-25，第二次修改）

小鱼要求「和监察员一致，用准星」，并问会有什么 bug。最终**没有**照抄监察员的网络实现，而是把同一条准星射线在服务端重放。

**为什么不能照抄**：监察员是客户端读 `client.hitResult`，把目标 UUID 塞进 `MonitorMarkC2SPacket`，
服务端 `ModPacketsReciever` 只校验「活着 + 冷却」。对监察员来说作弊最多是白送一次侦查；
对太渊来说**标记 = 解锁远距离附身**，一个可伪造的 UUID 就是「隔墙/半个地图标记警长 → 直接 TP 进去」，
作弊客户端必胜。所以判定必须在服务端自己做。

`TaiyuanSkills.findMarkTarget` 现在：

1. 起点 `player.getEyePosition()`，方向 `getViewVector(1.0f)`，长度
   `max(MARK_RANGE, player.entityInteractionRange())`（默认 3 格，**和客户端准星拾取用的距离一致**）；
2. 先用 `level.clip(ClipContext.Block.COLLIDER)` 把射线截到方块命中点 —— 墙/玻璃/栅栏挡住就标不到，
   与准星视觉一致；
3. 逐个玩家用 `getBoundingBox().inflate(0.1).clip(eye, end)` 求交，取最近的那个；
4. 跳过 `isSpectator()`（附身中的太渊本身是 SPECTATOR，准星也拾取不到）与不存活目标。

**已知代价（用户需要知道的）**：
- 必须**准星真的对着人**：斜着站旁边、目标被半砖/栅栏/玻璃挡住、或者贴身贴到画面全是后脑勺时可能标不到；
  旧版 2 格扫描更宽松。
- 隐身角色（小透明/游魂）的判定框仍然可被射线命中，但**看不见就没法瞄**，实机上更难标。
- 射线长度 3 格（实体交互距离）而不是原来的 2 格 —— 这是为了不和准星打架（能瞄准却标不到才是 bug）；
  若想恢复 2 格，改 `TaiyuanRoleData.MARK_RANGE` 会让 `max()` 取到更大值，需改成直接用它，别只改常量。
- 目标高速移动 + 网络延迟时，服务端射线可能打空 → 提示「没有目标」，比旧版略敏感。

校验器断言改为 5 条（眼起点+viewVector.scale、entityInteractionRange、方块遮挡裁剪、hitbox 求交、跳过旁观）。
基线 869/869。

## 9. 服务器（简幻欢）接入与远端部署（2026-10-25 打通）

小鱼的多人服在简幻欢面板上，**只有 SFTP 可用**（面板没开放 API）。这一节写全「下一个对话需要知道的一切」，照抄即可，不用再问凭据。

### 9.1 凭据

| 项 | 值 |
|---|---|
| 主机 | `sfe4-connect.simpfun.cn` |
| 端口 | `2009`（**2026-11-09 面板迁移后从 2011 改成 2009**，不是 22） |
| 用户 | `sfe3392995.<实例后缀>`（后缀随实例迁移变，**必须用面板上显示的**） |
| 密码 | **不写进仓库**（见简幻欢面板；2026-12-07 已从本文档移除明文） |
| hostkey | `<见面板 / 首次连接时确认>`（迁移后会换；旧值已失效） |

> 2026-11-09 排障记录：密码一直正确，失败原因是**端口与用户名都变了**（2011→2009、`.[instance-id]`→`.[instance-id]`），WinSCP 一律报「以预置密码进行验证 / 拒绝访问」，看起来像密码错。下次连不上先核对面板这四项，别先怀疑密码。

WinSCP 在 `C:\Program Files (x86)\WinSCP\WinSCP.com`，用 `/console /script=<文件>` 跑脚本模式。

⚠️ **别用「已存站点」**：WinSCP 把这个会话显示成 `sfe3392995.[instance-id]@sfe4-connect.simpfun.cn`，`open "<会话名>"` 匹配不上，脚本里引用已存站点还会被告警「不要依赖已存站点」。统一写显式 URL：

```
open "sftp://<user>:<urlencoded-pass>@<host>:<port>/" -hostkey="<hostkey>"
```

### 9.2 现成脚本（纯 ASCII，都在 `tools\`）

| 脚本 | 用途 | 示例 |
|---|---|---|
| `sftp_probe.ps1` | **只读**列目录 | `.\tools\sftp_probe.ps1 -Password <pw> -RemotePath /mods` |
| `sftp_get.ps1` | **只读**下载单文件 | `.\tools\sftp_get.ps1 -Password <pw> -RemoteFile /logs/latest.log -LocalFile C:\temp\latest.log` |
| `sftp_put.ps1` | 上传单文件 | `.\tools\sftp_put.ps1 -Password <pw> -LocalFile build\libs\xiaoyu-1.0.0.jar -RemoteFile /mods/xiaoyu-1.0.0.jar -Backup -VerifyHash` |

- 三个都必须显式传 `-Password`（密码不落盘、不写进脚本）；漏了会在 `open` 处失败。
- `sftp_put.ps1`：`-Backup` 先把远端旧文件改名成 `<名字>.bak-<yyyyMMdd-HHmmss>`；`-VerifyHash` 回读比对 SHA256，打印 `HASH OK` / `HASH MISMATCH`（不一致 exit 3）。
- **坑（已修）**：PowerShell 函数里 `& $winscp ...` 的 stdout 会被当成返回值一起 return，`$code` 就变成整段中文控制台输出。已改成 `| Out-Host`，只返回 `$LASTEXITCODE`。WinSCP 中文输出在控制台可能乱码，**判据只看 exit code，不看文字**。

### 9.3 服务器目录（2026-10-25 实测，根目录 = 服端实例根）

```
mods/            ← 唯一需要我写入的目录（/mods/xiaoyu-1.0.0.jar）
config/          logs/latest.log        crash-reports/
world/           automodpack/           libraries/
server.properties  ops.json  banned-*.json  whitelist.json  usercache.json
fabric-server-launch.jar  server.jar  start.sh  启动脚本(可修改).sh
lottery_skin_data/  npctalltome/  recordings/  immersive_paintings_cache/  defaultconfigs/  versions/  .fabric/
```

服端关键 mod 版本（必须和本工程依赖对得上）：`habitrain_core 2.0.26`、`star_rail_express 4.3.0`、`automodpack 4.0.6`、`habitrain_lottery 1.1.61`、`habitrain_skins 1.0.64`。

⚠️ **`automodpack` 会把服端 `mods/` 打包下发给客户端**：服端 jar 就是玩家实际用的 jar。只改本地整合包、不传服端 = 线上还是旧版。

### 9.4 远端部署流程（硬性）

1. 本地 `.\gradlew.bat build --no-daemon` 全绿；
2. **确认服务器已停**（面板显示已停止）。运行中传 jar → 下次加载 `ZipException: invalid LOC header`；
3. `tools\sftp_put.ps1 ... -Backup -VerifyHash`，必须看到 `HASH OK`；
4. **我重启不了服务器**（「重启」只在面板上，SFTP 没有执行权限）→ 交给小鱼点；
5. 启动后从 `logs/latest.log` 确认四行 `Registered ADD role xiaoyu:*` 与 `spawninfo 已补写条目`，grep `[xiaoyu]` 确认无报错；有报错立刻把 `.bak-*` 改回来重传。

### 9.5 2026-10-25 首次接入的实测记录（省一次排查）

- 服端 `mods/xiaoyu-1.0.0.jar` = **987,676 字节**，SHA256 `105B0D7717C984662261DA095525AEE5C1D4CD17B755A4B555003A5A661EAB4E`，与本机 `build\libs\xiaoyu-1.0.0.jar` **逐字节一致** → 服端当时已经是「准星标记」那版。
- 日志 19:17:45 启动：四个角色全部 `Registered ADD role xiaoyu:*`，技能/音效/物品/spawninfo 正常，零 `[xiaoyu]` 报错。
- 唯一异常是某 mod 想写 `/root/.cache` 报「只读文件系统」，与 xiaoyu 无关。
- `crash-reports/` 最新一份是 2026-08-28，服端没有新崩溃。
- `sftp_put.ps1` 自测：上传 26 字节测试文件 → `HASH OK` → `rm` 删除，未污染 `mods/`。
- 2026-10-27 传了七次：角色概率生成修改终端初版 → 修「只回写改动过的行」+ 保留 `defaultSpawnMaps` → 权限先按源 Mod 配置项 → **改挂核心菜单门禁 `MenuGateApi`**（1,010,244 字节 / `A1E3D358…BD914`）→ UI 五项重做（彩蛋局门右下角、角色+修饰符分组、禁用红名、id 不再被盖）两次（第二次只换 `egg_hint` 文案）→ 最终 **1,015,567 字节** / SHA256 `3740324A0DECAC1CB985040D5ADE0529ED461BE1871B35767DAD6CF0C36C935F` → 2026-10-27 改名「角色概率生成修改终端」+ 挂管理员用品栏 + 保存后同步客户端配置：**1,015,833 字节** / SHA256 `E4E1ACD658A1F91AA98450456DBBD792F1C13453CC95BA30C77D342DCB639350`（第七次，`HASH OK`），旧文件备份成 `/mods/xiaoyu-1.0.0.jar.bak-<时间戳>`。
- 2026-10-29 传了两次：修「重启吃掉概率」的 v1/v2 诊断版（1,016,399 / 1,017,653 字节）→ **收盘版**（见 §10.7b、§10.8）两次：1,023,945 字节 / `940AC1B2…412D6`，随后把 preLaunch 备份改成自包含（不引用本模组类，避免早期类初始化踩到游戏类）→ 最终 **1,024,535 字节** / SHA256 `8259956A9B396143C18F0CF4E5F7C0780973962DC27BE73F2903125976D5C75B`（`HASH OK`，旧文件同样备份成 `.bak-<时间戳>`）。 同日晚些时候再传两次：去掉终端里「启用/禁用」开关（编译级改动，1,023,879 字节）→ 修校验器断言后的最终版 **1,023,879 字节** / SHA256 `15DD9C2EA15CA14113E1ACA83BCEAD29971FD8146E566FCC3D7C9C075C48B699`（`HASH OK`）。

---

## 10. 角色概率生成修改终端（游戏内热改角色刷新概率，2026-10-26/27）

### 10.1 为什么是物品

用户要求「别人不能误触」：快捷键会被手滑按到、命令要记语法，物品只能由持有人在手上右键，而且**每次右键都由服务端验一次核心（habitrain_core）自己的菜单门禁**——`com.habitrain.core.api.menu.MenuGateApi#isBlocked(player)`，和核心配置菜单（`MenuAccessGuard` / `MenuGatePayload`）同一道闸，不另立数字。

- 门禁的开关在**服务端后台**（控制台 / 命令方块）：`/habi_api menugate status`、`enable`（开闸，此后只放行名单里的人）、`disable`（关闸 = 不限制）、`add <玩家>`、`remove <玩家>`、`list`；状态落盘在 `config/habitrain_menu_gate.json`。
- 语义出自核心字节码 `MenuGateService#isBlockedOnDedicated(dedicated, allowed)`：**只有专用服 + 门禁已启用 + 玩家不在名单**才算被拦；单机/局域网永远不拦。
- ⚠️ 因此门禁**默认是关的**（核心原样），此时谁都拦不住。想真正锁死终端，就在后台 `enable` 再逐个 `add`。
- 控制台发出的 `/xiaoyu terminal` 不受门禁限制（`getPlayer()==null` 直接放行），免得服主把自己锁在门外。

### 10.2 数据流

```
右键物品（服务端 use）→ DispatchTerminalAdmin.openFor
    └→ DispatchSnapshotS2C{json, open=true}   ← 全量快照（所有已注册角色）
客户端 DispatchTerminalScreen（左列表含角色+修饰符 / 右参数 / 右下角彩蛋局门）
    └→ 按「保存」→ DispatchApplyC2S{json}
服务端 DispatchTerminalAdmin.apply → 逐项写回官方配置 → HANDLER.save() → 回发快照（open=false，只刷新界面）
```

- 快照**不含名字**，只带 `id`；客户端用官方 `SRERole#getName()` 取名字（内部就是 `announcement.star.role.<path>`），所以**别的 addon 的角色只要有翻译键就显示中文名**，没有就退回 path。
- 包体用 VarInt + UTF-8 字节数组编码（`ByteBufCodecs.STRING_UTF8` 上限 32767 字节，角色多时会超）。

### 10.3 热更新的真实语义（官方源码，别自己猜）

| 参数 | 生效时机 | 依据 |
|---|---|---|
| `enableChance` / `maxSpawn` / `minEnabledPlayer` / `maxEnabledPlayer` | **下一局**立即生效，本局已摇出的名额不变 | `InitModRolesMax#applyRoleChanceFromConfig` 每局把 `role.spawnInfo` 指回 `SpawnInfoConfig.roleDetails.maps` 的同一份对象；`SRERole#getRoundMaxCount` 每局读它 |
| `minPlayerForEggRoles`（彩蛋最低人数） | **实时** | 每局真骰随机图时直接读配置 |
| `chanceOfEggRoles`（彩蛋开门概率 %） | **下一局** | 每局 `initModifiersCount` 才转成 `EGGS_CHANCE` |

⚠️ 彩蛋角色（`EggRole`，如长虹仙）**两道门串联**：先按 `chanceOfEggRoles%` 决定本局有没有彩蛋身份，再摇 `enableChance/10000`。只调后者不改前者，实际概率永远被 15% 压着。

### 10.3b 为什么「改完不用重启」，而手改配置文件要重启

- 手改 `config\starrailexpress-spawninfo.json` 必须重启，根因是**程序内存里的 `SpawnInfoConfig.instance()` 是启动时加载好的，运行期不会重新读盘**；而官方的 `/tmm:config reload`（`ConfigCommand#reloadConfig`）只 `load()` 了 `SREConfig` / `HarpyModLoaderConfig` / `NoellesRolesConfig` / `StupidExpressConfig` —— **唯独没有 `SpawnInfoConfig`**，所以那条命令救不回刷新概率。
- 调度终端改的是**同一份内存对象**（`SpawnInfoConfig.instance().roleDetails.maps` / `modifierDetails.maps`），再补一次 `HANDLER.save()` 把盘也写成一致，两条路都对上，因此**不重启也生效**。
- 生效粒度：`applyRoleChanceFromConfig()` 在每局开局（`GameInitializeEvent`）把 `role.spawnInfo` 重指到我们改的那个对象 → **下一局**；彩蛋局概率在 `initModifiersCount` 里每局转成 `EGGS_CHANCE` → **下一局**；`minPlayerForEggRoles` 实时读；启用/禁用由 `SREDisableManager` 在每局重建 `RoleAssignmentPool` 与 `canBeRandomed()` 时实时判定 → **下一局**。
- 三个「看起来没生效」的坑：
  1. 本局的名额/彩蛋局判定在开局就定了，改完只影响下一局（面板底部已写明）。
  2. 开着「按轮自动切预设」（`SREConfig.enableRoundBasedAutoPreset`）时，每局结束 `autoChangePresent()` 会应用预设、预设为空时甚至会 `getDisabled().clear()` —— 把我们改的禁用名单覆盖掉。要长期保留自己的设置，先关自动预设。
  3. 官方还有一套**按地图**的 `AreasWorldComponent#disabledRoles/disabledModifiers`（`/mapmanager …` 写进地图 JSON），和全局禁用名单是两套，面板不动它。
- 真正需要重启的只有两类：换 jar（新代码/新注册角色），以及改了 `config\` 里我们没碰过的配置项。


### 10.4 文件

| 文件 | 作用 |
|---|---|
| `admin\DispatchTerminalAdmin.java` | 快照构造 / 写回 / 落盘 / 发物品 |
| `item\DispatchTerminalItem.java` | 右键开界面，tooltip |
| `network\DispatchSnapshotS2C.java` / `DispatchApplyC2S.java` | 双向包 |
| `client\DispatchTerminalScreen.java` | 界面（列表可搜索、可滚轮、选中行编辑） |
| `client\DispatchTerminalClient.java` | 收包 → 开屏 / 就地刷新 |
| `XiaoyuAddon#registerDispatchTerminal` | 服务端收包 + `/xiaoyu terminal` 命令（挂核心 `MenuGateApi` 门禁，控制台放行） |
| `assets\xiaoyu\models\item\dispatch_terminal.json` | 模型（借原版 `item/compass_16` 贴图，不新增 png） |

### 10.5 使用

1. `/xiaoyu terminal`，或原版创造模式「管理员用品」栏 / 本模组「长虹仙 · 丹青宗」栏里的「角色概率生成修改终端」；
2. 右键 → 左边搜名字（支持中文名与 path），列表分两组：**角色**（★ = 彩蛋职业，金黄名）与**修饰符**；
3. 右边四行：左边是标签 + **现值**（概率照旧显示成 `3000 / 10000`，`-1` 显示「默认」/「不限」），右边是输入框 + 「确定」；**输入完点「确定」（或回车）立刻保存**。2026-10-29 小鱼要求去掉标签后面的括号提示（`（0-10000）`、`（回车也行）` 之类），也恢复显示原值，所以标签只留四个字；
4. **右下角**是彩蛋局门：「下局是彩蛋局的概率」+「最低人数」（所有人共用一道门，所以不放进每个角色详情里）；
5. **本终端没有启用 / 禁用开关**（2026-10-29 移除）：那件事归官方 ESC → 列车选项 → 角色管理（等价 `/setEnabledRole`），我们只**读**禁用名单把条目显示成红名。原因见 §10.5c；
6. 点「确定」即提交（走同一份 `save()`），也可以改完多点几行最后按「保存」一次性提交。没碰过的条目不会写盘（快照会记原始值，保存时只发 `changed()` 的行）。

### 10.5b 三种颜色 / 只读的含义

| 名字颜色 | 含义 |
|---|---|
| 白 | 正常可改 |
| 金黄 + `★` | 官方彩蛋角色（`EggRole`），还额外受彩蛋局门串联 |
| 红 | 被禁用（`HarpyModLoaderConfig` 禁用名单），本项不参与摇号 |
| 灰 | `canSetSpawnInfoInConfig()==false`，模组作者禁止在配置里改刷新参数（仍可开关） |

### 10.5d 四个数字的取值语义（`-1` 到底是什么）

结论先说：**`-1` 不是「停用角色」，而是「这一项不设限制 / 用默认」**。官方注释 `SpawnInfoConfig.java:40/44/48` 写的是「-1 禁用」，禁的是**那条限制**，不是角色。

| 字段 | `-1` 的实际效果 | 代码依据 |
|---|---|---|
| `enableChance` | **不摇号，直接放行**（≈ 必过概率门，受 `maxSpawn` 限制） | `SRERole.java:1382-1388` 只有 `chance >= 0` 才 `random.nextInt(0,10000)`；`InitModRolesMax.java:498` 注释原文「如果chance为-1则表明默认值」 |
| `minEnabledPlayer` | 不设最低人数 | `SRERole.java` 里 `if (minPlayer >= 0)` 才判 |
| `maxEnabledPlayer` | 不设最高人数 | 同上 `if (maxPlayer >= 0)` |
| `maxSpawn` | 不覆盖默认（按角色自己的默认值） | `SRERole.java:1397` 注释「-1 表示不设置，将不会调整普通刷新最大数量」 |

三种「不刷」的正确写法：

1. `maxSpawn = 0` → 该角色每局最多 0 个，**确定不刷**（游魂现在就是 0，因为它只在太渊阵亡时转生）；
2. `enableChance = 0` → 仍参与摇号，只是 `0/10000` 命中（万分之一），**几乎不刷**；
3. 官方禁用名单（`/setEnabledRole <role> false` 或 ESC → 角色管理）→ 直接不参与摇号，**最干净**，列表里显示红名。

⚠️ 2026-10-29 实测提醒：太渊上卿当时是 `enableChance = -1` + `maxSpawn = 1`，含义是**每局必刷 1 个**（不是停用）。要停用它，把 `maxSpawn` 设 0，或用官方禁用名单。

### 10.5c 和官方「角色管理」界面共用同一份配置（2026-10-27）

- 官方入口：ESC → 「列车选项」（`SettingMenuScreen`）→「角色与修饰符设置」（`RoleManageConfigUI`）/「HarpyModLoader」页，读写的就是 `HarpyModLoaderConfig` 的 `disabled` 与 `disabledModifiers`，和本终端**同一份文件、同一批字段**。
- **2026-10-29 起本终端不再写这份名单**（小鱼实测：在终端里按「启用 / 禁用」没有效果，官方 ESC 那个页面才有效，所以取消掉、不做重复功能）。移除的东西：界面右上角的开关按钮、`toggleEnabled()`、`changedRows()` 里的 `enabled` 字段、服务端 `applyRole/applyModifier` 里的 `setRoleEnabled/setModifierEnabled` 与 `HANDLER.save()/syncToClient()` 调用。
- 保留的东西：`buildSnapshot()` 仍然读 `hp.disabled` / `hp.disabledModifiers`，被官方禁用过的条目在列表里**照样红名**（只读，用来提示「这项不参与摇号」）。也就是说：**禁用去官方界面改，概率在本终端改，两边互不覆盖。**
- 为什么以前会「按了没反应」：我们直接改服务端内存里的 `hp.disabled` 并 `HANDLER.save()`，随后又 `syncToClient()` 推给客户端——但官方 `RoleManageConfigUI` 只在**它自己重新拉取**时才重建列表，而且它保存时会用 `setEnabledRole enableAll` + 逐条命令把整份名单重写一遍，于是我们的改动看起来被吞了。这份「两个写者抢同一份名单」的复杂度不值得，所以干脆只留官方一个入口。
- 彩蛋局门（`NoellesRolesConfig`）仍然由本终端保存并 `syncToClient(server)`：那份名单没有第二个人写。
- 反过来（官方界面改 → 本终端）：官方保存时走 `setEnabledRole enableAll` + 逐条 `false` 命令落地到服务端，本终端每次开界面都重新 `buildSnapshot()` 读服务端现值，所以自动一致。
- 物品同时挂在原版「管理员用品」创造栏（`CreativeModeTabs.OP_BLOCKS`），和官方管理类物品一致；registry id 仍是首次发布的 `dispatch_terminal`（改 id 会让已发出去的物品变空气），**只有显示名改成「角色概率生成修改终端」**。

### 10.6 已知边界

- 只写 `SpawnInfo` 与彩蛋局门（`NoellesRolesConfig.chanceOfEggRoles` / `minPlayerForEggRoles`）；**不写** `HarpyModLoaderConfig` 的启用/禁用名单（那是官方 ESC 界面的地盘，2026-10-29 已移除），**不改** `NoellesRolesConfig` 里别的数值（那些是技能/CD 参数，归各自角色文档）。
- 修改器（modifier）的刷新参数在 `SpawnInfoConfig#modifierDetails`（`Map<ResourceLocation, SpawnInfo>`），和角色是两套 map，写回逻辑对称但**不能共用一个方法**。
- 禁用名的接口 `HarpyModLoaderConfig#getDisabled…()` 返回的是**副本**，必须走 `HANDLER.instance()` 上的实例方法改再 `HANDLER.save()`，否则改了不落盘。
- `canSetSpawnInfoInConfig()==false` 的角色在界面里是只读（灰字，服务端也会拒绝写）。
- 服务器运行中也能传新 jar，但**必须重启**才加载（SFTP 不能重启，见 §9.4）。
- 未实机验证：界面排版（右下角彩蛋框在矮窗口会自动收成一行紧凑版）、修饰符分组、红名禁用状态、别的 addon 角色名的中英显示、管理员用品栏里的条目、保存后官方 ESC 角色管理界面的同步（静态层 884/884 全绿）。

### 10.7 「改完概率，重启服务器就变回默认值」的根因与修复（2026-10-29）

**现象**：小鱼在终端里改完概率 → 重启服务端 → 数值回到默认，得好几次才会「记住」。

**根因（官方 `RoleSpawnInfoEntriesAdapter`，两段叠加）**：
1. 反序列化（`src\main\java\org\agmas\noellesroles\config\SpawnInfoConfig.java` 内嵌类 `RoleSpawnInfoEntriesAdapter#deserialize`）遍历文件里的 `entries` 时，只有 `resultMap.containsKey(rl)` 才采用文件里的值，**不在表里的 key 直接忽略**。
2. 那个 `resultMap` 的底子是 `createDefaultRoleInfo()` —— 它遍历的是**加载配置那一刻**的 `TMMRoles.ROLES`。配置在 `SRE` 初始化时就被 `SpawnInfoConfig.HANDLER.nothing()` 触发加载（`SRE.java:150`），而 addon 角色要到后面的 habitrain 注册阶段才进 `TMMRoles.ROLES`。**顺序反了，于是所有第三方角色（本模组 + 别的 addon）写在文件里的数值全被丢掉**，只有官方角色能活下来。
3. 丢了之后，本类的 `ensureEntry()` 照旧判定「没有条目」→ 用角色默认值补写 + `save()` → 磁盘上的用户数值被默认值覆盖。所以看起来就是「重启即还原」。

**修复**（`role\AddonSpawnInfoConfig.java`）：`ensureEntry()` 的第一步改为 `restoreDroppedEntriesFromDisk()` —— 绕开官方适配器，自己用 `JsonParser` 读一遍 `config\starrailexpress-spawninfo.json`，把「文件里有、内存里没有」的 `roleDetails` / `modifierDetails` 条目按官方 `SpawnInfo(min,max,enableChance,maxSpawn,ArrayList<String> map)` 塞回内存，再 `HANDLER.save()`。**只补缺失 key，内存里已有的一律不动**；顺序必须在任何补写 `save()` 之前，否则写盘会把文件里的值也抹掉。
- 首次安装（文件不存在）走原逻辑补默认值，行为不变。
- ⚠️ 这次修复之前的那些改动已经被默认值覆盖、**救不回来**（文件里已经是默认值），升级后重新调一次即可长期保留。
- 反例提醒：以后若看到「重启后第三方角色的 spawninfo 数值变了」，先查这里，不要再去怀疑终端的写回逻辑。

#### 10.7b 实机复查：第一版修复没生效，改成「旁路存档」（2026-10-29 晚）

**实机日志（13:22 启动，v2 诊断版）**：
```
[xiaoyu] spawninfo 磁盘文件已读取：./config/starrailexpress-spawninfo.json
[xiaoyu] spawninfo 磁盘回读完成：角色补回 0 条 / 修饰符补回 0 条（内存角色条目共 208 条）
[xiaoyu] spawninfo 已补写条目: xiaoyu:changhong_xian (maxSpawn=1, enableChance=3000, ...)   ← 又回落默认
```
文件里有我们四条（SFTP 拉下来数过：`roleDetails` 212 条，含 `xiaoyu:*` 四条），**但补回报了 0 条**，紧接着补写又判定「内存里没有」并用默认值写了进去。两者对同一个 id 给出相反结论，说明磁盘比我们读得早：
- 官方启动链里有一次 `SpawnInfoConfig.HANDLER.save()`，写的是「反序列化后（已丢掉第三方条目）的内存表」；
- 它一落盘，文件里我们的四条就真的没了，我们再去读自然「补回 0 条」。

**结论**：不能靠「读官方文件」当权威 —— 官方文件本身会被那条丢失链覆盖。改成**旁路存档**：
- 新文件 `config\xiaoyu-spawn-values.json`（只有我们四条，格式同官方 `roleDetails.entries`），
  终端每次保存时由 `AddonSpawnInfoConfig.snapshotOwnEntries()` 写入（`DispatchTerminalAdmin` 在 `HANDLER.save()` 之前调用）；
- 启动时 `ensureEntry()` **第一步**就是 `applyOwnSnapshot()`：旁路存档里有值就覆盖内存（并回写官方文件），
  之后才走「官方文件补回」和「逐个补写默认值」；
- 另有 `syncOwnEntriesFromDisk()` 作为第三道保险：官方文件里若还有我们四条，就用它的值覆盖内存（`强制同步` 日志）。

**验证要点**：重启后日志应出现 `spawninfo 旁路存档生效：xiaoyu:*`；再重启一次数值仍不变。
（旧版已被覆盖的数值救不回来，重调一次后就会稳定。）

### 10.8 让「别的 mod 的角色」也能改、也能扛重启（2026-10-29 收盘版）

小鱼提的两件事：① 终端要能改**别的 mod 的角色**，而且重启不丢；② 改数字的方式别再用 ± 按钮，改成手输 + 右侧「确定」。

#### 10.8a 为什么只保我们四条不够

官方适配器丢的是**所有第三方条目**（见 10.7 第 2 点），所以「只给我们四条写旁路存档」只解决我们自己的角色：别人做的角色重启后照样回默认值。收盘版改成**三层权威**，启动时按顺序补：

| 顺序 | 文件 | 谁写 | 作用 |
|---|---|---|---|
| 1 | `config\xiaoyu-spawn-values.json` | 终端保存时 `snapshotOwnEntries()` | 我们四条，绝对权威（覆盖内存） |
| 2 | `config\xiaoyu-spawninfo-full.json` | 终端保存时 `snapshotAllEntries()` | **整表**（所有角色 + 所有修饰符），只补「内存里没有」的 key |
| 3 | `config\xiaoyu-spawninfo-prelaunch.json` | Fabric `preLaunch` 入口 `XiaoyuPrelaunch` | 启动瞬间的原样副本，官方还没来得及回写 |
| 4 | `config\starrailexpress-spawninfo.json` | 官方 | 最后的兜底（可能已被官方自己覆盖） |

- **preLaunch 为什么必须最早**：官方在我们的 `main` 入口之前就完成了「反序列化（丢第三方）→ `HANDLER.save()`（抹盘）」，日志实证文件从 56626 字节 / 212 条掉到 55722 字节 / 208 条。只有 `preLaunch` 早于那一步，复制到的才是完整文件（`fabric.mod.json` 里新增 `"preLaunch": ["net.xiaoyu.addon.XiaoyuPrelaunch"]`）。
- **补回只补缺失 key**（`restoreSection`），官方角色与已存在的条目一个字节都不动；补完后才 `HANDLER.save()`，把整表写回磁盘 —— 官方序列化写的是内存整表，所以第三方条目就此持久化。
- 三层备份都是「重启后自动重建」，无需手工维护；删掉它们只会退化成「用默认值」。

#### 10.8b 界面：手输数值 + 「确定」

`client\DispatchTerminalScreen.java`：
- 删掉 `-1000 / -100 / +100 / +1000` 与三组 `±1` 按钮，四个字段各改成 `EditBox`（过滤 `-?\d{0,5}`，`-1` = 不限制）+ 右侧「确定」按钮；
- 「确定」= 应用到选中条目 **并立刻提交**（复用 `save()`，所以旁路存档 / 整表快照 / 官方文件三处写入顺序不变），回车等价于点「确定」；
- 输入非法（空、只有负号）时状态行提示 `xiaoyu.dispatch.bad_number`，不提交；
- 输入框内容随选中条目刷新，但**有焦点时不覆盖**正在输入的文字。



## §11 高小弟 / 荒（2026-10-31 投稿，绑定生成）

### 11.1 生成
- 两个角色都是官方**彩蛋角色**（`EggRole`），阿蒙同参数：每局 1 / 需 10 人 / `enableChance = 2500`（净概率≈4.4%）。
- 绑定：`Harpymodloader.addOccupationRole(荒, 高小弟)`（`HuangRoles.bindCompanion()`，注册后调用，幂等）。
  分配时官方 `expandWithCompanionRoles` 会踢掉一个同阵营角色换成同伴 → **总人数不变**；腾不出位置时只出荒。
- 高小弟单独概率为 0（`SPAWN_CHANCE_PER_TEN_THOUSAND = 0`），只能被绑定带出。

### 11.2 高小弟（`xiaoyu:gao_xiaodi`，警长阵营）
- 开局自带**三真剑**（`xiaoyu:sanzhen_sword`）：`SwordItem implements LeftClickKillable`，
  左键命中有蓄力要求 + 枪械同款冷却 + `GameUtils.killPlayer`，机制对齐官方绯想之剑；误杀平民仍按官方判死。
- **假世真界**（G，`xiaoyu:false_realm`，CD 60s）：30 秒观测窗，窗内**任何玩家阵亡**（`SHOT_INNOCENT` 小脑除外）
  → 全场回溯到施放瞬间（照 `PlayerStatsBeforeRefugee#LoadToPlayer` 的顺序恢复：背包/坐标/朝向/金币/心情/护盾/
  尸体清除/`SAFE_TIME`/语音重置），施放者自己死也算自救。触发后 450s 额外冷却（`GaoxiaodiRoleData#cooldownUntil`）。
  窗口内回合结束或进会议 → 作废且不吃 450s（`FalseRealmManager#tick` 判定 `SREGameWorldComponent#isRunning` 与 `MeetingManager#isActive`）。
  **尸体处理**（2026-10-31 定稿，判据是快照里的 `alive`）：
  - 施放时**活着**、窗口内被杀 → 回溯后必须活着：按 `playerUuid` 精确删掉他的 `PlayerBodyEntity`，
    并 `recordPlayerRevival` + `setGameMode(ADVENTURE)`（否则重播/结算认为他从没死过）；
  - 施放时**已经阵亡** → 保持阵亡：尸体原地保留、显式写回 `SPECTATOR`，**不复活、不删尸体**。
  回溯只回滚窗口内的变化，不能把技能释放前的死人拉回来。
- **万法符**（商店 150 金币，最多同持 3 张）：空白符右键**活着的平民/警长**复制技能，
  变成「已写」符（不可堆叠、NBT 记 `role/player` 与两份显示名、tooltip 写明复制了谁与什么职业），复制 CD 30s，
  每个人只能被复制一次（`GaoxiaodiRoleData#copiedTargets`）。已写符右键释放技能、**用后消失**，
  施放冷却取该技能的冷却（`ImitatorSkillRegistry#getCooldown`，默认 90s）。
  **2026-10-31 改为直接复用官方模仿者**（用户原话：「只是仿照代码，然后他能偷的也都能偷」）：
  可复制名单 = `ImitatorSkillRegistry#isImitatable`（18 个白名单角色），施放转给
  `ImitatorSkillRegistry#execute` / `executeMessage`，因此不再依赖 `RoleSkill.getDefinitions`。
  返回值照模仿者语义：`SUCCESS` 扣符 + 进冷却；`HANDLED`（召回者的「标记地点」阶段）不扣符；
  `FAIL` 不扣符只提示。电报员/广播员这类要文本的技能 → 右键后提示「聊天框输入」，下一条聊天消息
  被 `WanfaChatCast` 截下来当参数（**不广播**，`ServerMessageEvents.ALLOW_CHAT_MESSAGE` 返回 false），
  30 秒不输入则作废；对局结束由 `AddonRoundCleanup#fullSweep` 里的 `WanfaChatCast.clear()` 兜底。

### 11.3 荒（`xiaoyu:huang`，杀手阵营）
- 官方杀手商店、自带刀。
- **万业真血**（一局最多拉起 2 人，`WanyeBloodMechanic`）：找 4 格内最近的活着的平民/警长 →
  `RoleUtils.changeRole` 换成 `xiaoyu:huang_thrall`（杀手中立）→ 发一把刀 + **原职业商店每样物品各一份** → 全场通报姓名与职业。
- ⚠️ **已知取舍**：官方阵营写在角色对象上（`isNeutralForKiller` 只读 `role.isNeutralForKiller()`），
  要变杀手中立只能换角色，**换角色必然换掉技能表** → 「保留原技能」这条做不到（技能是角色级的）。
  当前折中：技能丢失、商店物品各补一份。2026-10-31 已向小鱼说明，等其定夺是否改成「不换角色、只记中立」。
- `xiaoyu:huang_thrall` 永不随机生成（chance 0 / max 2 / 不可被随机选中），只在万业真血里出现。

### 11.4 验证状态（2026-10-31 第二轮；第三轮见 §11.5）
- `build --no-daemon`：**919/919** 全绿（含新增模型/贴图/文案断言）。
- 已传服端（`HASH OK`，`00BAA921…`）；本地整合包已在游戏退出后由后台作业复制完成（size 1,084,934 / `match=True`）。
- 交接快照（换新对话看这个）：`docs\\HANDOFF-2026-10-31.md`。
- **未实机验证**：回溯后手感、万法符复制/施放（尤其模仿者那 18 个技能的手感、电报员/广播员的聊天输入）、万业真血换职业后商店与胜负。

### 11.3b 万业真血 v2（2026-10-31 第二轮定案，取代上面的 v1）
- 触发：**右键对着尸体**（`PlayerBodyEntity`，`UseEntityCallback`，5 格内）；目标尸体对应的玩家必须属于
  **平民阵营**（`SREGameWorldComponent#isInnocentTeamRole`，即乘客/好人牌，含平民与各模组好人）
  且仍在旁观态，**警长不算**（`role.isVigilanteTeam()`，警长有按钮技能，换职业会丢技能）。
  2026-10-31 修：原先按 `gameWorld.isRole(dead, TMMRoles.CIVILIAN)` 做对象同一性比较，
  实测一局 10 人几乎没有纯平民 → 任何尸体都被拒（用户报「怎么尸体都复活不了」）；
  现在按阵营 flag 判，并用 `RoleUtils.getPlayerRole` 取职业（能取到死人身上的职业）。
- 复活：`GameUtils.revivePlayer(dead, body.x, body.y, body.z)`（清死亡惩罚/除颤器、恢复重力、
  传送、切 `ADVENTURE`、重置语音、写回放记录），补满血、`body.discard()`。
- 之后 `RoleUtils.changeRole(dead, xiaoyu:huang_thrall)`，一次拿到用户要的三件事：
  1. 界面显示「杀手中立」——`SREGameWorldComponent` 里按 `isNeutralForKiller()` 计数；
  2. 与杀手同胜负——`isKillerTeamRole` = `canUseKiller() || isNeutralForKiller()`；
  3. 免小脑惩罚——`SRERole#canXiaonao` 默认值 = `canUseKiller || !isInnocent || isNeutrals`。
  再补一把刀 + 原职业商店物品各一份（平民商店为空，等于只给刀），全场通报。
- 之所以换角色而不打补丁：官方阵营写在角色对象上，三处判定都读角色字段；换成
  `isNeutralForKiller` 的角色是唯一不需要 Mixin 的做法，且目标限定平民（无职业技能）→ 不丢技能。
- 一局最多 2 次（`HuangRoleData#getBloodUsed`）；技能键按下去只提示「右键对着平民的尸体使用」。
- **次数口径追认（2026-10-31）**：小鱼明确「荒在一把对局内能复活尸体两次」→ 现状就是两次，
  每次右键一具尸体算一次，**失败（太远 / 不是尸体 / 职业不符）不消耗次数**，拉满两次提示 `blood_exhausted`。
  同批修掉三处与之矛盾的过期文案（游戏里直接可见）：`info.screen.roleid.huang` 原写「一局限一次、平民/警长」、
  `star.settings.role.huang` 原写「最多两名**生者**」、`info.screen.roleid.huang_thrall` 原写「不与杀手同胜」——
  实际 `isKillerTeamRole = canUseKiller() || isNeutralForKiller()`，倒戈者与杀手同侧结算。中英双语同步改。

### 11.5 「门禁表」：万法符 60% + 倒戈者继承技能（2026-10-31 第三轮定案）

用户原话（本轮唯一权威）：

> ① 把万法符的成功率补成 60%，复制目标不包括警长，万业真血的目标（是尸体，这里的拉人是复活的意思）
> 也是以模仿者这个，简单逻辑就是将其变成倒戈着，继承源角色技能其实等于模仿者复制了别人的技能，
> 这样实际不是真正的继承或者复制，而是他本来就有这个技能，只有通过了门禁才能解锁，
> 而这个门禁就是复制或者说是继承。……后续我可能会增加这些需要复制的技能。

**设计模型（重要，别再按「搬技能」去理解）**

阵营与技能表都挂在同一个 `SRERole` 对象上（`SRERoleWorldComponent` 227-258 与
`SREGameWorldComponent` 1250-1300 全是 role 级判定，没有按玩家 UUID 覆盖阵营的字段）⇒
「保留原职业的技能表」与「算杀手中立/好人」在官方数据模型里互斥。所以**不搬技能**：
换职业照旧，另给一条「施放原职业技能」的通道，通道由一张门禁表控制。

技术依据：官方模仿者 `ImitatorSkillRegistry` 的每个 `executeXxx` 都**不检查施放者职业**
（`executeRecaller` / `executeStar` / `executeVeteran` / `executeBoxer` 已核对），
任何玩家都能通过它施放那 18 个技能 —— 缺的只是「有没有资格」，这正是「门禁」的含义。

**新增/改动文件**

| 文件 | 作用 |
|---|---|
| `role\InheritedSkills.java`（新） | 门禁表 facade：`Result{SUCCESS,HANDLED,FAIL}`、`Skill(cooldownTicks, needsText, cast)`、`EXTRA` 扩展表 + `register(...)`、`isUnlockable`/`isInheritable`（好人阵营 + 非警长 + 有实现）、`needsText`、`cooldownTicks`、`cast`、`displayName` |
| `role\HuangThrallRoleData.java`（新） | 倒戈者 RoleData：`grantedRole`（NBT `"GrantedRole"`），`grant/clearGrant/getGrantedRole` |
| `role\HuangThrallSkills.java`（新） | 倒戈者技能「继承之力」`xiaoyu:thrall_inherit`（G，`showOnHud`，成功时按被继承技能的冷却 `setSkillCooldown`，handler 一律返回 false 防止再叠固定冷却） |
| `role\HuangRoles.java` | 倒戈者定义补 `.skills(...)` + 工厂补 `.setRoleData(HuangThrallRoleData::new)` |
| `role\WanyeBloodMechanic.java` | 换职业后：原职业可解锁 → `grant` + 提示「继承【xx】的能力，按 G 使用」 |
| `item\WanfaTalismanItem.java` | `COPY_SUCCESS_CHANCE = 0.6F`；目标门槛改 `InheritedSkills.isInheritable`（**排除警长**）；失败不消耗符纸但吃 30 秒复制冷却 |
| `item\WanfaTalismanCopiedItem.java` | 施放/冷却/文本判定全部改走 `InheritedSkills` |
| `item\WanfaChatCast.java` | 等待态改存 `BiConsumer<ServerPlayer,String>`，新增通用 `expect(..., promptKey)` 重载（倒戈者复用同一条聊天输入通道） |

**万法符 60% 的落地口径**
- 摇号位置：目标校验 + 已复制校验 + Item 冷却校验**之后**，`caster.getRandom().nextFloat() >= 0.6F` 即失败。
- 失败：提示 `talisman_copy_rolled_fail`（含成功率与冷却秒数），**不消耗符纸**，但 `addCooldown(this, 30*20)` ——
  否则零成本右键就能刷到成功，60% 形同虚设。
- 成功：维持原逻辑（建已写符、同格替换、`markCopied`、30 秒复制冷却、绿色提示）。

**顺手修正的过期说法**
- README §11.2 原写已写符「使用冷却 90 秒（每张符各自独立）」是错的：冷却记在**物品**上
  （`caster.getCooldowns().addCooldown(AddonItems.WANFA_TALISMAN_COPIED, ...)`），所有已写符**共享**一次冷却；
  现文案已改为「取被复制技能原本的冷却，所有已写符共用这一次冷却」。
- 校验器有一项 i18n 断言会把源码里拼出来的翻译键字面量（`"announcement.star.role." + path`）当成真键去查双语，
  故 `InheritedSkills.displayName` 改为 `TMMRoles.getRole(id).getName()`（本身就是可翻译组件，客户端解析），
  不要为了「好看」再自己拼 key 前缀。

**验证状态（本轮）**
- `build --no-daemon`：**927/927** 全绿（比上轮少 1 条：那条误报的拼接键断言不再存在），`BUILD SUCCESSFUL`。
- 交付：`dist\xiaoyu-1.0.0.jar` 与本地整合包 `mods\xiaoyu-1.0.0.jar` 均已更新为
  1,096,128 字节 / `F7418553…`（复制时无 java 进程，游戏已退出）；**服端未传**（要上线时按 §9 走 `sftp_put.ps1 -Backup -VerifyHash`）。
- **未实机验证**：万法符 60% 手感与失败提示、倒戈者「继承之力」HUD 与 18 个技能的实际施放（尤其召回者的两阶段 HANDLED、
  电报员/广播员的聊天输入、以及继承后技能冷却是否正确显示）。

### 11.5b 第一条「模仿者表之外」的技能：女仆时停（2026-10-31 第四轮）

小鱼定案：「时长跟官方一样」⇒ 时停 **5 秒**、冷却 **240 秒**，与官方 `RoleSkill` 完全同参。

**加一条新技能只需要三步**（以 `noellesroles:maid_sakuya` 为例，全部落在 `InheritedSkills.java` 的 `bootstrap()`）：

1. `register(RedHouseRoles.MAID_SAKUYA_ID, 240 * 20, false, (player, text) -> ...)` ——
   `cooldownTicks` 同时决定「万法符已写符的使用冷却」和「倒戈者继承之力的冷却」；
   `needsText=false`（只有电报员/广播员是 true）；`cast` 返回 `SUCCESS/HANDLED/FAIL`，
   **只有 SUCCESS 才扣符/进冷却**。
2. 服务端注册期调用一次 `InheritedSkills.bootstrap()`（现挂在 `AddonRoles.registerViaHabitrain()` 第一行）。
3. 如果施放时要借用官方文案键（这里是 `title.maid_sakuya.timestopper`），**必须把该键抄进我们自己的
   `zh_cn.json` / `en_us.json`**：校验器会把源码里的完整键字面量当成「本工程要有的键」去查双语。

**源码依据（都核对过，不是猜的）**
- 官方注册：`ModRolesInitialEventRegister.java:1217-1227` —— `20*5` 时长、`cooldownSeconds(240)`、
  标题 `title.maid_sakuya.timestopper`，且先判 `player.getCooldowns().isOnCooldown(Items.CLOCK)`。
- `TimeStopEffect.java:82-83`：`triggerStart` 第一件事就是把**施放者本人**加进 `canMovePlayers`
  ⇒ 倒戈者/持符者能自由行动，不需要「必须是咲夜」这层判断（同段还会把死人与旁观者加进去）。
- `TimeStopEffect.java:128`：时停会 `serverTickRateManager.setFrozen(true)`，靠官方
  `NRGameStateEvents:429-433` 每 tick 递减 `freezeTime` 解冻 —— 冻结期间我们自己的 tick 逻辑不会跑。
- 咲夜是 `isInnocent=true`、且没 `setVigilanteTeam`（`RedHouseRoles.java:124-132`）⇒ 过 `isInheritable` 门禁。
  以后若要加**杀手**技能（如 DIO 时停），这条门禁会拒：要么放宽门禁，要么只给万业真血用（那条路只查 `isUnlockable`）。

**验证（本轮）**
- `build --no-daemon`：**927/927** 全绿。
- jar：1,096,934 字节 / `90A54721…`，`build\libs`、`dist\`、本地整合包 `mods\` 三处一致（复制时无 java 进程）。
  **服端未传**（§11.5 里的 `F7418553` 是上一版哈希，以本节为准）。
- **未实机验证**：万法符复制咲夜后时停是否真 5 秒、时停期间持符者能否自由行动、他人视角的冻结表现。

### 11.5c 复活池 = 复制池（2026-10-31 第五轮定案）

小鱼原话：「可复活和可复制对象都按照这个池子里的做，然后是这个池子里有的角色会有商店，有的没有商店，
你就都可复活，没商店的不给东西，有商店的每个道具给一个」。

**改了什么**
- `WanyeBloodMechanic.tryBlood` 的目标判定从「好人阵营 + 非警长」改成 `InheritedSkills.isInheritable(deadRole)`
  —— 与万法符**同一个函数、同一个池子**。以后往 `InheritedSkills` 里加一条技能，两种能力的目标同时扩。
- 商品派发保持「原职业商店每样一个」，但补了明确语义：`getShopEntries()` 为空 = 没商店 = **什么都不给**
  （不再有任何兜底物品；刀是固定给的，不属于商店）。
- 三条文案同步改成「技能池」口径：`info.screen.roleid.huang`、`message.xiaoyu.huang.blood_not_civilian`、
  `message.xiaoyu.gao_xiaodi.talisman_invalid`。

**已知取舍（有意的，别再当 bug 修）**
- 池子由「技能有没有实现」定义 ⇒ 现实里池子 = 模仿者那 18 个好人角色 + 我们 EXTRA 里补的（当前只有咲夜）。
  **平民、医生这类没进模仿者白名单的好人，拉不起也复制不了**。要放宽只有两条路：
  ① 给这个职业在 EXTRA 里补一条技能适配器（顺便就获得「可复制」）；
  ② 把复活池单独改成「好人 + 非警长」的宽口径（两池不再一致）。
- 有商店没商店只看 `SRERole#getShopEntries()`：好人职业里没商店的（如运动员、拳击手）复活后只有刀 + 继承之力。

**验证（本轮）**
- `build --no-daemon`：**927/927** 全绿。
- jar：1,097,049 字节 / `EA014A5C…`，`build\libs`、`dist\`、本地整合包 `mods\` 三处一致（复制时无 java 进程）。**服端未传**。
- **未实机验证**：拉一个「有商店」和一个「没商店」的职业，确认前者拿到每样一件、后者只有刀；以及被拒绝时提示是否正确。

### 11.5d 口径最终确认（2026-10-31 第五轮补记）

小鱼原话：「我现在修改一下，就是池子里的，初稿推掉，后续还是可能有变动的，然后是万法符只能复制技能，
不会有商店返还，只有被荒复活的玩家才有」。

- **初稿作废**：设计文档里「保留平民时期的技能」的 A 方案、按职业逐个硬编码技能等初稿口径**全部作废**，
  唯一权威是门禁表 `InheritedSkills`（`isInheritable` 一个函数管两条路）。
- **池子还会变**：以后加技能 = 往 `InheritedSkills.bootstrap()` 加一条记录（三步见 §11.5b），
  加完万法符与万业真血**同时**生效，不需要改第二处。
- **万法符只给技能**：复制成功只产出一张已写符——不发商店物品、不发刀、不动对方背包。
  「原职业商店每样一个」**只有**万业真血（被荒复活）这条路有。
- 代码里两处注释已经锁死这条边界（`item\WanfaTalismanItem.java` 复制成功那段、
  `item\WanfaTalismanCopiedItem.java` 类注释），避免以后有人「顺手补个商店」。
- 验证：`build` **927/927** 全绿；jar 1,097,049 / `EA014A5C…` 三处一致（本轮只改注释与文档，产物未变）。未实机。

### 11.5e 荒与万法符的第四轮口径修正（2026-11-01）

小鱼原话（同一段）：「技能ui问题，荒是右键对着尸体，但是g键也会弹出提示，现在同一改一下，用右键，
然后是符复制的时候，遇到不可复制的弹出该角色不在复制对象内，复活对象改成只有平民阵营，
然后是原角色有对应卡池就继承技能，有商店给每个一份，如果没有对应就给商店，然后是都没有的情况，
就给一把刀（这个刀是都会给的）」；追加一条：「复活的ui提示是，如果不是平民阵营就提示，该名角色不是平民阵营」。

**四处改动**：

1. **荒不再有 G 键反应**：`WanyeBloodMechanic.build()` 改成 `.showOnHud(false)` + handler 直接 `return false`，
   删掉 `hint()` 与 `message.xiaoyu.huang.blood_hint` 这条文案。唯一入口只剩右键尸体
   （`UseEntityCallback` → `tryBlood`）。返回 false 而不是 true，是为了不让官方管线给这个技能写冷却。
2. **万法符不可复制**：文案 `message.xiaoyu.gao_xiaodi.talisman_invalid` 改成
   「该角色不在复制对象内」（判定仍是 `InheritedSkills.isInheritable`，只是话说明白了）。
3. **复活对象只看阵营**：`tryBlood` 的门槛从 `InheritedSkills.isInheritable(deadRole)`
   （阵营 + 非警长 + 技能已实现）改成 `deadRole.isInnocent() && !deadRole.isVigilanteTeam()`
   ⇒ 平民/医生这类没有统一技能的好人现在拉得起来。警长仍然排除，沿用 2026-10-31
   「复制/继承只对平民，不含警」的口径。
4. **复活后的三档派发**（`tryBlood` 尾部）：
   - 刀 **无条件**给（`TMMItems.KNIFE`，官方 KILLER 默认物品是空的，AGENTS §6.6）；
   - 原职业有商店 → 商店里每样各一个（`getShopEntries()`，空表就什么都不加）；
   - 原职业在门禁表里 → 额外 `grant` 一项「继承之力」，可按 G 施放原职业技能；
   - 三者都没有 → 只剩那把刀。
   提示：非平民阵营弹 `message.xiaoyu.huang.blood_not_civilian`（已改成「该名角色不是平民阵营」）。

**取舍记录**：`isInheritable` 现在只服务万法符（活人 + 有技能），万业真血改用自己的阵营判定；
两边从「同一个函数」拆成「同一个池子看技能、阵营单独看」，以后改阵营口径只动 `tryBlood` 一处。
验证：`build` **928/928** 全绿（少的那条是删掉的 `blood_hint` 文案断言）；未实机。

#### 11.5f 万法符背包上限 3 张（2026-11-01）

小鱼原话：「然后是万法符，改成背包只能存在3个」。

`stacksTo(3)` 只是**单格**上限，商店连买两次就变成两格 3 张 —— 所以栏位在**商店条目**上，
不在物品本身：`GaoxiaodiRoles.getShopEntries()` 里那个条目重写了 `canBuy(Player)`，
用 `player.getInventory().countItem(AddonItems.WANFA_TALISMAN) >= WanfaTalismanItem.MAX_INVENTORY`
直接拒买，并 `setFailedMessage(...)` 让官方面板显示「购买失败：背包里最多只能带 3 张万法符」。

为什么用 `canBuy` 而不是 `onBuy`：官方 `SREPlayerShopComponent` 的顺序是
`canDisplay && canBuy && !isSafeTime && onBuy`，两者都在扣款之前；但只有 `canBuy` 失败时
才会把 `getFailedMessage()` 变成「购买失败：<原因>」，`onBuy` 返回 false 只会得到一句笼统的失败。

新增常量 `WanfaTalismanItem.MAX_INVENTORY = 3`（与 `MAX_STACK` 同值但语义不同：前者管全背包，后者管单格）；
文案 `message.xiaoyu.gao_xiaodi.talisman_full`。已复制的符不另外计数 —— 它本来就是从空白符原地变的，
数量不变，所以只要管住空白符的购买，总数就不会超过 3。验证 `929/929` 全绿，未实机。

### 11.6 假世真界 · 倒带动效（2026-10-31 第六轮定案）

小鱼原话（按时间）：「回溯太单调了，我想让玩家有回溯动效，比如在玩家视角播放回溯技能期间做的事情的倒放，
你觉得这个能做吗」（m00603）→「第一个真人倒带可以，但是死亡复活的玩家怎么做」（m00611）→
「还有一个，就是时长会不会太长了，能不能压缩到5s左右」（m00617）→「确认就这样吧，然后给玩家加一个灰色的窗口，
看起来更有感觉些」（m00620）。

#### 11.6a 方案：真人倒带，不造假人

- **不新建假玩家实体、不发轨迹包**：服务端把真人沿录下来的轨迹逐 tick 倒着拉回去。
  没有新渲染器、没有新实体、没有皮肤同步——假人残影那条路要多 5 倍代码和一套客户端渲染。
- 窗口期间每 tick 录一帧 `Frame(tick, x, y, z, yaw, pitch)`（`FalseRealmManager.Cast.tracks`）；
  **只录活人**——旁观态的位置没有回放意义，死了的人的轨迹就停在死亡那一帧。
- 30 秒窗 = 600 帧/人，12 人约 230 KB，只活在一次施放里，窗口结束即丢，不落盘、不同步。

#### 11.6b 5 秒变速倒带

`REWIND_TICKS = 100`，按步长抽帧（不插值，保留磁带跳帧感）：

| 区间 | tick | 步长 | 小计 |
|---|---|---|---|
| 起手（被拽住） | 0–19 | 2 帧/tick | 40 帧 |
| 中段（糊成一条线） | 20–79 | 9 帧/tick | 540 帧 |
| 收尾（落位） | 80–99 | 2 帧/tick | 40 帧 |

合计 620 帧 ≈ 600 帧窗口，正好把 30 秒压进 5 秒；`cursor = max(startTick, cursor - stride)` 卡住下界。
每帧 `connection.teleport(x,y,z,yaw,pitch)`（不是 `teleportTo`：只有前者带朝向、客户端才会立刻接受位移）。

#### 11.6c 死亡撤销：回卷到「他死的那一帧」才复活

| 快照状态 | 现状态 | 处理 |
|---|---|---|
| 活 | 活 | 正常参与倒带 |
| 活 | 死（窗内被杀） | 磁带回卷到他的死亡帧时才 `reviveForRewind`，然后跟着一起倒着走 |
| 死（施放前就死） | 死了 | 保持旁观、尸体不动，**不复活** |

`reviveForRewind` 顺序（照 `restore` 的规矩）：删自己的 `PlayerBodyEntity` → `GameUtils.revivePlayer` 到死亡帧坐标 →
满血 → `SRE.REPLAY_MANAGER.recordPlayerRevival` → `ADVENTURE` → `freeze`。
**为什么不在倒带一开始就复活**：那样画面是「尸体站起来站在原地等磁带」，现在是「被时间倒着拽回来」。

#### 11.6d 冻结与免伤

- 倒带 5 秒内所有参与者挂 `MOVE_BANED` / `SKILL_BANED` / `USED_BANED`（`REWIND_TICKS + 20`，落地统一 `thaw`）。
- 免伤挂 `ServerLivingEntityEvents.ALLOW_DAMAGE`（AGENTS §4 路径 B：只免伤、不判死），
  倒带中再有死亡事件只打日志、不追加触发。
- 允许转视角；拾取/背包变化落地时被快照覆盖，不用单独拦。

#### 11.6e 灰色窗口（客户端）

- 网络：`network\FalseRealmFxS2C(phase, ticks)`，`START=0` / `STOP=1`（打断，立刻收）/ `DONE=2`（正常结束，播完淡出）；
  在 `AddonNetworking` 注册 `playS2C`，服务端 `broadcastFx` 逐人发（全图，含旁观者）。
- 画面：`client\FalseRealmOverlay`，纯 `GuiGraphics.fill` 叠层：灰雾（0x9AA0A6，峰值 alpha 0.44，带轻微闪烁）
  + 四周暗角（每边 10 段渐变）+ 双层窗框（外框 2px、内框 1px）+ 四角取景刻线 + 自下而上扫的扫描线 + 右侧进度条。
  淡入 8%、淡出 20%；`STOP/DONE` 只把剩余时间压到 `total/5` 让它快速淡出，**不会永久卡屏**。
- 客户端自己数 tick，不依赖服务端逐帧发包；即使丢包最坏也只是遮罩多留 5 秒。

#### 11.6f 中断路径与取舍

- 会议 / 回合结束 / 服务器停 → `finishRewind(reason, restoreState=false)`：只解冻 + 发 `STOP`，
  **不落位**（那时落位会把人从会议里拽出来），由回合清扫兜底；`clearAll()` 也会打断正在播的倒带。
- 倒带 5 秒内其它观测窗不推进（`tick` 直接让给 `tickRewind`）——同一局不可能有两个高小弟同时倒带，可接受。
- `thaw` 直接清三种效果：与太渊里世界等状态重叠的概率极低，重叠时按「倒带优先」处理。
- 文件：`role\FalseRealmManager.java`（改写）、`network\FalseRealmFxS2C.java`（新）、
  `client\FalseRealmOverlay.java`（新）、`network\AddonNetworking.java`、`client\XiaoyuAddonClient.java`。
- 验证：`build` **927/927** 全绿。**未实机**：倒带观感/抖动、死亡帧复活时机、灰窗遮挡强度、5 秒是否够看清。

#### 11.6g 胜负判定让位给倒带（2026-10-31 补，小鱼问「最后一个杀手在窗内被刀算结束还是回溯」）

- 官方胜负**不是死亡时同步判的**：`SREMurderGameMode#tickServerGameLoop` 每 tick 现算「还有没有杀手 / 还有没有平民」，
  再走 `AllowGameEnd` 事件拿最终 `WinStatus`（返回 `NONE` 表示本 tick 不结束，`NOT_MODIFY` 才是默认放行）。
  它挂在世界组件的 tick 上，**早于**我们注册的 `END_SERVER_TICK`。
- 所以不拦的话：刀落下那一刻最后一个杀手已经是旁观态，官方当场判 `PASSENGERS` 并 `stopGame`，
  倒带连第一帧都跑不完（下一 tick `isWindowValid` 就 false 了，`finishRewind("interrupted", false)` 只收窗不落位）。
  实际表现还取决于这次死亡落在 tick 的哪一段（包处理在连接 tick、枪/毒在实体 tick），会出现「有时救得回来、有时直接结算」的抖动。
- 现在：`FalseRealmManager.register()` 注册 `AllowGameEnd` 监听——倒带正在播（`isPlaying()`）就返回
  `GameUtils.WinStatus.NONE`，**整个 5 秒倒带期间任何胜利条件都不结算**；倒带结束时被撤销的死亡已经活过来，
  官方下一 tick 重算自然看到「杀手还活着」，回合继续。
- 边界：`SREGameWorldComponent.serverTick` 里「全场零活人 → `NO_PLAYER` 强制停局」那条**不经过** `AllowGameEnd`，
  全员同一 tick 死光是救不回来的（那时也确实没有可回放的活人视角）。
- 倒带若被会议/回合清扫打断 → `rewind` 立刻清空 → 下一 tick 胜负判定恢复正常（该结束就结束）。

#### 11.6h 已知盲区：不还原「窗内换过的职业」（2026-11-01，小鱼问）

`Snapshot` 只有 `pos / rotation / inventory / money / mood / shield / alive / gameMode`，
**没有职业字段**，`restore()` 里唯一读职业的地方只是为了 `SRE.REPLAY_MANAGER.recordPlayerRevival(...)`
留回放记录，不是拿来还原的。所以窗口内发生的职业变化会留下来：

| 窗内发生 | 回溯后 |
|---|---|
| 荒用万业真血把尸体拉成倒戈者 | 仍是倒戈者，位置/背包/金币回到施放时刻 |
| 太渊夺舍（换杀手 + 换皮 + 假名） | 仍是杀手，皮肤与假名都还在 |

连带的角色状态同样不回滚：荒的 `bloodUsed`（一局两次已扣）、倒戈者的
`HuangThrallRoleData.grantedRole`、太渊的 `DisguiseNames` / `SkinSplitPersonalityComponent`。
于是可能出现「人已经变回平民，继承之力还挂着」或「他明明还是倒戈者，荒的次数却少了」这类半截状态。

真要补，顺序是：`Snapshot` 加 `roleId` → `restore` 里不一致就 `RoleUtils.changeRole`
→ 再逐个回滚角色状态（血次数/继承记录/皮肤/假名/妖姬形态）→ 还要定「窗内被拉起的人，回溯后尸体要不要回来、
次数还不还」。目前**未做**，语义是「回溯撤回位置与物资，不撤回阵营变化」。

### 11.7 门禁池扩容：运行时名册 + 通用桥（2026-11-01 第七轮）

小鱼原话（m01131）：「可以接入，有两个技能的角色，随机抽取其中一个技能，意思是都接入，但使用的时候，
在这个角色抽一个技能」。前置调查是 m01016 让我查 `vanilla_override` / `habitrain_core` 的那一轮。

#### 11.7a 为什么不能再按源码数池子

- 线上整合包的 `mods\` 里除了 StarRailExpress 还有 `vanilla_override-1.1.0`（Mike 的「原版职业修改」，
  用 v2 的 `ReplacementDefinitions` 替换原版角色定义，并新增 Stalker / Delayer / Mercenary / UndeadLord /
  Creeper / BloodFeudist 六个角色）、`habitrain_core-2.0.26`（自带 12 个 `habitrain_core:*` 角色）、
  `habi_role_port`、`qihai`、`cyanwathe`、`timegap` 等扩展。
- 服端实测 `config\starrailexpress-spawninfo.json` 已有 **214 条**，且 **`vanilla_override:` 前缀 0 条**
  —— 它替换时沿用原 id，所以按 id 判断的门禁仍然有效；但它的技能改写（`executioner.retarget` 等）
  不经过模仿者那 18 个 `execute` 分支。
- 结论：池子必须按**运行时 `TMMRoles.ROLES`** 算。为此新增 `/xiaoyu roles`（OP 2）→ 导出
  `config\xiaoyu-roles.txt`：全表（`id / innocent / vigilante / killerTeam / skills / unlocked / inheritable`）
  + `# POOL` + `# UNLOCKED_BUT_EXCLUDED` + 统计行。实现 `admin\RoleCensusDump.java`，命令挂在
  `XiaoyuAddon#registerDispatchTerminal` 的 `xiaoyu` 根命令下。
- 2026-11-01 实跑结果（归档 `docs\roles-runtime-2026-11-01.txt`）：
  **total 260 / innocent 108 / innocent&!vigilante 83 / withRoleSkill 92 / unlocked 19 / inheritable 19**。
  19 个池子 = 模仿者白名单 18 + 女仆，且**全部是好人非警长**（白名单里没有警长，与口径吻合）。

#### 11.7b 三条注册通道

| 通道 | 适用 | 做法 |
|---|---|---|
| 模仿者分支 | 官方 18 个白名单 | 什么都不用做（`ImitatorSkillRegistry`） |
| 自写适配器 | 白名单外、要自己写施放 | `InheritedSkills.register(...)`（女仆时停） |
| **通用桥** | 已注册在官方统一管线、但不在白名单 | `InheritedSkills.bridge(roleId)`，施放时直接调它自己的 handler |

通用桥的三个关键点（都是踩过才知道的）：

1. **只存 id，不存 `Definition`**：`bootstrap()` 跑在我们的角色注册链上，那时别的 mod 可能还没把技能
   注册进 `RoleSkill`；存 Definition 会拿到空表并**静默失效**。所以施放时才 `RoleSkill.getDefinitions(id)`。
2. **过滤 `modeSwitch`**：那是 V 键切形态的开关，替玩家「按一下」没有意义（归途旅人的
   `return_traveler_toggle_mode` 就被这条滤掉）。
3. **冷却跟着抽中的技能走**：`cast` 的返回值从 `Result` 改成 `Outcome(result, cooldownTicks)`，
   多技能职业每次随机抽一个，冷却取那个技能的 `cooldownTicks()`，不能按职业写死一份。

其余实现细节：多技能职业用 `player.getRandom().nextInt(defs.size())` 每次随机；要选目标的技能
（占卜师、大妖精）用**准星自动选人**（8 格 + 方块遮挡裁剪 + 命中点最近），没瞄到人就失败、不扣符；
handler 抛异常一律 catch 成 `FAIL`（别人的代码不能让对局崩）；日志打 `[xiaoyu] 通用桥施放：玩家 职业 技能 结果`。

#### 11.7c 本轮接入的 14 个（全部好人非警长）

`habi_role_port:ant_man`(2 技能)、`habi_role_port:werewolf`、`habitrain_core:flower_girl`、
`habitrain_core:mike`、`habitrain_core:sin_gluttony`、`noellesroles:attendant`、
`noellesroles:fortuneteller`、`noellesroles:leather_pig`、`noellesroles:nun`、
`noellesroles:return_traveler`(2 技能)、`noellesroles:salted_fish`、
`th_magic_forest:kirisame_marisa`、`th_redhouse:daiyousei`、`timegap:time_slot`。

池子因此从 **19 → 33**（运行时口径）；另有 62 个「好人非警长但名下没有统一管线技能」
（旧式 `AbilityHandler` / 纯被动）要接得逐条写适配器，25 个好人警长按口径排除。

#### 11.7d 已知取舍与风险

- 通用桥依赖「handler 不检查施放者职业」。已核对 `attendant`（`AttendantHandler.openLight`）、
  `salted_fish` / `leather_pig` / `return_traveler`（只读自身组件）都没有职业校验；
  其余职业要实机确认，失败会在日志里留 `结果=false`。
- 依赖组件状态的技能在倒戈者身上可能天然失败（皮革噶疯魔要扣 150 金币，倒戈者没钱就只能吃失败提示）。
- `toggleable` 技能在桥上一律按「再按一次收招」处理（不写冷却）；但咸鱼晒太阳已整条移出池子，见 11.7e。
- **未实机验证**：14 条技能的实际可用性、准星选人手感、随机抽签的分布、倒戈者 HUD 冷却显示。
- 改动文件：`role\InheritedSkills.java`（三条通道 + `Outcome`）、`role\HuangThrallSkills.java`、
  `item\WanfaTalismanCopiedItem.java`（冷却改用 `Outcome`）、`admin\RoleCensusDump.java`（新）、
  `XiaoyuAddon.java`（`/xiaoyu roles`）。验证：`build` **927/927** 全绿。

#### 11.7e 咸鱼晒太阳：试过、按用户要求移除（2026-11-01 第八轮）

小鱼先要「晒太阳应该要做一个起来的方式」（m01188），做完后又要「那移除咸鱼这个」（m01310）——
池子里 `noellesroles:salted_fish` **已删除**，可复制/可继承从 33 回到 **32**，那条专门为它写的
`mixin\SaltedFishSunbatheMixin` 也一并删掉（本工程回到 9 个 Mixin）。

移除的原因（也是以后要不要重新考虑的判断依据）：

1. **它连「躺下」都要过职业判定**：官方 `SaltedFishPlayerComponent#useSkill` 第一段写死
   `if (!gameWorld.isRole(sp, SALTED_FISH)) return false;`（`SaltedFishPlayerComponent.java:118-121`），
   `serverTick` 里还有第二道（`:152-163`，职业不符立刻丢假尸体）。两条都不是事件、没有 public 入口，
   想放行只能用 `@Redirect` 去改官方方法体里的 `isRole` 返回值 —— 为一个技能加一个 Mixin，性价比太低。
2. **持符者躺下后收不了招**：晒太阳期间官方挂 `USED_BANED`，右键用不了物品；
   而万法符的「再右键一次收招」恰恰依赖右键 ⇒ 只能干等 80 秒自然结束。倒戈者走技能键不受影响，
   但两条途径行为不一致，体验是分裂的。
3. 它本来也是这一池子里唯一的开关型技能；删掉它，池子里就没有「躺下/站起」这类带身体状态的东西了。

**保留的部分**：`InheritedSkills.Outcome.toggle`（通用桥按 `definition.toggleable()` 填）与
`HuangThrallSkills` / `WanfaTalismanCopiedItem` 里对它的处理 —— 开关型技能不写冷却、万法符不消耗，
将来接新的开关型技能（比如某个 mod 的「开启后持续生效」能力）可以直接用，不用再改调度层。

验证：`build` **929/929** 全绿（删代码后仍通过，说明没有残留引用）；实机未验证删除后的池子（
应表现为：倒戈者/持符者拿到咸鱼 corpse 时**不可继承/不可复制**，`/xiaoyu roles` 的 `unlocked` 数少 1）。

### 11.8 小脑惩罚：三真剑的死因必须走官方白名单（2026-11-01）

- 现象（小鱼）：「警长应该有小脑惩罚，高小弟好像没加入」。
- 根因：`XiaoNaoHandler` 的 `OnTeammateKilledTeammate` 里，`isXiaoNaoReason(deathReason)` 是**按 path 的硬白名单**
  （`XiaoNaoHandler.java:116-160`，含 `scarlet_perception_sword`、`arrow`、`gun_shot`、`knife_stab`、`general_attack` …）；
  三真剑原来传 `SkinUtils.getItemTypeResourceLocation(this)`，path 是 `sanzhen_sword`，**不在表里**
  ⇒ `TeamKillViolationHandler.handle` 之前就 return，误杀好人照罚不误。角色侧本来没问题：
  `canXiaonao` 默认 = `canUseKiller || !isInnocent || isNeutrals`（`SRERole.java:1260-1261`），高小弟好人非中立 ⇒ `false` = 该罚。
- 修法（最终版，2026-11-01 上午二次调整）：**保留我们自己的死因** `SanzhenSwordItem.DEATH_REASON = xiaoyu:sanzhen_sword`，
  另加第 10 个 Mixin `mixin\XiaoNaoWhitelistMixin`：`@Inject(method = "isXiaoNaoReason", at = @At("HEAD"), cancellable = true)`
  命中这个 id 就 `setReturnValue(true)`。这样尸体提示读 `death_reason.xiaoyu.sanzhen_sword`（lang 两份已加「三真剑」），
  小脑/违规累计/配置开关仍全部走官方管线。
  - 中途试过的做法（已废弃）：把死因借成 `noellesroles:scarlet_perception_sword` —— 小脑能罚，但尸体提示/回放会显示成绯想之剑，玩家读不懂死因。
  - 为什么用 Mixin（AGENTS §6.2 要求说明）：`isXiaoNaoReason` 是普通静态工具方法、没有对应事件/API；
    自己复刻惩罚又要重写 `accidentalKillPunishment` 开关、OP 豁免、3 次违规累计与游客/家族/复仇者豁免，漂移风险更大。
- 校验：`build` **929/929**；jar 1,121,127 / `293FDF98`；`dist\` 与服端同哈希（`HASH OK`）；整合包待游戏退出后复制。
- 未实机：高小弟砍好人 → 自己是否被 `shot_innocent` 判死（还依赖 `NoellesRolesConfig.accidentalKillPunishment` 开着）；
  Mixin 的注入点是否在运行时命中（`isXiaoNaoReason` 若改签名会注入失败，需看启动日志有无 Mixin 报错）。

### 11.8b 万业真血「只能拉一个人」：`getShopEntries()` 可返回 null（2026-11-01 修）

**现象**：实机里荒拉起来第一个人正常，第二个人右键尸体**毫无反应**，也不报错。

**根因**：服端日志（`latest.log`）在第二次右键的同一毫秒给出：

```
[11:44:37] [Server thread/ERROR]: Failed to handle packet net.minecraft.class_2824@…, suppressing error
java.lang.NullPointerException: Cannot invoke "java.util.List.iterator()" because the return value of
  "io.wifi.starrailexpress.api.SRERole.getShopEntries()" is null
    at knot/net.xiaoyu.addon.role.WanyeBloodMechanic.tryBlood(WanyeBloodMechanic.java:165)
```

- `SRERole#getShopEntries()` 并非总是返回列表：实测 `noellesroles:veteran`（老兵）返回 **null**，而第一次成功那次的目标是 `Angler`（有商店）。
- 我们在「第五轮」把派发商品那段改成「无 null 守卫、直接遍历」⇒ 遇到 null 就 NPE。
- 这个 NPE 发生在 `UseEntityCallback` 里，被 Fabric 的包处理 `suppressing error` 吞掉：**服务端只留一行 ERROR，客户端什么提示都没有**，所以看起来像「技能没反应」，实际是主功能被附赠功能拖死了。

**修法**（`role\WanyeBloodMechanic.java`）：取商品整段 `try/catch` + null 守卫，失败只 `LOGGER.warn` 并按「没有商店」处理，刀与复活照常。

**教训（写下来免得再犯）**：

1. 官方 getter 不要假设非 null——尤其 `getShopEntries()`、`getDefaultItems()` 这类「可以不重写」的方法，null 与空表语义不同，但消费者要按同一个口径处理。
2. `UseEntityCallback`/`UseItemCallback` 这类回调里抛异常**不会冒泡给玩家**，只会变成一行 `suppressing error`。所有回调入口都应当自己 try/catch 并把失败转成可见反馈，否则用户只能报「没反应」。
3. 主功能与附赠功能要分开失败：复活是主，商品/技能是附赠，附赠失败不能回滚或阻断主功能。

**验证**：`build --no-daemon` → `RESULT: 929/929 checks passed`；jar 1,121,302 / `6BEE5319`；`dist\` 与服端同哈希（`HASH OK`）。**未实机**：需服端重启后再测「连着拉两个人」。

### 11.5g 可复制 / 可继承角色写进介绍栏（2026-11-01，用户要求）

用户原话：「你把可复制或者可继承的角色写到介绍栏位」——玩家不该靠试错去发现「哪些能复制」。

**落了什么**：

- `assets\xiaoyu\lang\zh_cn.json` / `en_us.json` 的 `info.screen.roleid.gao_xiaodi`、`info.screen.roleid.huang`、`info.screen.roleid.huang_thrall` 三处介绍，各加一段【可复制/可继承的角色·共 32 个】，把池子里 32 个角色按中文/英文名逐一点名列出来（顺序：模仿者白名单 18 个 → 女仆咲夜 → 通用桥 13 个）。
- `info.screen.roleid.huang` 同时把「目标必须属于可继承技能池」这段**改回现在的口径**：复活只看「平民阵营、非警长、仍旁观」，技能继承才看池子（第四轮把复活门槛放宽后，这段介绍一直没跟上）。
- `role\InheritedSkills.java` 在 `BRIDGE_ROLE_IDS` 后面留了显式警告注释：改池子必须同步这三处文案。

**为什么是写死文案、不是运行时渲染**：`SRERole#getDescription()` 只返回 `Component.translatable("info.screen.roleid.<path>")`（`SRERole.java:1641-1648`），介绍栏 `RoleIntroduceScreen` 只是 `font.split(...)` 换行 + 滚动（`:1343` `textW`、`:1374` 附近的 `lines`），**没有可以插入动态文本的钩子**。要动态就得再写一个 Screen 的 Mixin，为一份两天才改一次的名单不值当。

**代价（已经知道会有的坑）**：名单写死 ⇒ 以后改 `InheritedSkills` 池子（加 `bridge(...)` / 加模仿者白名单 / 加 `EXTRA`）时，这三处文案会与实现脱节。约定：**改池子的同一次提交里必须同步文案**，注释与本节都写了这条。

**验证**：`build --no-daemon` → `929/929`（i18n 断言会检查新文案键存在，但**不会**检查名单内容是否与池子一致，这条只能靠人）；jar 1,122,000 / `6D5D349D`；`dist\` 与服端同哈希（`HASH OK`）；整合包未复制（游戏在跑）。

### 11.8c 万业真血「商店里的东西一件都没发」：商店是三路解析的（2026-11-01 修）

**现象**：小鱼实机（客户端日志 `2026-11-01-7.log.gz`，12:52～13:03）连着拉起 `Alchemist`/`Accountant`/`Mike`/`Fortune Teller`/`Attendant`/`Return Traveler`，每人都只有一把刀，**商店商品一件没给**（`Cake Maker` 那次也一样）。

**根因**：发包前我们只问了角色的**覆写**，而官方的「这个角色有哪些商品」是三路解析的 —— `io.wifi.starrailexpress.game.ShopContent#getShopEntries`（`ShopContent.java:116-134`）：

```java
final var shopEntries = sreRole.getShopEntries();
if (shopEntries != null)            result = shopEntries;                 // ① 角色覆写（少数）
else if (customEntries.containsKey(role)) result = customEntries.get(role); // ② RoleShopHandler 注册的一大票
else if (sreRole.canUseKiller())    result = getDefaultKnifeEntries();      // ③ 杀手默认刀包
```

- `SRERole#getShopEntries()`（`SRERole.java:1105-1108`）默认 `return null`，只有 `NostalgistRole`/`FoolRole`/`SeekerRole`/`RepairRole`/`GamblerRole`/`RainbowCreeperRole`/`UndeadLordRole`/`MountainRoles`/部分东方角色等**少量**类覆写它。
- 绝大多数「有商店」的角色是靠 ② `ShopContent.customEntries` 注册的：`RoleShopHandler.java` 里近百条 `customEntries.put(...)`，其中就有**蛋糕师**（`:2324`）、**飞行员**（`:3109`）、**潜水员**（`:3155`）、**大妖精**（`:2107`）、**播音员**（`:2195`）、**老爷爷**（`:2230`）、**忍者**（`:2298`）、**厨师**（`:2308`）等平民角色。
- 我们按 ① 去取 ⇒ 这些角色的 `getShopEntries()` 都是 `null` ⇒ 商品表空 ⇒ 一件不发。**「没商店」和「商店在 customEntries 里」被当成了同一件事。**

**修法**（`role\WanyeBloodMechanic.java`）：改用官方解析器 `ShopContent.getShopEntries(original.identifier())`，三路都覆盖；仍保留 `null` 守卫与 `try/catch`（附赠功能不能拖死复活），并加一行诊断日志：

```
[xiaoyu] [荒] 万业真血：<role id> 的商店商品解析出 N 件（各发一份）
```

**取商品的语义**：`entry.stack().copy()` + `setCount(1)`，空栈跳过；`canDisplay/canBuy` 这些**运行时**限制不参与（这是「送同款」，不是「替他买」）。

**教训**：

1. 读官方"我有什么"之前先找**解析入口**（`ShopContent.getShopEntries`），别直接调角色对象上的 getter —— 官方的默认实现经常是"没覆写就 null/空"，真正的表在别处（`customEntries`、`RoleInitialItems.INITIAL_ITEMS_MAP` 都是这个套路）。
2. 这类「空表」的坑不会报错，只会静默少做一件事；所以给附赠功能加一行数量日志，实机一对就清楚。

**验证**：`build --no-daemon` → `RESULT: 929/929 checks passed`；jar 1,122,136 / `77FB9D67`；`dist\`、客户端整合包、服端三处同哈希（服端 `HASH OK`）。**未实机**：需重启后再拉一个「有商店」的平民（蛋糕师/飞行员最好认），看是否每样各一件、且日志里件数 > 0。

---

## 11.9 临时换职业施放（2026-11-01「方案 A」）

### 11.9a 为什么「按了没反应」

`InheritedSkills` 借的是**别人写好的技能实现**（别人的 `RoleSkill.Definition.handler()`）。借来的 handler 有三类硬依赖，对应三种必坏的技能：

| 类型 | 代码长什么样 | 结果 |
|---|---|---|
| ① 自检职业 | `if (!gameWorld.isRole(sp, SALTED_FISH)) return false;` | 施放者不是那个职业 → 立刻 false |
| ② 依赖自身组件状态 | 读写 `XxxPlayerComponent`，而那套状态只在自己当该职业时被 tick 维护 | 读到初始值 → 半途而废 |
| ③ 不在 `RoleSkill` 通道 | 旧式 `AbilityHandler` 的 `isRole` if 链 / 客户端 `ModPacketsReciever` 发包 | 无论怎么调都碰不到 |

官方模仿者只认 18 个职业、并给每个职业手写一个 `executeXxx` 分支，正是 ①③ 没有通用接口的证据。

### 11.9b 做法：同一调用栈里换职业，不 sync

`SRERoleWorldComponent.addRole(UUID, SRERole, boolean sync)` / `removeRole(UUID, boolean sync)` 只是内存 map 操作，`sync=false` **不向客户端广播**：

```java
SRERole before = roles.getRole(player);
roles.addRole(player.getUUID(), source, false);   // 换成技能来源职业
try { return castAs(player, roleId, text); }      // 此时 isRole(...) 全部通过
finally { /* 换回 before（或 removeRole） */ }     // 换回也必须 false
```

- 客户端全程无感知，HUD 不闪，也不会触发 `ModdedRoleAssigned` 的初始化物品/技能。
- 换回放在 `finally`：别人的 handler 抛异常也不能把玩家永久留在别人的职业上。
- `before == source` 时直接施放，不做无意义交换。

### 11.9c 能救什么、救不了什么

- ✅ ①类（自检职业，典型是「晒太阳」）：换职业后自检通过。
- ⚠️ ②类里的**持续型/延迟型**：换回之后，原职业组件会把这些状态判成「不是我的」而清掉（窗口、倒计时、由该职业 tick 维护的形态）→ 仍要单独写适配器。
- ❌ ③类：走 `ModPacketsReciever` 客户端包的技能根本不经 `RoleSkill`，换职业也碰不到。
- 副作用可控：施放瞬间若 handler 里读「我是谁」会读到源职业（这正是目的）；换回后一切照旧。

### 11.9d 验证与未实机

- `build --no-daemon` → `RESULT: 929/929 checks passed`；jar 1,122,511 / `781E7E66`。
- `dist\` 已更新；服端 `sftp_put -Backup -VerifyHash` 见 `HASH OK`（local/remote 同为 `781E7E66…`）。
- 客户端整合包**未覆盖**：当时 Minecraft 客户端在运行（PID 7832，13:12:44 启动），关游戏后才能复制。
- **未实机**：换职业施放对手感/冷却/客户端显示的影响完全没验证；需要实机重点看：① 之前「按了没反应」的那些技能现在能不能放；② 放完职业有没有真的换回来（`/xiaoyu roles` 或直接看身份面板）；③ 有没有客户端侧身份闪烁。


---

### 11.10 万业真血改「不换职业、只改阵营判定」（2026-11-01 第八轮定案，方案 B）

#### 11.10a 用户原话

> 用B. 不换职业，只改"阵营判定"吧，这样应该更好一些，然后是符的可以用瞬间切换

即：**荒的万业真血走 B**（保留被拉起者的原职业，只把他算作杀手一侧）；**万法符继续走 A**（瞬间换职业施放、立刻换回，见 §11.9）。

#### 11.10b 为什么换职业这条路必须放弃

- 阵营与技能表挂在**同一个** `SRERole` 对象上：`isInnocent / canUseKiller / isNeutralForKiller` 是字段，`RoleSkill` 的技能表也是按角色对象登记的（`UNIFIED_SKILLS.put(role, list)`）。
- 所以「换一个杀手中立角色」= 连他原本的技能表一起换掉。用户实测：被拉起的人立刻失去自己的主动技能，和「拉起同伴继续打」的意图正好相反。
- 方案 A（临时换职业施放）只解决「别人的 handler 自检职业」，解决不了「他自己要一直拥有那些技能」，所以荒这一步必须走 B。

#### 11.10c 做法：一张名单 + 六个读取点

| 文件 | 作用 |
|---|---|
| `role\Traitors.java`（新） | 进程级 `Set<UUID>`：`mark / isTraitor / size / clear` |
| `mixin\TraitorFactionMixin.java`（新） | `@Mixin(SREGameWorldComponent.class)`，七个 `@WrapMethod` + 一段「故意不包 `canIncreaseSurvivingKillers`」注释：`canIncreaseSurvivingInnocents`→false、`isKillerTeam(UUID)`/`isKillerTeam(Player)`/`isKillerTeamStatic(Player)`→true、`isInnocent(UUID)`/`isInnocent(Player)`→false、`canSeeKillerTeammate`→true、`canPickUpRevolver`→false |
| `mixin\TraitorXiaoNaoMixin.java`（新） | `@Mixin(SRERole.class)` 的 `canXiaonao` HEAD：凶手在名单里就返回 true（免小脑） |
| `role\WanyeBloodMechanic.java` | 删 `changeRole` 与「继承之力」授予，改 `Traitors.mark(dead)`；刀 + 商店赠品保留 |
| `role\AddonRoundCleanup.java` | `fullSweep` 加 ⓪c：`Traitors.clear();`（静态表进程级，不清会带到下一局） |

为什么小脑改在 `SRERole#canXiaonao` 而不是 `GameMode`：`GameMode.java:664-668` 用 `killerRole.isInnocent() && victimRole.isInnocent()` 判「友军击杀」并发事件，改那里要 `@Redirect` 事件调用点，脆且容易漏分支；`canXiaonao` 是官方既有的豁免口（`XiaoNaoHandler.java:85-86` 就在查它）。

#### 11.10d 仍然按角色对象算的地方（已知差异，属设计取舍）

| 位置 | 表现 | 处理 |
|---|---|---|
| 客户端结算画面 `RoundTextRenderer.java:295-340` | 按 `isInnocent / isVigilanteTeam / canUseKiller` 分栏，倒戈者仍排在好人那栏 | **已改**：客户端按名单替换 `lastRole` 条目，见 §11.10h |
| 身份面板 / `getRole()` | 显示原职业 | 设计如此（保留技能的前提） |
| `AlivePlayerRoleTeamInfo` 的 killer/neutral 计数 | 仍按角色算 | 不影响胜负（胜负只看 `canIncreaseSurviving*`） |
| 直接读 `role.canUseKiller()` 的客户端分支（如部分本能高亮） | 倒戈者在那一处仍按好人算 | 发现再补，暂不动 |

#### 11.10e 验证与未实机

- `build --no-daemon` → `RESULT: 928/928 checks passed, 0 failed`、`BUILD SUCCESSFUL in 40s`（本轮的校验条目从 929 变 928，属文案/源码联动变化，以本次输出为准；无 failed）。
- jar `1,125,699` 字节 / `78BDFDD5…`；`dist\`、客户端整合包、服端三处一致（服端 `sftp_put -Backup -VerifyHash` 见 `HASH OK`，复制时无 java 进程）。
- **未实机**，需要重点看三件事：① 倒戈者与杀手是否同胜负（留最后一个好人被杀时看结算）；② 他误杀好人还会不会被小脑惩罚（应该不罚）；③ 杀手本能里能否互相看见（`canSeeKillerTeammate`）。

#### 11.10f 遗留

- `xiaoyu:huang_thrall`（倒戈者）与技能「继承之力」**保留注册但不再由万业真血赋予**，文案已标注「旧版角色」；保留是为了不动 spawninfo 与既有文案断言，将来若要彻底删，需同步 `AddonSpawnInfoConfig` 与两条角色文案。
- 中英文案已改口径：`info.screen.roleid.huang`、`star.settings.role.huang`、`message.xiaoyu.huang.blood_announce`、`message.xiaoyu.huang.blood_target_self`、`info.screen.roleid.huang_thrall(.simple)`。
#### 11.10g 商店赠品：保留（15:36 用户更正）

- 我一度按「保留职业后商店照常能买，赠品不用给」删掉了 `WanyeBloodMechanic` 的赠品段；用户随即更正「还是要给的，我说错了，不用删」→ 整段（`ShopContent` 三路解析 + null 守卫 + 每样一件 + 发商品）原样恢复，中英文案也改回「原职业有商店则每样商品给一个」。
- 结论口径：**刀保底 + 有商店每样一份 + 商店本身仍可用**；再叠方案 B 的「保留职业」。
- AGENTS §6.2 的 Mixin 计数同步为 **19 个**（common 9 / client 10）。

#### 11.10h 倒戈者的客户端表现 + 小脑榜（2026-11-01 用户要求：结算分栏要改）

##### 为什么需要同步包

`Traitors` 是**服务端**的进程级 `Set<UUID>`。`TraitorFactionMixin` 是 common mixin，客户端也会加载，但客户端那份集合永远是空的 ⇒ `SREClient.gameComponent.isKillerTeam(...)` 在客户端仍返回 false，本能高亮、杀手互隐形、结算名单全都不对。所以加了名单同步：

| 文件 | 作用 |
|---|---|
| `network\TraitorListS2C.java`（新） | `record TraitorListS2C(List<UUID> ids)`，payload `xiaoyu:traitor_list`，手写 `StreamCodec`（`writeVarInt(size)` + 逐个 `writeUUID`），只带 id 不带职业 |
| `role\Traitors.java` | 加 `snapshot / replaceAll / sync(MinecraftServer) / registerJoinSync()`；`sync` 遍历在线玩家 `ServerPlayNetworking.send`，`registerJoinSync` 在 `ServerPlayConnectionEvents.JOIN` 补发（中途进服/重连也能拿到） |
| `network\AddonNetworking.java` | `PayloadTypeRegistry.playS2C().register(TraitorListS2C.ID, ...)` |
| `client\TraitorRosterClient.java`（新） | 收包 `Traitors.replaceAll`、断开连接 `Traitors.clear()`、每 tick 修 `RoundTextRenderer.lastRole` |
| `role\WanyeBloodMechanic.java` | `Traitors.mark(dead)` 之后立刻 `Traitors.sync(dead.getServer())` |
| `XiaoyuAddon.java` | `registerViaHabitrain()` 里 `Traitors.registerJoinSync()` |

##### 结算分栏怎么改的（不碰源 Mod 的渲染逻辑）

`RoundTextRenderer` 的分栏读的是**角色对象**，而角色对象是按职业共享的 —— 直接改它的 `isInnocent` 会把同职业的其他玩家一起改掉。所以改成**按 UUID 换引用**：结算名单的数据源 `RoundTextRenderer.lastRole` 本身是 `UUID → SRERole`，客户端每 tick 把倒戈者那条换成合成角色：

```java
new NormalRole(original.identifier(), original.getColor(), false /*isInnocent*/,
               true /*canUseKiller*/, original.getMoodType(), original.getMaxSprintTime(),
               false /*isNeutrals*/)
```

id / 颜色 / 心情 / 体力条都沿用原职业 ⇒ 结算里名字和颜色不变，只是落进杀手那一栏（分栏条件见 §11.10d 表里的 `:292-336`）。`NormalRole` 的 7 参构造器顺序与 `setNeutrals(!canUseKiller && !isNeutralsArg)` 这层逻辑已用 `javap` 核对过。

##### 小脑榜会不会受影响（查了整合包里的 `Train double-kghua-2.1.0.jar`）

- **归属**：小脑榜在 `Train double-kghua-2.1.0.jar` 里（`fabric.mod.json` 的 id 是 `western_cowboy`、name「Train double-kghua」、版本 `3.4.53`、作者 kghua）。这个 jar 装了两套东西：`com.cowboymod.*`（西部牛仔/典狱长）与 `com.kghua.npcai.*`（NPC 客服 + 小脑榜）。
- **方块与数据**：`com/kghua/npcai/block/CerebellumBoardBlock` + `CerebellumBoardBlockEntity`、`client/renderer/CerebellumBoardRenderer`、`data/CerebellumStorage` / `CerebellumDetailStore` / `CerebellumSettings($Mode)`、`service/CerebellumService`、`network/{Export,Save,Sync}Cerebellum*Packet`、`webbridge/handlers/CerebellumHandler`；资源 `assets/western_cowboy/blockstates|cerebellum_board*.json`；文案 `block.western_cowboy.cerebellum_board`「小脑榜方块(3×4)」等 5 种尺寸 + `cerebellum_board_becerebellumed`「被脑榜方块(5×7)」。
- **判定链**（反编译 `com/kghua/npcai/server/DeathEventHandler#onPlayerKilledPlayer`）：拿 `SREGameWorldComponent.KEY` → 调 `isKillerTeam(killer)`、`isKillerTeam(victim)`、`isInnocent(killer)`、`isInnocent(victim)`；**两边都是杀手**或**两边都是好人**才算 teamkill → `CerebellumStorage.incrementDeathCount` + `incrementCerebellumScore` + `CerebellumDetailStore.add(..., "KILLER_TEAMKILL"/"KILLER_TEAMKILL_GRENADE")`。还有 `hasLoverModifier`（情人豁免）、`PlayerPendingTracker.recordXiaoNaoVictim`、`isCerebellumTrackedMode(gameMode)` 模式门、`CerebellumSettings.Mode` 三档（`WRONG_KILL_INNOCENT` / `KILLER_TEAM_KILL_NO_GRENADE` / `KILLER_TEAM_KILL_GRENADE_ONLY`），以及它自己那套记分板 `kgxnbang` / `kgxnbang_punish` / `kgxnbang_becerebellumed`（结算时还有 `settlePenalty` + `changeRole` 惩罚路径）。
- **影响**：改之前（倒戈者保留好人职业）`isInnocent(killer)=true`、`isInnocent(victim)=true` ⇒ 倒戈者杀好人会被记一次 `KILLER_TEAMKILL`，还会累计它那套小脑分与死亡计数（我们只豁免了 SRE 的 `canXiaonao`，豁免不到这个 mod 的记分）。
- **修法**：`TraitorFactionMixin` 再加两个注入，让 `SREGameWorldComponent.isInnocent(UUID)` / `isInnocent(Player)`（`:570` / `:574`，全服唯一的按玩家阵营查询口）对倒戈者返回 `false`。配合已有的 `isKillerTeam(...)→true`，`kghua` 那边两个组合都不成立 ⇒ 不计榜、不加分、不触发它的惩罚。
- **残余（如实记）**：
  1. `GameMode.java:641-659` 的官方统计 `incrementTotalTeamKills()` 读的是**角色对象**，倒戈者杀好人仍会 +1（只影响 SRE 统计面板，不影响小脑榜/惩罚）。
  2. 倒戈者现在算「杀手侧」，所以**真杀手杀倒戈者**在 kghua 眼里是「杀手杀杀手」的 teamkill，会被记一条；同理倒戈者杀真杀手也会记。这是「他属于杀手侧」的直接后果，不是我们的判定错误 —— 如果实测觉得吵，再单独加方向判定。
  3. 结算分栏只修了 `RoundTextRenderer`；身份栏、轮换界面等仍按原职业显示（保留职业的必然结果）。

##### 名单的跨局清理（2026-11-01 用户追问「对局结束会清一次吗」）

`Traitors` 是进程级静态表，不清会串局。现在分工是**两端不同时机**：

| 时机 | 服务端 | 客户端 |
|---|---|---|
| 对局结束（`fullSweep` ⓪c） | `Traitors.clear()` | **不清**（结束画面还要用，见下） |
| 下一局开始（`AddonRoundCleanup.tick` 的 `running` false→true 边沿） | `Traitors.reset(server)` = `clear()` + 广播空名单 | 收包 `replaceAll(空)` ⇒ 立即清空 |
| 中途进服 / 重连 | `registerJoinSync` 补发当前名单（名单为空则跳过） | 本地本是空，收到即同步 |
| 断线 | — | `ClientPlayConnectionEvents.DISCONNECT` 里 `clear()` |

**为什么结束时不推空名单**：结算分栏靠客户端那份名单把倒戈者排进杀手栏，而这一屏在对局结束后才显示；结束那一刻就推空包，倒戈者会当场「跳回」好人栏。所以服务端先清（之后没人再用它算胜负），客户端留到下一局开始。

**为什么必须在开局清**：同一批人留在服务器里时，下一局客户端的 `isKillerTeam(Player)`（本能高亮、杀手互隐形）会沿用上一局判定，`TraitorRosterClient` 也会把好人排进杀手栏。

改动三处：`role\Traitors.java` 加 `reset(MinecraftServer)`（`clear()` + `sync()`）；`role\AddonRoundCleanup.java` 加 `wasRunning` 字段与 `running` 上升沿调用；`fullSweep` ⓪c 注释写明「这里故意不 `sync`」（防以后有人顺手补同步把结算分栏改坏）。

验证：`build --no-daemon` → `RESULT: 928/928 checks passed`、`BUILD SUCCESSFUL in 38s`。**未实机**：连打两局看第二局本能/隐形判定是否干净、第一局结算分栏是否仍把倒戈者排在杀手栏。

##### 显示层：客户端角色副本（2026-11-01 用户实机反馈「没放成杀手中立」）

用户 m02701 报：被拉起后「没有杀手中立、没有杀手直觉、还有体力条、左上角阵营还是绿色、回放/结算不在中立栏」，但服端日志证明标记与同步都成功（`[荒] 万业真血：noellesroles:locksmith 的商店商品解析出 3 件`、`[荒] 倒戈者名单已同步：1 人`、`加入杀手侧（保留职业 noellesroles:locksmith）`）。

根因：**服务端判定全改了，但客户端表现读的是角色对象**，而角色对象没变（方案 B 的必然结果）。四处读法：

| 表现 | 读的是 | 位置 |
|---|---|---|
| 杀手直觉 | `role.canUseInstinct()` | `SREClient.isInstinctEnabled()`（`SREClient.java:1389-1403`） |
| 体力条 | `role.getMaxSprintTime()` ≠ `Integer.MAX_VALUE` 就画 | `StaminaProvider.getMaxStamina(Player)`（`:43`）、`StaminaRenderer.java:79` |
| 左上角阵营 / 杀手特性 | `getRole(player).canUseKiller()` | `SREGameWorldComponent.canUseKillerFeatures(Player)`（`:566`），被 `SREClient.updateHudApiCache` 缓存成 `cachedKiller`（`:1437`） |
| 结算/回放分栏 | `isInnocent / isNeutrals / canUseKiller` | `RoundTextRenderer`（上轮塞进杀手栏，用户要的是中立栏） |

修法是给客户端造一份**显示副本**，只在客户端有效：

1. `client\TraitorDisplayRole.java`：`IdentityHashMap<SRERole,SRERole>` 缓存 + `copyOf(original)`。
   `new NormalRole(id, color, isInnocent=false, canUseKiller=false, mood, Integer.MAX_VALUE, isNeutralsArg=false)`
   —— `canUseKiller` **故意留 false**（改 true 会把客户端商店切成杀手货架，用户明确说杀手商店不用），
   `NormalRole` 构造器内部 `setNeutrals(!canUseKiller && !isNeutralsArg)` 因此为 `true` ⇒ 落进中立栏；
   再 `setNeutralForKiller(true)`、`setCanUseInstinctAndNightVision(true)`、`setCanSeeTime(true)`。
   `identifier()` 保持不变 ⇒ 技能 HUD 仍按 id 查到原职业技能（`RoleSkill.getDefinitions` 内部按 id 查表）。
2. `mixin\client\TraitorDisplayRoleMixin.java`：`@Mixin(SREGameWorldComponent.class)`，在 `getRole(Player)` / `getRole(UUID)` 的 `RETURN` 处，`world.isClientSide()` 且 `Traitors.isTraitor(...)` 就换成副本。
3. `client\TraitorRosterClient.java`：结算名单也改用 `copyOf`（落中立栏），断线时 `TraitorDisplayRole.clear()`。

踩坑：`SRERole` 是 **abstract**，`new SRERole(...)` 编译不过（`SRERole是抽象的; 无法实例化`），必须用 `NormalRole` 的 7 参构造器。

验证：`build` `928/928`；jar `1,130,440` / `C41BBB…`；`dist\`、服端 `HASH OK` 一致。**未实机**：客户端整合包当时没覆盖（游戏在跑），本能/体力条/阵营/结算四处的实际显示待小鱼退游戏覆盖后再验；若左上角仍显绿色，说明那个界面读的是 `role.getColor()`，需要把副本的 `color` 也改掉。

##### 友军击杀统计也要去掉（2026-11-01 用户追加）

官方 `GameMode#killPlayer` 判友军击杀只看角色对象（`GameMode.java:664`：`killerRole.isInnocent() && victimRole.isInnocent()`）。倒戈者保留原职业 ⇒ 角色层面就是「好人杀好人」⇒ `isTeamKill = true`，紧跟的 `incrementTotalTeamKills()` / `incrementTeamKillsAsRole()` 各 +1（`GameMode.java:669-673`）。这是纯统计，不影响胜负、小脑榜或惩罚，但玩家会在统计面板里多出并不存在的「友军击杀」。

修法：新 `mixin\TraitorTeamKillStatMixin.java`

- `killPlayer` 的 `HEAD` / `RETURN` 各一个 `@Inject`，用 `LinkedList<Player>` 记本次凶手（**用栈**：事件回调里可能嵌套 `killPlayer`，小脑杀人就是这条路），`HEAD` 时 `addFirst`、`RETURN` 时 `removeFirst`；
- 两个 `@Redirect` 拦 `PlayerStats;incrementTotalTeamKills()V` 与 `PlayerStats$RoleStats;incrementTeamKillsAsRole()V`，凶手在 `Traitors` 名单里就跳过，否则照旧调用。

**故意不拦** `OnTeammateKilledTeammate` 事件：它只有两个监听方（`XiaoNaoHandler`、`LeatherPigPlayerComponent`），前者已被 `TraitorXiaoNaoMixin` 豁免、后者读的是受害者职业；多拦一处反而以后更难对齐。

代价（可接受）：`isTeamKill` 仍为 `true`，所以 `ProgressionDataManager.onPlayerKillDifferentTeam` 这条「击杀不同阵营」进度不会触发——只影响进度任务，不影响任何判胜负/身份的链路。

验证：`build --no-daemon` → `928/928`；jar `1,132,013` / `D106470E…`；`dist\`、服端 `HASH OK`。`javap` 已确认 `PlayerStats$RoleStats#incrementTeamKillsAsRole()` 存在。**未实机**：要小鱼重启服端后再打一次「荒拉起的人杀好人」，看统计面板的友军击杀是否还是 0。

##### 冲刺体力：倒戈者改成无限（2026-11-01 用户追问「变阵营后我体力是无限的吗」）

这是个**两端不一致**的坑：

- 客户端体力条读 `StaminaProvider#getMaxStamina`（`:43`），`== Integer.MAX_VALUE` 才不画；显示副本已经给了 `Integer.MAX_VALUE` ⇒ 不画条。
- 但真正的限制在 `PlayerEntityMixin#tmm$limitSprint`（`aiStep` 头部，`src\main\java\io\wifi\starrailexpress\mixin\entity\player\PlayerEntityMixin.java:128-167`），它读 `role.getMaxSprintTime(player)`，**客户端与服务端都会跑**。服务端拿的是真实职业（锁匠的有限值），跑到时限就 `setSprinting(false)` ⇒ 「客户端看着无限、服务端到点把你掐停」。

修法：`mixin\TraitorXiaoNaoMixin` 加第二个 `@Inject`，命中 `getMaxSprintTime(Lnet/minecraft/world/entity/player/Player;)I` 时对倒戈者返回 `Integer.MAX_VALUE`（与杀手侧规则一致：官方那段见到 MAX 就直接 `return`，不扣体力也不掐冲刺）。这样客户端副本、客户端 HUD、服务端限制三处统一。

验证：`build` `928/928`；jar `1,132,239` / `5FE684D5…`；`dist\`、服端 `HASH OK`。**未实机**：倒戈者连续冲刺是否真不减速。

##### 倒戈者的「杀手侧」细则：不能捡枪 + 不吃心情（2026-11-01 用户实测报的两个问题）

用户 m02916：「第一个被复活的属于杀手中立，是不能捡到枪的，第2个能被 san 值影响，也就是做任务会恢复的那个值，杀手，中立，杀手中立应该是不影响的」。

**① 不能捡枪**

官方唯一的判定入口是 `ItemEntityMixin`（`src\main\java\io\wifi\starrailexpress\mixin\entity\item\ItemEntityMixin.java:108`）里的 `SREGameWorldComponent#canPickUpRevolver(player)`（`:437`），它读 `role.canPickUpRevolver()`，而 `SRERole` 构造器里 `ableToPickUpRevolver = isInnocent`（`SRERole.java:1251`）—— 好人默认 true。倒戈者保留原职业 ⇒ 还能捡左轮。

修法：`mixin\TraitorFactionMixin` 再加一个 `@Inject(HEAD)` 到 `canPickUpRevolver(Lnet/minecraft/world/entity/player/Player;)Z`，命中名单返回 `false`。

**② 不吃心情 / san 值**

心情值在 `SREPlayerMoodComponent`，三个入口都先看 `role.getMoodType() == MoodType.REAL`：`getMood()`（`:223-231`，不是 REAL 返回 1）、`setMood(float)`（`:233-255`，不是 REAL 钉回 1）、`addMood(float)`（`:304-321`，不是 REAL 钉 1）。杀手是 `FAKE`、中立多为 `NONE`，天然免疫；倒戈者保留原职业（`REAL`）⇒ 做任务回心情、黑灯掉心情、低心情进抑郁全都作用到他。

修法：新 `mixin\TraitorMoodMixin.java`，`@Mixin(SREPlayerMoodComponent.class)` + `@Shadow @Final Player player`，命中名单时 `getMood()` 返回 `1f`、`setMood`/`addMood` 直接 `ci.cancel()`。客户端那份显示副本同时把 `MoodType` 换成 `FAKE`，让左上角直接走杀手那一套（不再是绿色好人心情）。

验证：`build --no-daemon` → `928/928`；jar `1,133,490` / `CA627503…`；`dist\`、服端 `HASH OK`。**未实机**：倒戈者能否捡起左轮、做任务后心情条是否不动、黑灯是否照常掉心情（预期：不动）。




#### 11.11 卡池回归模仿者白名单（2026-11-01 16:15 用户定案）

##### 11.11a 用户原话

> 卡池的和模仿者同步吧，也不要做什么切换职业了，都用模仿者的代码，我发现复制技能有很多bug，就是你之前给的3个问题，都找不到好的解决方案

对应我此前列的三类根因：① 借来的 handler 自己判断「施放者必须是这个职业」；② 技能依赖该职业组件 tick 维护的状态；③ 技能根本不走 `RoleSkill`（旧式 `AbilityHandler` if 链 / 客户端包）。这三类**没有通用解**，只能逐个写适配器 —— 用户决定不再为它们写补丁。

##### 11.11b 现在的池子

只剩两条来源，共 **19 个**：

| 来源 | 数量 | 说明 |
|---|---|---|
| 官方模仿者白名单 `ImitatorSkillRegistry.ALLOWED_ROLES` | 18 | 电报员 / 召回者 / 明星 / 退伍军人 / 广播员 / 运动员 / 斗士 / 小透明 / 大嗓门 / 歌手 / 故障机器人 / 钟表匠 / 药剂师 / 飞行员 / 画家 / 建筑师 / 会计 / 医生 |
| 自写适配器 `InheritedSkills.register(...)` | 1 | 女仆咲夜 时停（直接调 `TimeStopEffect.tryTriggerStart`，不依赖任何职业自检） |

删掉的两条：**通用桥 13 个**（蚁人 / 范海辛 / 卖花女 / Mike / 暴食·别兹卜 / 乘务员 / 算命大师 / 皮革噶的 / 修女 / 归途旅人 / 雾雨魔理沙 / 大妖精 / 时隙）与**临时换职业施放**（原方案 A）。

##### 11.11c 代码改动

| 文件 | 改动 |
|---|---|
| `role\InheritedSkills.java` | 删 `BRIDGED` / `BRIDGE_ROLE_IDS` / `bridge()` / `bridgeCast()` / `bridgeDefinitions()` / `aimTarget()`；`cast()` 去掉「换职业 → 调用 → finally 换回」的包壳（连同 `SRERoleWorldComponent` / `RoleSkill` / `SREAbilityPlayerComponent` 等 import）；`isUnlockable` = `EXTRA || ImitatorSkillRegistry.isImitatable`；`needsText` / `cooldownTicks` 同义简化。类注释改写成「只有模仿者白名单 + 自写适配器两种来源」。
| `assets\xiaoyu\lang\{zh_cn,en_us}.json` | 介绍栏池子 32 → 19（`info.screen.roleid.gao_xiaodi`、`info.screen.roleid.huang_thrall`）；名单口径改成「与官方模仿者白名单同步」；`info.screen.roleid.huang` 里「结算画面也会排在好人那一栏」改成「结算名单里已经按名单排到杀手那一栏」（§11.10h 的客户端改动）。 |
| `role\HuangThrallSkills.java`（继承之力） | 保留（`xiaoyu:huang_thrall` 是 legacy 角色，仍注册），但它用的 `InheritedSkills.cast` 现在只认 19 个池子。 |

##### 11.11d 影响与取舍

- 万法符可复制对象从 32 降到 19：以前那 13 个「桥接」角色按了会各种失败，现在**直接不可选**（右键提示「该角色不在复制对象内」），不会再出现「能贴符但放不出来」。
- 换职业（方案 A）整体移除：不再有「施放期间临时改玩家职业」的行为，避免与胜负判定/组件状态抢职业。
- 以后要加技能，只剩一条路：在 `InheritedSkills.bootstrap()` 里 `register(...)` 写一份适配器，**前提是背后有官方现成 API 且不依赖施放者职业**。

#### 11.12 倒戈者：细节三修 + 对局回放的中立栏（2026-11-01 18:00 前后）

##### 11.12a 用户口径（原话）

- 「官方 SRE 自己的 totalTeamKills 统计仍会 +1也去掉可以吗」
- 「所以变阵营后我体力是无限的吗」
- 「第一个被复活的属于杀手中立，是不能捡到枪的，第2个能被 san 值影响，也就是做任务会恢复的那个值，杀手，中立，杀手中立应该是不影响的」
- 「对局回放其实就是结束后，玩家聊天栏出现的回放功能，会记录一些事件等，那个里面会显示玩家阵营，能不能改被复活后，阵营栏变成中立，之前改的都是结束后的玩家会弹出的画面」

##### 11.12b 三处细则的读取点与修法

| 表现 | 官方读取点 | 修法 |
|---|---|---|
| 官方统计 +1 友军击杀 | `GameMode#killPlayer` 判 `isTeamKill` 后调 `PlayerStats#incrementTotalTeamKills` / `RoleStats#incrementTeamKillsAsRole`（`GameMode.java:671-672`） | `mixin\TraitorTeamKillStatMixin`：`HEAD`/`RETURN` 用 `LinkedList<Player>` 栈记本次凶手（事件回调会嵌套 `killPlayer`），两个 `@Redirect` 在凶手属于名单时跳过 |
| 还是会累体力、会停冲刺 | 客户端 `StaminaProvider#getMaxStamina`（`:43-60`）画不画条；真正限速在 `PlayerEntityMixin#tmm$limitSprint`（`aiStep` HEAD，`:128-167`，**两端都跑**，服务端拿的是真实职业） | `mixin\TraitorXiaoNaoMixin` 加 `getMaxSprintTime(Player)` 注入，名单内返回 `Integer.MAX_VALUE` |
| 能捡枪 | `ItemEntityMixin.java:108` → `SREGameWorldComponent#canPickUpRevolver`（`:437`）→ `role.canPickUpRevolver()`（`SRERole.java:1251` = `isInnocent`） | `mixin\TraitorFactionMixin` 加 `canPickUpRevolver(Player)` 注入返回 false |
| 会被 san 值影响 | `SREPlayerMoodComponent` 的 `getMood`（`:223-231`）/ `setMood`（`:233-255`）/ `addMood`（`:304-321`）都判 `getMoodType() == REAL` | 新 `mixin\TraitorMoodMixin`：`getMood` 返回 1，`setMood`/`addMood` 取消；客户端显示副本的心情改成 `FAKE`（左上角才会走 `renderKiller`，见 `HudMoodRenderer.java:129-136`） |

##### 11.12c 对局回放怎么分栏

- 回放数据在 `GameReplayManager`：`initializeReplay` / `updateRolesFromComponent`（`GameMode.java:313`，**只在开赛调一次**）把 `UUID → 职业 id` 写进 `currentReplayData.getPlayerRoles()`。
- 结束时 `generateReplay()` → `generateReplayFromData`（`GameReplayManager.java:917+`）按 id 查 `TMMRoles.ROLES` 分栏：
  `isInnocent()` → 平民栏（蓝）、`canUseKiller()` → 杀手栏、其余 `!isInnocent()` → **中立栏（黄）**。
- 所以「阵营栏」不是现算的，改玩家职业也不影响它 —— 必须改那份 `playerRoles`。
- 做法：`role\WanyeBloodMechanic` 拉起成功后 `SRE.REPLAY_MANAGER.currentReplayData.getPlayerRoles().put(uuid, HuangRoles.THRALL_ID.toString())`。
- 为了让 `xiaoyu:huang_thrall` 落进**中立**栏，同时把它的阵营声明从「杀手 + 中立 + 杀手中立」改成「中立 + 杀手中立」（`faction` 去掉 `killer()`，`buildThrall` 的 `canUseKiller` 与第 7 参都改成 `false`）；它是 legacy 角色、不会被随机刷出，改完只影响回放分栏。
- 残余：回放里他显示的职业名是「倒戈者」（不是原职业名），这是刻意的 —— 原职业 id 查回去必然落平民栏，二者不可兼得。

##### 11.12d 验证与未实机

- `build --no-daemon`：`928/928 checks passed`、`BUILD SUCCESSFUL`。
- jar `1,133,740` 字节 / `BEABCA50…`；`dist\` 已更新；服端 `HASH OK`（`local`/`remote` 同哈希）。
- **客户端整合包未覆盖**：当时两个 Minecraft 实例在跑（PID 17024 / 26864）。**必须先退游戏**再覆盖，否则可能得到损坏 zip。
- 未实机：回放中立栏、冲刺/体力条、捡枪、san 值、友军击杀统计。

#### 11.13 假世真界：只用一次 + 冷却没有读条（2026-11-02）

##### 11.13a 用户口径（原话）

- 「我在测试的时候发现回溯技能只能用一次，我设置了cd就是可以复用的」
- 「然后还有一个问题，现在cd怎么是提示的，能显示读条吗」

##### 11.13b 只用一次的原因：450 秒额外锁压过了 60 秒技能 CD

- 老实现是两段冷却：**没触发**时 60 秒（`RoleSkill.Builder.cooldownSeconds(FALSE_REALM_COOLDOWN_SECONDS)`，见 `GaoxiaodiRoles.java:96`）；**触发后** 450 秒（`GaoxiaodiRoleData.COOLDOWN_AFTER_TRIGGER_SECONDS`，在 `FalseRealmManager.finishRewind` 里写 `cooldownUntil`）。
- 450 秒 = 7 分半，大多数对局根本等不到 ⇒ 体感就是「整局只能用一次」。
- 修法：`COOLDOWN_AFTER_TRIGGER_SECONDS` 改成 **0**，触发后只吃技能自己的 60 秒 CD；代码里保留这条额外锁（>0 时生效），方便以后想加长冷却。

##### 11.13c 为什么之前「CD 只有文字提示、没有读条」

- 官方技能栏 `UnifiedSkillHud` 的冷却轨只读 `SREAbilityPlayerComponent$SkillState.cooldown`。
- 我们的 450 秒存在 `GaoxiaodiRoleData.cooldownUntil` 里，**官方冷却表是 0** ⇒ 技能栏一直显示「就绪」，按 G 才弹一行「还需 xxx 秒」（`message.xiaoyu.gao_xiaodi.false_realm_cooldown`）。这就是「cd 是提示的」。
- 两步修：
  1. `FalseRealmManager.finishRewind` 里，只要额外锁 > 0，就同时 `setSkillCooldown(GaoxiaodiRoles.FALSE_REALM_ID, extraTicks)` + `sync()`，让官方冷却表跟着走（以后恢复长锁也不会再出现「就绪但按不出来」）。
  2. 新 `client\FalseRealmCooldownHud.java`：屏幕底部中间、快捷栏正上方画一条 `132×6` 的读条（外框 + 底色 + 已回填部分 + 上方「假世真界 · 冷却 x.x 秒」），数据直接读客户端已同步的 `SkillState.cooldown`（比例用 `RoleSkill.getDefinitions(role)` 里 `cooldownTicks`），**不新开同步包**；非高小弟 / 就绪 / 开界面 / `hideGui` 时不画。

##### 11.13d 验证与交付

- `build --no-daemon`：`928/928 checks passed`、`BUILD SUCCESSFUL`。
- jar `1,136,975` 字节 / `CCB8BB6E…`；`dist\`、客户端整合包（当时无 java 进程，直接覆盖）、服端 `HASH OK` **三处一致**。
- 服端仍需小鱼在面板重启。
- 未实机：60 秒后能再次释放、读条回填、额外锁为 0 时不再弹「还需 xxx 秒」。


#### 11.14 「450 秒过了还是没效果」（2026-11-02 排查）

##### 11.14a 用户口径（原话）

- 「450 秒过了之后我在使用技能，还是没效果」

##### 11.14b 先取证：拿不到那一局的日志

- 服端 `/logs/latest.log`（34 KB）只有 `[Betel Nut Mod]` 每 5 分钟存档行，`假世真界|xiaoyu|高小弟` 零命中 —— 当天这个实例没跑过局。
- 本机两个客户端的 `latest.log` 最后写入都停在 11-01，当天没有任何一份被写过；`最新测试包（bug修复，优化，新角色` 实例里也零命中。
- 结论：那一局发生在别处（另一台机器/另一份客户端），只能按代码路径补观测点。

##### 11.14c 技能语义先对一遍（这是最容易「看起来没效果」的地方）

- 按 G **不是**立刻回溯，是「开 30 秒观测窗」（`GaoxiaodiRoleData.FALSE_REALM_WINDOW_TICKS = 20*30`）。
- 窗口里**有人真的阵亡**才触发 5 秒倒带；没人死，30 秒后只弹「观测结束，无事发生」（`message.xiaoyu.gao_xiaodi.false_realm_done`）。小脑（`SHOT_INNOCENT`）不算阵亡。
- 所以「按了一下没动静」= 窗开了但没死人，或窗根本没开（下面三条静默路径）。

##### 11.14d 修掉三条静默失败（以前完全没提示、也没日志）

`FalseRealmManager.start` 原来在这些分支直接 `return false`：

| 分支 | 现在 |
|---|---|
| 回合没在跑 | 记日志「施放被拒(回合未运行)」 |
| **会议中**（`MeetingManager.isActive()`）| 弹「假世真界：会议中无法开启」+ 记日志；以前窗会被下一 tick 的 `isWindowValid` 立刻作废，玩家只看到「按了没反应」 |
| `RoleData.getNullable(GaoxiaodiRoleData.class)` 为 null | 记 warn「施放被拒(没有角色数据)」 |
| 额外冷却未过 | 弹「还需 %s 秒」+ 记日志（原有） |
| 观测窗已经开着 | 弹「假世真界：观测窗已经开着」+ 记日志（原来静默） |

- 新增文案：`message.xiaoyu.gao_xiaodi.false_realm_already`、`message.xiaoyu.gao_xiaodi.false_realm_meeting`（中英双语）。

##### 11.14e 验证与交付

- `build --no-daemon`：`930/930 checks passed`（+2 条新文案断言）、`BUILD SUCCESSFUL in 36s`。
- jar `1,137,308` 字节 / `869B18FF…`；`dist\`、客户端整合包（复制时无 java 进程）、服端 `HASH OK` 三处一致。
- 服端仍需小鱼在面板重启；未实机。

#### 11.15 假世真界：冷却全部交给官方技能表，读条不自己画（2026-11-02 二次定案）

##### 11.15a 用户口径（原话）

- 「回溯技能，触发回溯冷却450s，未触发60s，这个能都注册进技能cd吗，然后是读条显示不要，用源mod技能cd就可以」

##### 11.15b 现在的冷却分工

| 情况 | 冷却 | 谁持有 |
|---|---|---|
| 按 G 开了窗、30 秒内没人死（未触发） | **60 秒** | 官方技能表：`RoleSkill.Builder.cooldownSeconds(FALSE_REALM_COOLDOWN_SECONDS)`，管线在 handler 返回 true 时自己写 `SREAbilityPlayerComponent#setSkillCooldown` |
| 真触发回溯、倒带播完 | **450 秒** | `FalseRealmManager.finishRewind`：先写 `GaoxiaodiRoleData.cooldownUntil`（服务端拦截用），再 `setSkillCooldown(FALSE_REALM_ID, 450*20)` + `sync()`（官方 HUD 与客户端预测读这一份） |

- 两段都进官方冷却表 ⇒ 技能栏（源 Mod 的 `UnifiedSkillHud`）会自己显示冷却，**不再需要本工程自绘读条**。
- 服务端仍以 `data.isOnTriggerCooldown(now)` 作最后一道闸（客户端改包绕不过去），两边数值同源。

##### 11.15c 删掉自绘读条

- 删 `client\FalseRealmCooldownHud.java`（`132×6` 那条进度条 + 「假世真界 · 冷却 %s 秒」文字）。
- `client\XiaoyuAddonClient.java`：去掉 `FalseRealmCooldownHud.register();`，原地留注释说明「改用源 Mod 技能 HUD（2026-11-02 用户要求）」。
- 文案删除：`hud.xiaoyu.gao_xiaodi.false_realm_cd`（中英双语）。
- 保留：`message.xiaoyu.gao_xiaodi.false_realm_cooldown`（按 G 时的行动栏提示，给"按了但还在冷却"这种情况一个反馈）。

##### 11.15d 已知观感差异（不是 bug）

- 官方技能栏的进度比例是用「声明冷却」算的（60 秒）。触发后我们把冷却改成 450 秒，比例会**顶到满格**直到剩余时间掉到 60 秒以下才开始走 —— 数字与可用状态是对的，只是条子前半段不动。
- 要让它匀速走，只能把声明冷却也写成 450（那样未触发也会变成 450），所以按用户要求保持现状。

##### 11.15e 验证与交付

- `build --no-daemon`：`930/930 checks passed`、`BUILD SUCCESSFUL in 48s`。
- jar `1,134,261` 字节 / `A43C175A…`；`dist\`、客户端整合包、服端 `HASH OK` **三处一致**。
- 复制时有 java 进程（PID 9792，10:38:53 启动）⇒ 客户端要重启才吃到新 jar；服端仍需小鱼在面板重启。
- 未实机：未触发 60 秒、触发后 450 秒、技能栏读数与按 G 的实际可用状态是否一致。

#### 11.16 平民杀倒戈者被判「小脑」（2026-11-02 修）

##### 11.16a 用户口径（原话）

- 「有个问题，被荒复活的人，别的平民玩家杀了倒戈者，别的玩家算作小脑」

##### 11.16b 根因：官方只看角色对象

- `GameMode.java:664`：`killerRole.isInnocent() && victimRole.isInnocent()` ⇒ `isTeamKill = true` 并触发 `OnTeammateKilledTeammate(..., true, reason)`。
- 倒戈者走方案 B **保留原职业**（锁匠、医生……都是好人）⇒ 平民杀他在角色层面就是「好人杀好人」，于是进小脑管线：
  `XiaoNaoHandler.java:83` 先问 `victimRole.canBeXiaonao(...)`（受害者是否本来就算小脑对象），`:85` 再问 `killerRole.canXiaonao(...)`。
- 我们之前只注入了 `canXiaonao`（凶手是倒戈者才豁免），**受害者那一侧没管** ⇒ 平民被罚死（`GameUtils.killPlayer(killer, true, null, shot_innocent)`，`:99`）。

##### 11.16c 修法：受害者那一侧也豁免

- `mixin\TraitorXiaoNaoMixin` 增加第二个注入：`canBeXiaonao(Player victim, Player killer, ResourceLocation)` 的 `HEAD`，命中倒戈者 ⇒ 返回 `true`。
- `XiaoNaoHandler` 在 `:83` 就 `return`，因此**整条惩罚链**（`TeamKillViolationHandler.handle` 的三次违规记分、误杀判定、`killPlayer` 处决、仇杀客强化）都由官方自己跳过，不用去改那段 lambda（它是 `registerEvent()` 里的匿名 lambda，没有可注入的方法名）。
- 不传 `isInnocent=false` 给事件：那会连带影响别的监听方，副作用不可控；只改「受害者是否可被小脑」这一个返回值。

##### 11.16d 顺带修统计

- `GameMode.java:669-673` 的 `incrementTotalTeamKills()` / `incrementTeamKillsAsRole()` 同样只看角色对象 ⇒ 平民杀倒戈者会被记一次「友军击杀」。
- `mixin\TraitorTeamKillStatMixin` 加一个**受害者栈**（与凶手栈同进同出），两个 `@Redirect` 改成「凶手或受害者任一在名单里就跳过」。
- kghua 小脑榜不受影响：它走 `SREGameWorldComponent.isKillerTeam/isInnocent`（`TraitorFactionMixin` 已按名单改写），平民杀倒戈者既不是「都杀手」也不是「都好汉」，不会记 teamkill。

##### 11.16e 验证与交付

- `build --no-daemon`：`930/930 checks passed`、`BUILD SUCCESSFUL in 55s`。
- jar `1,134,407` 字节 / `8353128B…`；`dist\`、客户端整合包、服端 `HASH OK` 三处一致。
- 未实机：平民刀杀倒戈者不掉小脑、统计面板不涨友军击杀、倒戈者杀好人仍不受罚。

#### 11.17 三真剑冷却 15s → 20s（2026-11-02）

##### 11.17a 用户口径（原话）

- 「三真剑的cd改成20s，你查看cd是怎么改的」

##### 11.17b 冷却原来怎么来的

- 判死入口 `item\SanzhenSwordItem.java#onTryHurt`：先 `attacker.getCooldowns().isOnCooldown(this)` 拦（还在冷却就直接 FAIL，不判死），满蓄力才往下走。
- 扣冷却用的是原版物品冷却表：`serverAttacker.getCooldowns().addCooldown(this, ticks)` —— 和枪同一套，快捷栏物品上那圈灰色回填就是它，客户端自动同步，不需要自己发包。
- 原来 ticks 取 `GameConstants.getRevolverDefaultTicks()`，实现是 `SREConfig.instance().revolverCooldown * 20`；本服 `config\starrailexpress.json` 里 `"revolverCooldown": 15` ⇒ 实际 **300 tick = 15 秒**，而且**跟着左轮配置漂**。

##### 11.17c 改成写死 20 秒

- `SanzhenSwordItem.COOLDOWN_TICKS = 20 * 20`（400 tick），`onTryHurt` 里改用这个常量。
- 好处：别人改左轮冷却不再顺带改掉这把剑；要调只改这一个常量。
- 创造模式仍不扣冷却（`if (!serverAttacker.isCreative())`，与原实现一致）。
- 顺手删掉不再使用的 `GameConstants` import。

##### 11.17d 验证与交付

- `build --no-daemon`：`930/930 checks passed`、`BUILD SUCCESSFUL in 49s`。
- jar `1,134,404` 字节 / `488F74AA…`；`dist\`、客户端整合包、服端 `HASH OK` 三处一致。
- 未实机：砍完一刀后 20 秒内再砍无效（画面表现为快捷栏回填 20 秒）。

#### 11.18 被荒复活的人：清空背包与金币、任务金币按杀手侧、多给一个收纳袋（2026-11-02）

##### 11.18a 用户口径（原话）

- 「被荒复活后的玩家，清空背包物品和金币，做任务给的金币和杀手一样，应该是给5金币吧（我自己猜测的）」
- 「同时除了给一把刀商店反馈，在加上收纳袋」

##### 11.18b 清空背包与金币

- `role\WanyeBloodMechanic.java` 在 `GameUtils.revivePlayer(...)` + `body.discard()` 之后、发刀之前：
  - `dead.getInventory().clearContent();`（`Container#clearContent` 会清物品栏、护甲、副手；`Player#getInventory()` 上没有 `clear()`，写成 `clear()` 编译不过）
  - `SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(dead); shop.setBalance(0); shop.sync();`
- 理由：不清的话被拉起的人还带着死前那一包平民物资、还能接着花平民任务攒的金币，等于「转成杀手侧同时白拿一份旧资产」。刀、收纳袋、商店起手货在下面重新发。

##### 11.18c 任务金币按杀手侧（默认 5）

- 官方 `api\RoleMethodDispatcher#callOnFinishQuest` 按角色对象分流：好人/中立 → 本人拿 `SREConfig.civilianTaskReward`（默认 **50**）+ 连击奖励；杀手 → 场上每个杀手拿 `SREConfig.killerTaskIncome`（默认 **5**）。
- 倒戈者走方案 B 保留平民职业 ⇒ 角色对象仍是好人，每完成一个任务拿 50。用户要求「和杀手一样」。
- 新 `mixin\TraitorTaskRewardMixin.java`（common 第 12 个 Mixin）：`@Redirect` 那一次 `SREPlayerShopComponent#addToBalance(I)V` 调用，倒戈者改成发 `(int)(SREConfig.killerTaskIncome * 并列倍率)`（`GameConstants.PARALLEL_TASK_REWARD_MULTIPLIER`）。
- 为什么不用 `@Inject(cancellable)` 整段取消：同一个方法里还要调 `ProgressionDataManager.onRoundQuestFinished` 与 `role.onFinishQuest`（角色自己的任务钩子），整段取消会把这两件一起吞掉。
- 为什么不会误伤杀手分支的那个 `addToBalance`：它在 lambda 体里，编译后是独立的合成方法，本注入点只覆盖方法本体。
- 口径：倒戈者完成任务只给自己发 5，不再像杀手完成任务那样给场上所有杀手发一份（那些人的收入走他们自己的击杀/任务）。

##### 11.18d 收纳袋

- 「收纳袋」在官方商店文案里就是原版 `Items.BUNDLE`（`MountainRoles.java:80`、`THRinnosukeRole.java:92` 的 `new ShopEntry(Items.BUNDLE.getDefaultInstance(), 150, ...)`）。
- 复活时在刀之后多给一个：`give(dead, new ItemStack(Items.BUNDLE));`。

##### 11.18e 验证与交付

- `build --no-daemon`：`930/930 checks passed`、`BUILD SUCCESSFUL in 39s`。
- jar `1,135,744` 字节 / `B30B9E8B…`；`dist\`、客户端整合包、服端 `HASH OK` 三处一致（复制时无 java 进程）。
- 未实机：复活后背包应为空 + 刀 + 收纳袋 + 原职业商品各一件、金币 0、任务每个 5 金币。

#### 11.19 荒的成本与通报、结算皇冠、介绍文本（2026-11-02 第二轮）

##### 11.19a 用户口径（原话）

- 「经过试测，高小弟的回溯技能窗口内，小脑会照成回溯，这个可以不修改了，但介绍文本修改一下删除小脑不会回溯的介绍内容，还有被复活起来的全局玩家通告，你查看纵火犯开局给的全局玩家窗口提示，用这个类似的提示全体玩家，然后荒的复活技能加一个限制，每次使用都会消耗200金币，其他不改，比如只能复活两次，金币不够消耗，会提示金币不足，无法使用技能，然后结束的结算，获胜方的玩家会有小皇冠的」

##### 11.19b 介绍文本：删掉「小脑不触发回溯」

- `lang\zh_cn.json` 的 `info.screen.roleid.gao_xiaodi`：删掉「；小脑（好人误杀好人导致的判死）不触发回溯」。
- `lang\en_us.json` 同段：删掉「Deaths from the friendly-fire penalty do not trigger it.」
- 行为**不改**：`FalseRealmManager.observe` 仍按 `SHOT_INNOCENT` 排除小脑死因（用户明确「这个可以不修改了」）。

##### 11.19c 全场通报改成窗口提示

- 官方广播窗口的入口是 `org.agmas.noellesroles.commands.BroadcastCommand#BroadcastMessage(ServerPlayer, Component)`，它发的就是 `org.agmas.noellesroles.packet.BroadcastMessageS2CPacket`（record，`(Component)` / `(Component, boolean overlay)` 两个构造器，客户端弹居中大窗口）——纵火犯开局 `NRGameStateEvents.java:302-309` 用的也是它。
- `role\WanyeBloodMechanic.java` 的全场通报从「逐人 `displayClientMessage`」改成「逐人 `ServerPlayNetworking.send(online, new BroadcastMessageS2CPacket(announce))`」，文本仍取 `message.xiaoyu.huang.blood_announce`。
- 荒自己（`blood_used`）与被拉起者（`blood_target_self`）仍是行动栏/聊天小字，不再重复窗口。

##### 11.19d 每次施放消耗 200 金币

- 常量 `WanyeBloodMechanic.BLOOD_COST = 200`。
- 顺序：目标校验通过后先验余额（`SREPlayerShopComponent.KEY.get(caster).balance < 200` → 行动栏红字 `message.xiaoyu.huang.blood_no_money`（带金额参数）+ 日志「金币不足」，`return false`，不进复活流程）；**真正扣款在最后**（复活、发刀/收纳袋/商品、通报都成功之后 `addToBalance(-200)`），失败路径不白花钱。
- 「一局两次」不变（`MAX_BLOOD_TARGETS = 2`）；难度上 200/次 × 2 次 = 400 金币，荒靠杀手被动收入攒。
- 文案新增 `message.xiaoyu.huang.blood_no_money`（中英）。

##### 11.19e 结算皇冠按玩家级阵营

- 皇冠是官方已有的：`RoundTextRenderer.java:381-388` 对 `entry.hasWin` 画金色皇冠；`hasWin` 由 `GameUtils.recordWinStats` 里 `roundEnd.setPlayerWin(...)` 写。
- 但那个判定读角色对象（`playerRole.winWithKiller()` / `winWithInnocent()`）：倒戈者保留平民职业 ⇒ 平民赢时他被算赢、杀手赢时反而没皇冠。
- 新 `mixin\TraitorWinCrownMixin.java`（common 第 13 个 Mixin）：`@Mixin(GameUtils.class)`，`@Inject(method = "recordWinStats", at = @At("RETURN"))`（签名 `recordWinStats(ServerLevel, SREGameRoundEndComponent, SREGameWorldComponent, boolean)`，已用 javap 核对），按 `Traitors` 名单纠正：`KILLERS` 胜 → 算赢，其它结局 → 算输，然后 `roundEnd.sync()`。
- 只改「皇冠/胜败」（`RoundEndData.hasWin`），`PlayerStats` 的胜负计数仍在纠正前按角色对象累加一次（已知观感差异）。

##### 11.19f 验证与交付

- `build --no-daemon`：`931/931 checks passed`、`BUILD SUCCESSFUL in 39s`。
- jar `1,137,375` 字节 / `B5CF0160…`；`dist\`、客户端整合包、服端 `HASH OK` 三处一致（复制时无 java 进程）。
- 未实机：金币不足提示、200 扣款、广播窗口观感、倒戈者结算皇冠。

##### 11.19g 介绍文本同步（2026-11-02 用户追问「介绍文本同步了吗」）

- `info.screen.roleid.huang`（中英）重写成当前口径：一局两次 / **每次 200 金币**（先查钱、钱不够只提示不扣款、成功才扣）/ 右键 5 格内尸体 / 目标平民阵营且非警长且仍在旁观 / 复活后**清空背包与金币**、必得**刀 + 收纳袋**、原职业有商店则每样一份 / 算杀手一侧（同胜负、互相认得、不吃小脑、不能捡枪、体力无限、心情不受任务影响、任务只给 5 金币）/ **全场窗口通报** / 结算名单与对局回放里显示为中立「倒戈者」、只有获胜方有皇冠。
- `star.settings.role.huang` 同口径补「每次 200 金币、一局两次、复活即清空其背包与金币」。
- 踩坑（记下来免得再犯）：`$lines[$i] -like '"key":*'` 这种写法**匹配不到缩进行**（JSON 行首有两个空格），替换会静默失败；更糟的是若右侧表达式为 `$null`，`$lines[$i] = $null` 会把整行清空且 JSON 仍能解析（只丢键）。改文案一律用 `$lines[$i].TrimStart().StartsWith('"key":')` 判断，改完必须 `ConvertFrom-Json` 回读那几条键确认。

#### 11.20 荒复活的入口收紧 + 掉枪排查（2026-11-02）

**11.20a 用户要求（原话）**：「我想是必须对着尸体右键，复活的是对应这个尸体的玩家，现在就是在荒的面前漂着旁观玩家右键也能复活，还有一个就是荒死亡后，不会掉枪，我之前做的长虹仙解决了这个问题」

**11.20b 复活入口加了两道闸**（`role\WanyeBloodMechanic.java`）
1. **假尸体一律拒**：`body.getComponent().isFakeBody` 为真（晒太阳 / 末日罪人 `DoomedSinnerPlayerComponent.java:269` / 殡仪师 `MorticianBodyMakerPlayerComponent.java:451` 造的假尸）直接 `PASS`，连日志一行。
2. **必须是「本局真实阵亡过」的人**：新增 `DIED_THIS_ROUND`（`ConcurrentHashMap.newKeySet()`），只在官方 `OnPlayerDeath` 回调里写入，`tryBlood` 里 `dead.isSpectator()` 之外还要 `DIED_THIS_ROUND.contains(uuid)`；`AddonRoundCleanup#fullSweep` 的 ⓪d 调 `WanyeBloodMechanic.clearDeaths()` 清空。这样中途观战加入、被太渊附身（`POSSESSING` 也是 SPECTATOR）、上一局遗留尸体都进不来。
- 没做「`GameUtils.findPlayerBodyEntity(dead) == body`」这条：它只在**死者当前维度**里找（`GameUtils.java:474`），阵亡后如果被传去别的维度/观众席，合法尸体也会被误判，所以改用上面的「本局死过」名单更稳。

**11.20c 掉枪链路（查到的官方顺序）**
- `GameMode#killPlayer`：`:710` 先 `GameUtils.spawnBodyEntity(...)`（`SREConfig.savePlayerBodyItems` 为真时把背包**复制**进尸体，`PlayerBodyEntity#setCorpseInventoryFromPlayerInventory` 用的是 `stack.copy()`，不清背包）→ `:738` 才派发 `OnPlayerDeath`。
- 掉枪在 `org\agmas\noellesroles\init\events\NRDeathEvents.java:749-760` 的 `OnPlayerDeath` 监听里：`MCItemsUtils.clearItem(player, t -> t.getItem() instanceof DropRevolverWhenDead || t.is(TMMItems.REVOLVER) || t.is(ModItems.BANDIT_REVOLVER))`，清掉几件就掉几个 `TMMItems.REVOLVER`。
- 长虹仙的做法就是让她的弓也进这个判定：`item\ChanghongBowItem.java:36` `public class ChanghongBowItem extends BowItem implements DropRevolverWhenDead`（`io.wifi.starrailexpress.content.item.api.SREItemProperties.DropRevolverWhenDead`）。
- 荒手上没有自己的武器，正常是商店/地上捡的 `TMMItems.REVOLVER`，按上面这段**本来就该掉**；所以「没掉」要么是死在没走 `OnPlayerDeath` 的路径、要么枪不在 `inventory.items`（副手/其他容器）里。为定位，加了一行诊断日志（`register()` 的 `OnPlayerDeath` 里）：`[xiaoyu] 荒阵亡：背包左轮 N 件 / 非空物品 M 件 / 附近已生成他的尸体=true|false / 死因=...`。

**11.20d 验证**：`build --no-daemon` → `931/931 checks passed`；jar `1,138,887` / `78C8B091…`；`dist\`、客户端整合包、服端 `HASH OK` 三处一致（复制时无 java）。未实机。

#### 11.20e 荒「死后不掉枪」根因：外部死法绕过了 killPlayer（2026-11-02）

用户提供的服端日志（`D:\2026-11-02-3.log.gz`，14:55 启动那一局）里，荒是这样死的：

```
[15:45:50] TheJgg_ was killed while fighting SUKURACCCC
[15:45:50] SUKURACCCC was killed while fighting TheJgg_
```

这种「was killed while fighting ...」来自决斗/外部系统，直接调 `ServerPlayer#die(...)`，
不走 `GameUtils.killPlayer` ⇒ ① 不生成 `PlayerBodyEntity`（没有尸体）② `OnPlayerDeath` 不派发
⇒ 官方挂在那里的掉枪逻辑（`NRDeathEvents.java:749-760` 的 `clearItem(左轮类)`）根本不执行。
所以不是「荒的枪特殊」，而是**那次死亡根本没进官方链路**（和太渊 2026-10-22 踩到的是同一个坑）。

修法：新增 `mixin\HuangExternalDeathMixin`（common 第 14 个 Mixin）——`ServerPlayer#die` HEAD 处，
回合进行中 + 正主是荒 + 还没进旁观 ⇒ `ci.cancel()` 并改调
`GameUtils.killPlayer(self, true, killer, GameConstants.DeathReasons.GENERAL_ATTACK)`，
把尸体、掉枪、统计、死亡回调一起补齐；`ROUTING` 集合防递归（官方 `killPlayer` 不调 `die`，
只有外部路径会进来）。

顺带：`WanyeBloodMechanic` 给右键加了**尸体节流**（同一具尸体 20 tick 内只处理一次）——
日志里 15:16:52 同一具尸体连打了 11 行，全是客户端右键连发造成的重复校验。

**验证**：`931/931`；jar `1,141,207` / `D5A0FE0B…`；`dist\`、客户端整合包、服端 `HASH OK` 三处一致。未实机。

#### 11.20f 高小弟「死后不掉枪」：官方只扫主背包 + 假世真界会撤销死亡（2026-11-02）

用户 m03978：「实测，高小弟还是不会掉枪」。查服端 `latest.log`（10:57 启动那一局），高小弟（`xiaoyugongzi`）的死亡是这样：

```
[11:24:41] [假世真界] 开窗: caster=xiaoyugongzi 快照人数=8 结束tick=319470286
[11:25:42] [假世真界] 开窗: caster=xiaoyugongzi 快照人数=8 结束tick=319471507
[11:25:44] §8☠ xiaoyugongzi (Xiaodi Gao(Ranger)) died. Cause: Killed an innocent      ← 小脑判死
[11:25:44] 小脑榜：xiaoyugongzi 因小脑死亡（shot_innocent），小脑次数 +1
[11:25:44] §d✚ xiaoyugongzi (Xiaodi Gao(Ranger)) revived. Their new role is Xiaodi Gao
[11:25:44] [假世真界] 回卷到死亡帧，撤销死亡: xiaoyugongzi tick=319470930
```

两条线索：
1. 这次死亡**落在他自己开着的假世真界观测窗里**（`11:25:42` 开窗、`11:25:44` 死），于是被 5 秒倒带「回卷到死亡帧」撤销，`restore()` 又把背包按快照恢复 —— 玩家看到的是「死了又回来、枪还在手里」，而不是「枪掉在地上」。这不是掉枪逻辑没跑，是**死亡被撤销了**。
2. 官方掉枪用 `SREItemUtils.clearItem(player, 左轮类)` → `Inventory#clearOrCountMatchingItems`，**只扫主背包槽位**；枪在副手（`EquipmentSlot.OFFHAND`）时会漏掉，死亡后既不进尸体、也不落地。

修法：新增 `role\GunDropGuard.java`（在 `AddonEvents.register()` 里 `WanyeBloodMechanic.register()` 之后注册），监听 `OnPlayerDeath`：
- 扫主背包 + 副手，遇到 `TMMItems.REVOLVER` 或实现了 `DropRevolverWhenDead` 的武器（长虹弓 / 绯想之剑）就补掉；
- 语义与官方一致：左轮掉原枪，`DropRevolverWhenDead` 武器换掉一把左轮；
- 官方已经清过时扫不到东西 ⇒ 不会重复掉落（注册顺序无关）；
- 有补掉时打一行 `[xiaoyu] 掉枪兜底：<名字> 阵亡时有 N 件枪械没被官方清掉，已补掉（槽位可能不在主背包）`。

**验证**：`931/931`；jar `1,143,513` / `CF395841…`；`dist\`、客户端整合包、服端 `HASH OK` 三处一致。未实机。

#### 11.20g 三真剑阵亡掉左轮：漏了 DropRevolverWhenDead（2026-11-02）

用户澄清：「简单就是我们的三真剑没有和绯想剑一样，阵亡后掉落左轮手枪」。

根因是一行接口没写。官方掉枪名单（`NRDeathEvents.java:753-755`）认三种：
`t.getItem() instanceof DropRevolverWhenDead`、`t.is(TMMItems.REVOLVER)`、`t.is(ModItems.BANDIT_REVOLVER)`。
绯想之剑 `ScarletPerceptionSwordItem` 声明了 `implements LeftClickKillable, DropRevolverWhenDead`；
我们的三真剑当初只抄了 `LeftClickKillable`，于是死亡时官方既不认它是枪、也不认它是「该掉枪的武器」，
剑留在尸体里，地上一把左轮都没有。

修：`item\SanzhenSwordItem.java` 的类声明加 `DropRevolverWhenDead`（import 一并补）。

**验证**：`931/931`；jar `1,143,553` / `014B8DA1…`；`dist\`、客户端整合包、服端 `HASH OK` 三处一致。未实机（由小鱼交给测试玩家验证）。

#### 11.20h 荒阵亡后仍能右键尸体复活：职业对旁观者照样有效（2026-11-02）

用户报告：「荒阵亡后变成旁观右键尸体还能复活平民阵营」。

根因是入口判错了对象属性。`onUseEntity` 用的是 `gameWorld.isRole(caster, HuangRoles.HUANG)` ——
职业在阵亡后**不会被摘掉**，旁观者身上依然查得到「荒」，所以这层拦不住死人；
下面 `tryBlood` 又只查尸体侧的条件（本局死过、平民阵营、距离、金币），从头到尾没查过施放者还活着。

修：`tryBlood` 开头加一道活人闸：

```java
if (!GameUtils.isPlayerAliveAndSurvival(caster)) {
    XiaoyuAddon.LOGGER.info("[xiaoyu] 万业真血拒绝：施放者已阵亡 caster={} 状态={}", ...);
    return false;
}
```

选 `GameUtils.isPlayerAliveAndSurvival` 而不是 `caster.isAlive()`：官方的判活把 SPECTATOR / CREATIVE
都算「不在存活状态」，正好覆盖「阵亡转旁观」这个场景；而这道闸放在 `tryBlood` 里，
G 键、命令、未来的任何调用路径都一并受保护（不只是右键）。

**验证**：`931/931`；jar `1,143,692` / `8AFC7ED2…`；`dist\`、客户端整合包、服端 `HASH OK` 三处一致。未实机。

#### 11.20i 三真剑在开局安全时间内能杀人：`xiaoyu:` 命名空间不在官方冷却表里（2026-11-02）

用户报告：「高小弟的三真剑能在对局开始的安全时间内攻击，这个也仿照绯想之剑改」。

绯想之剑并没有自己判安全时间 —— 它是被**官方那张统一冷却表**顺带挡住的。安全时间开启时
`GameMode.java:195` 调 `GameUtils.addItemCooldowns(serverWorld, SAFE_TIME_COOLDOWN)`，那个方法做了三件事：

1. 第一次调用时把 `starrailexpress` / `stupidexpress` / `noellesroles` 三个命名空间的**全部物品**收进
   `GameUtils.cooldownItems`（`GameUtils.java:700-712`），之后逐个 `cooldowns.addCooldown(item, time)`（`:735-736`）；
2. 给枪械标签 `TMMItemTags.GUNS`、弓、钟、三叉戟、刀、警棍、狙击枪、黑灯等逐个上冷却（`:715-733`）；
3. 给每个玩家挂 `SAFE_TIME` 与 `SKILL_BANED` 效果（`:748-760`）。

绯想之剑在 `noellesroles` 里 ⇒ 被第 1 条扫到 ⇒ `onTryHurt` 开头的 `getCooldowns().isOnCooldown(this)` 直接返回 FAIL。
我们的三真剑在 `xiaoyu:` 命名空间里 ⇒ 三条都扫不到它 ⇒ 冷却表里没有它 ⇒ 安全时间内照样能一刀带走。

修：`item\SanzhenSwordItem.java` 的 `onTryHurt` 在判活之后加一道显式判断

```java
if (attacker.hasEffect(ModEffects.SAFE_TIME)) {
    return InteractionResult.FAIL;
}
```

（`org.agmas.noellesroles.init.ModEffects`，与官方安全时间用的是同一个效果。）

**顺带注意**：同一个洞对所有 `xiaoyu:` 物品都成立 —— 我们的长虹弓、毒箭等只要不在
`TMMItemTags.GUNS` 里，同样不会被安全时间挡。目前只按用户要求修了剑；弓要不要一起加，等你说。

**验证**：`931/931`；jar `1,143,782` / `E8940559…`；`dist\`、客户端整合包、服端 `HASH OK` 三处一致。未实机。

#### 11.20j 安全时间：`xiaoyu:` 物品全部补上闸（2026-11-02）

用户要求「一起修」——把三真剑那道闸推广到本工程所有能造成伤亡的入口。新增
`item\SafeTimeGuard.java`：

```java
public static boolean isBanned(Entity entity) {
    return entity instanceof LivingEntity living && living.hasEffect(ModEffects.SAFE_TIME);
}
```

四个接入点：

| 位置 | 行为 | 为什么必须在这里 |
|---|---|---|
| `item\ChanghongBowItem.java` `use` | 返回 `InteractionResultHolder.fail(...)` | 客户端也不进入拉弓状态，蓄力条不出现 |
| `item\ChanghongBowItem.java` `releaseUsing` | 直接 return | 兜「拉弓开始时没事、松手时正好进安全时间」 |
| `mixin\ChanghongPoisonArrowMixin.java` 毒箭击杀 | 安全时间内不由本钩子判死，箭行为沿用官方拦截 | 箭已在飞的情况 |
| `entity\XianArrowEntity.java` `detonate` | 跳过 3×3×3 判死，保留击飞 | 灵矢已在飞的情况；击飞不致命 |
| `role\InheritedSkills.java` `cast` | 返回 `Outcome(FAIL, 0)` + 日志 | 万法符/继承之力不走官方技能管线，`SKILL_BANED` 拦不到；FAIL 语义保证不扣符纸、不写冷却 |

**没加闸的地方（有意）**：`WanfaTalismanItem` 的「复制」动作本身不造成伤亡（只是拿一张符），
安全时间里允许；真正放技能时会经过 `InheritedSkills.cast` 被拦。

**踩坑**：1.21.1 的 `Item#use` 返回 `InteractionResultHolder<ItemStack>`、`Item#releaseUsing` 返回
`void`（不是 boolean）——第一版按 1.20 习惯写 `InteractionResult` / `boolean` 直接编译失败。

**验证**：`931/931`；jar `1,145,193` / `2E3E123A…`；`dist\`、客户端整合包、服端 `HASH OK` 三处一致。未实机。

#### 11.20k 文案纠错：荒与高小弟是敌对关系，不是同伴（2026-11-02 用户指出）

之前写介绍时把「绑定生成」当成了「同盟」，实际两人阵营相反（荒=杀手、高小弟=警长），绑定的意义是给杀手配一个追他的警长。
改到的键（中英各 7 条）：

| 键 | 改动 |
|---|---|
| `announcement.star.goals.gao_xiaodi` | 「护住荒…与荒一同活到终局」→「他是杀手、你是警长，两人是敌对关系…把他清出去」 |
| `info.screen.roleid.gao_xiaodi.simple` | 「荒的绑定同伴」→「荒的死对头·警长」 |
| `info.screen.roleid.gao_xiaodi` | 首段改写：绑定是「制衡」不是「同盟」，目标是把荒清出去 |
| `star.settings.role.gao_xiaodi` | 「荒的同伴」→「荒的死对头」，并说明绑定含义 |
| `announcement.star.goals.huang` | 「与高小弟一同清空好人阵营」→「在警长高小弟的追捕下清空好人阵营」 |
| `info.screen.roleid.huang` | 首段改写：与警长高小弟绑定生成、两人敌对、「他是来抓你的」 |
| `star.settings.role.huang` | 同上口径（与警长高小弟绑定生成·敌对关系） |

**工具教训**：`[System.IO.File]::ReadAllLines('相对路径')` 用的是**进程工作目录**，不是 PowerShell 的 `Get-Location`
—— 直接写 `zh_cn.json` 会去 `E:\yuanma\` 找而报「找不到文件」。一律传绝对路径（`Join-Path`）。

**验证**：`931/931`；jar `1,145,460` / `A66C0F26…`；`dist\`、服端 `HASH OK`；客户端整合包**未覆盖**（java PID 23412 在跑，退出后我可以补）。

#### 11.20l 职业名显示成英文：服务端 `getString()` 拿不到客户端语言（2026-11-02）

用户报两处：「全局提示后面的职业是英文」「符（已复制）下面的介绍里对方职业是英文」。

同一个根因：`SRERole#getName()` 返回的是 **`Component.translatable("announcement.star.role.<path>")`**，
在服务端调 `.getString()` 会按服务端语言（没有中文表 ⇒ en_us 或原始键名）解析成死字符串。

| 位置 | 以前 | 现在 |
|---|---|---|
| 荒的全场通报（`WanyeBloodMechanic`） | `String originalName = original.getName().getString()`，再塞进 `translatable(..., name, originalName)` | 改成 `Component originalName = original.getName()`，把**组件**当翻译参数传；客户端收到后按自己语言解析 |
| 万法符复制成功的聊天行（`WanfaTalismanItem`） | NBT 里的 `WanfaRoleName`（服务端解析过的死字符串） | 改传 `role.getName()` 组件 |
| 已复制符的 tooltip（`WanfaTalismanCopiedItem.appendHoverText`） | 读 NBT `WanfaRoleName` | 读 NBT `WanfaRole`（职业 id）→ `InheritedSkills.displayName(id)`，客户端按 id 查组件；id 查不到才退回旧字符串 |

`WanfaRoleName` 这个 NBT 键仍然写（服务端日志要用），只是**不再作为玩家可见文本的来源**。

**验证**：`931/931`；jar `1,145,506` / `4AC640E2…`；`dist\`、服端 `HASH OK`；客户端整合包未覆盖（java PID 30044 在跑）。

#### 11.20m 万法符「说了 90 秒冷却，实际没拦住」（2026-11-02）

用户报：用完一张符，行动栏写「万法符已用掉，90 秒后冷却结束」，但**马上就能再用下一张**。

根因：`WanfaTalismanCopiedItem#use` 从头到尾**没有读冷却**。
`cast()` 里 `getCooldowns().addCooldown(WANFA_TALISMAN_COPIED, cooldown)` 只是让快捷栏格子变灰，
判定要靠入口自己问 `isOnCooldown(...)` —— 这里漏了，于是「三张符纸不可连续使用」形同虚设，
提示里的数字也变成了一句空话。文本类技能（电报员/广播员）走的是聊天回调 → `cast(...)`，
连 `use()` 都绕过了，更要单独判。

改法：
- 新增 `private static final Map<UUID, Long> READY_AT`，成功施放时写 `now + cooldown`；
  `blockedByCooldown(caster, notify)` 同时看这份表和原版 `ItemCooldowns`（原版只给「是否在冷却」，
  1.21.1 拿不到剩余 tick，所以剩余秒数只能自己记）。
- `use()` 入口与 `cast()` 入口各判一次；被拦时发 `message.xiaoyu.gao_xiaodi.talisman_cooling`（「还需 %s 秒」）。
- 对局结束清理：`AddonRoundCleanup` ⓪e 调 `WanfaTalismanCopiedItem.clearCooldowns()`，否则 UUID 表跨局残留。

**验证**：`932/932`；jar `1,146,280` / `3E473A39…`；`dist\`、服端 `HASH OK`；客户端整合包未覆盖（java PID 6324 在跑）。

#### 11.20n 聊天栏原样显示「%s」：一处用错键 + 一处 Long 参数（2026-11-02）

用户报两处：
1. 「万法符已用掉，%s 秒后冷却结束」——**字符串没被替换**；
2. 冷却提示仍是「万法符冷却中：还需 %s 秒」。

**① 用错键**：`WanfaTalismanItem.java` 的「这个玩家已经复制过了」分支写的是
`Component.translatable("message.xiaoyu.gao_xiaodi.talisman_used")` ——
`talisman_used` 的原文是「万法符已用掉，%s 秒后冷却结束」，而这个调用一个参数都没传，
于是 `%s` 原样留在聊天栏。改用新键 `message.xiaoyu.gao_xiaodi.talisman_already_copied`
（「万法符：这个人的技能已经复制过了，换个人试试」/ en 同名）。

**② Long 参数**：`blockedByCooldown` 里算出来的是 `long`，`TranslatableContents` 的参数在网络编码时要走
组件序列化，`Long` 不在稳定替换的那一档（同文件里传 `int` 的 `talisman_used` 一直是好的）。
改成 `int seconds = (int) Math.max(1L, ...)` 后正常。

**教训**：带 `%s` 的键，调用处必须逐个核对参数个数；数值参数统一用 `int`，别让 `long`
从计算式里直接漏进去。

**验证**：`933/933`；jar `1,146,351` / `80A71C19…`；`dist\`、服端 `HASH OK`；客户端整合包未覆盖（java PID 30416 在跑）。

#### 11.20o 万法符冷却改成「数字读秒」（2026-11-02）

用户：「%s 秒后冷却结束，这里的 % 能改成数字读秒吗」。

改法：服务端每 20 tick 给**冷却中的玩家**刷一条 actionbar 读秒（`WanfaTalismanCopiedItem#registerTick`，
在 `AddonEvents.register()` 里注册）：

- 数据源仍是 `READY_AT`（施放成功时写 `now + cooldown`），所以读秒和「真能不能用」用的是同一个到点时间，不会出现
  「倒计时结束了还点不动」或反过来；
- 到点的条目顺手摘掉（`READY_AT.remove`），空表时直接 return，没有玩家在冷却时零开销；
- 文案复用 `message.xiaoyu.gao_xiaodi.talisman_cooling`（「万法符冷却中：还需 %s 秒」），参数用 `int`（见 §11.20n）。

为什么不用客户端计时：判定在服务端，客户端拿不到到点时间，自己数会和被拦下的时机错开。

**验证**：`933/933`；jar `1,147,123` / `B2557646…`；`dist\`、客户端整合包（复制时游戏已退出，244 条目可开）、服端 `HASH OK` 三处一致。

#### 11.20p 万法符提示改成「右键时按需提示」（2026-11-02 用户定案）

用户：「我希望的是右键玩家的时候提示，不要一直提示，和这个人的技能已经复制过了，换个人试试一样，
如果是能被复制、但在 cd 中提示读秒，如果是技能已经复制过了就用技能已经复制过了换个人试试」。

于是 §11.20o 的常驻读秒 ticker **撤掉**，改成三种按需提示，每次右键只出一条：

| 右键情况 | 提示 |
|---|---|
| 目标不可复制（非好人 / 警长 / 没技能实现） | 该角色不在复制对象内 |
| 这个人的技能已经被复制过 | 万法符：这个人的技能已经复制过了，换个人试试 |
| 能复制，但复制冷却中 | 万法符：还需 N 秒才能再复制 |
| 已写符在施放冷却中（右键使用） | 万法符冷却中：还需 N 秒 |

实现要点：
- `WanfaTalismanItem` 新增 `COPY_READY_AT`（UUID → 到点时刻），两处 `addCooldown` 之后都写；
  `copyRemainingSeconds` 用它算秒数 —— 原版 `ItemCooldowns` 问不到剩余 tick。
- 原来冷却分支错用了 `talisman_copy_failed`（「这个职业没有可复制的技能」），改成新键
  `message.xiaoyu.gao_xiaodi.talisman_copy_cooling`（中英各一条）。
- `AddonRoundCleanup` ⓪e 同时清 `WanfaTalismanCopiedItem.clearCooldowns()` 与
  `WanfaTalismanItem.clearCopyCooldowns()`。

**验证**：`933/933`；jar `1,146,975` / `53D28A13…`；`dist\`、客户端整合包（244 条目可开）、服端 `HASH OK` 三处一致。

#### 11.20q 倒戈者任务收入 5 → 20 金币（2026-11-02 用户定案）

`TraitorTaskRewardMixin` 原来照抄杀手口径 `SREConfig.killerTaskIncome`（默认 5）。用户实测后要求改成 20。

- 改成常量 `TRAITOR_TASK_INCOME = 20`，**不再读配置**：这是「倒戈者」这一个状态的经济口径，
  服主调杀手收入时不该顺带改掉倒戈者。并列任务倍率（`GameConstants.PARALLEL_TASK_REWARD_MULTIPLIER`）照旧吃。
- 文案同步：`info.screen.roleid.huang` 中英两处「完成任务只拿 5 金币」→「只拿 20 金币」。
- 顺带删掉不再使用的 `SREConfig` import。

**验证**：`933/933`；jar `1,146,957` / `DA394B37…`；`dist\`、客户端整合包、服端 `HASH OK` 三处一致。

#### 11.20r 荒的 100 金币 / 倒戈者 25 金币（2026-11-03 用户定案）

用户原话：「荒复活消耗金币从200改成100金币，复活后的玩家做任务给25金币，击杀一名玩家给25金币（应该是杀手杀人给金币机制，但给的金钱是25）」。

| 项 | 旧 | 新 | 落点 |
|---|---|---|---|
| 荒每次施放消耗 | 200 | **100** | `WanyeBloodMechanic.BLOOD_COST` |
| 倒戈者任务收入 | 20 | **25** | `TraitorTaskRewardMixin.TRAITOR_TASK_INCOME` |
| 倒戈者击杀收入 | 无（官方不发） | **25** | 新 `role\TraitorKillReward.java` |

**击杀金币为什么不能直接用官方那条链**：官方 `GameMode#killPlayer`（`:758-773`）靠 `shouldGiveKillerBalance()` 判断，默认实现读**角色对象**的 `canEarnKillerCoinAwardsFromKills()`，而该字段在 `SRERole` 构造器里是 `canUseKiller && !isInnocent && !isNeutrals`。倒戈者保留平民职业 ⇒ 官方永远不发；金额也不受控（`OnGiveKillerBalance` + `SREConfig.moneyPerKill`）。

**做法**：`ShouldGiveKillerBalance.EVENT` 对倒戈者返回 `TrueFalseResult.FALSE`（官方那段 `addToBalance` 不执行），再在 `OnPlayerDeathWithKiller` 里自己发 25。两个事件都在官方发钱之前触发（`:738/740` vs `:758`），不会双发。自己的击杀（victim==killer）与回合已结束时都不发。诊断行：`[荒] 倒戈者击杀 +25 金币：killer=… victim=…`。

**验证**：`933/933`；jar `1,148,838` / `67C045B7…`；`dist\`、客户端整合包、服端 `HASH OK` 三处一致。未实机。

#### 11.20s 荒 / 高小弟 加投稿人（2026-11-03 用户定案）

用户原话：「然后荒和高小弟加上投稿人：卡慕卡」。

- 只改故事页（`star.story.role.huang` / `star.story.role.gao_xiaodi`），介绍栏的玩法说明不动：
  - 中文尾部「（2026-10-31 投稿）」→「（2026-10-31 投稿 · 投稿人：卡慕卡）」。
  - 英文尾部补一行「Contributor: Camuka.」。
- 踩坑：校验器有断言 **`lore: English side fully translated (no CJK left in en_us)`**，英文侧不能出现任何汉字 —— 第一版直接写「Contributor: 卡慕卡」当场红（`932/933`）。英文统一用「Camuka」，中文保留原名。
- 验证：`933/933`；jar `1,148,871` / `E7C5603C…`；`dist\`、服端 `HASH OK`；客户端整合包**未复制**（java PID 4684 在跑），退出游戏后需补一次。

#### 11.21 假世真界 × 愚者塔罗会：回溯不再把会议玩家判「掉出列车」（2026-11-07 修）

用户原话：「还有一个就是荒和愚者对立生成，因为回溯的时候，有愚者的会议，会让愚者的会议玩家全部死亡」。

**因果链**

| 环节 | 代码 | 行为 |
|---|---|---|
| 塔罗会开会 | `TarotAssemblyManager#teleportToMeeting`（`:204-245`） | 把参会者送到 `(0, 200, 20000)` 的高空场景，`havingMeeting = true`，原位记在 `FoolPlayerComponent#meetingOriginalPositions` |
| 官方放过他们 | `SREGameWorldComponent`（`:969-981`） | 判「掉出列车」处死前，唯一豁免就是 `TarotAssemblyManager.havingMeeting` |
| 我们的倒带 | `FalseRealmManager` | 逐 tick 强拉位置（会把会议中的人拽走），收尾 `restore()` 按快照写回坐标 |
| 炸点 | — | 会议结束时 `havingMeeting` 已落，而某人被还原到会议场景坐标 ⇒ 下一 tick 整批 `FELL_OUT_OF_TRAIN` 处死 |

**修法（五处，全在 `role\FalseRealmManager.java`）**

1. 新增 `Rewind#tarotExcluded`：**粘性**集合（记进来就不再退出，因为会议可能在倒带中途结束）。
2. `tarotMeetingMembers(ServerLevel)`：`TarotAssemblyManager.findFoolPlayer` → `FoolPlayerComponent`，`inMeeting` 时返回 `meetingOriginalPositions.keySet()` + 愚者本人；整段 `catch (Throwable)` 返回空表（别的整合包没装 noellesroles 时不能让倒带崩）。
3. `trigger()`：开倒带时把当前参会者记进 `tarotExcluded`，**冻结循环跳过他们**（冻住会把投票/解散判定卡坏）。
4. `tickRewind()`：每 tick 重新认一遍参会者；`tarotExcluded` 里的人不拉位置、不复活。
5. `finishRewind()`：`restoreState && !tarotExcluded.contains(id)` 才 `restore()`。
6. 兜底：`AllowPlayerDeath` / `AllowPlayerDeathWithKiller` 里，倒带期间对 `fell_out_of_train` 一律 `false`（只拦这一种死因，真被刀杀的死亡仍照常发生、照常被倒带撤销）。

**取舍**：参会者这次倒带「不冻结、不拉回、不还原」——他们仍看得到灰窗遮罩，但位置与状态完全交给会议系统。等会议结束、下一次倒带时才会重新参与。

**验证**：`933/933`；jar `1,149,764` / `605E0107…`；`dist\`、服端 `HASH OK`（客户端整合包未复制，java 在跑）。未实机。

#### 11.21b 太渊附身时看得见已阵亡玩家的聊天 / 听得见他们的麦（2026-11-07 修）

用户原话：「太渊在附身的时候能看到别的已经阵亡玩家（旁观）的聊天栏打字和麦，你查看一下鹈鹕是这么做的」。

**先说鹈鹕是怎么做的（照抄它的结论，不照抄它的实现）**

- 鹈鹕**不管「看聊天」**：它只给肚内玩家挂 `ModEffects.CHAT_BAN`（`PelicanManager.java:121-124`），而 `CHAT_BAN` 的唯一生效点是 `NRInteractionEvents.java:247-253` 的**发送端**拦截（返回 false）—— 封的是「说」，不是「看」。
- 鹈鹕管语音的三件事：`shouldCancelVoice`（源 Mod 语音回调里的**第一优先级**，鹈鹕肚内直接默认禁）、`paranoidEvent` 改道、`onPelicanStash` 里 `connection.setGroup(null)` 把人从「Train Spectators」组里摘掉。
- 全仓**没有**鹈鹕专属的聊天 mixin ⇒ 「死人能看到聊天」不是靠过滤消息实现的。

**我们这边的根因**

| 现象 | 真因 |
|---|---|
| 附身时看得到死人的聊天 | 聊天栏显不显示是**纯客户端 HUD 开关**：`SREClient#refreshCache`（`:1441-1462`）在 `!cachedPlayerAliveAndSurvival` 时把 `canRender` 与 `cachedRenderVanillaHud` 都设成 true（死人/旁观者放行），活人才走 `ChatHudRules.canUseChatHud(Player)` 白名单。附身在服务端是 `SPECTATOR`，客户端这条判定还没把他算成活人 ⇒ 聊天栏对他敞开。**消息本身是按原版广播给所有人的**（全仓零接收端过滤）。 |
| 附身时听得到死人的麦 | 死亡时 `GameMode.java:796-798` 把 UUID 塞进 hidden 的 `Train Spectators` 组（`TrainVoicePlugin.java:52-63`，`Group.Type.OPEN`），客户端每 30s 又自己 `JoinSpecGroupPayload(true)` 补一次。而我们给附身挂了三道「算活人」的兜底（`PossessingAliveCheckMixin`），源 Mod 那条「死人 ↔ 旁观者」的语音规则就被绕过去了。 |

**修法**

1. `role\TaiyuanMechanics.java` 新增 `public static boolean isPossessing(ServerPlayer)`：`game.isRunning()` + `TaiyuanRoles.isTaiyuan(player)` + `data.getState() == POSSESSING`。**不能**用 `voicePartnerOf` 代替 —— 那个对「宿主」也返回太渊，会把宿主的麦一起掐掉。
2. `mixin\VoiceIsolationMixin.java` 在「配对放行」之后插两条硬规则（原第 2/3 条顺延为 3/4）：
   - `ban(dead->possessor)`：附身者听已阵亡者的麦；
   - `ban(possessor->dead)`：已阵亡者听附身者的麦。
   两条都用 `GameUtils.isPlayerAliveAndSurvival(...)` 判对方死活，注释里写明「这是 PossessingAliveCheckMixin 的副作用，必须在这里收回」。
3. 聊天：`client\XiaoyuAddonClient.java` 里 `ChatHudRules.cantUseChatHud.add(p -> TaiyuanClientSupport.isPossessingLocal());` —— 走官方规则表，`canRender` 与 `cachedRenderVanillaHud` 会同时变 false，比再写一个 `ChatComponent` mixin 便宜，也不动源 Mod。（曾先写过 `PossessingChatHudMixin` 注入 `SREClient#canRenderChatHud`，按「优先官方入口」的原则删掉了。）
4. 校验器 `tools\verify_xiaoyu_jar.ps1` 的语音断言同步改成 `voice: possessed hearer bans dead speakers (and the reverse)`，检查 `listen(open)` + 两个 `ban(...)` 标记。

**坑**：我第一版把注释写成中文，`tools\*.ps1` 的「纯 ASCII」断言立刻失败（`RESULT: 931/932`）—— 改英文注释。ps1 里**一个汉字都不能有**，这条已经踩过第二次。

**验证**：`933/933`；jar `1,150,245` / `D4D04D19…`；`dist\`、服端 `HASH OK`；客户端整合包未复制（java 在跑）。未实机。

#### 11.22 警长不该有「杀手透视」：canUseInstinct 的真实来源（2026-11-09 修）

**现象**：高小弟（警长）、长虹仙（警长）都能按本能看到玩家描框，跟杀手一样。

**结论**：不是 `habitrain_core` 给的，是我们自己的角色定义里开的。

1. 源 Mod：
   - `SRERole.java:1256` 构造器 `this.canUseInstinct = this.canUseKiller;`、`:1257` 把 `instinctNightVision` 也跟着这个值 ⇒ **好人/警长默认没有本能**；
   - `SREClient.java:1389-1404 isInstinctEnabled()` 必须 `role.canUseInstinct()` 为真才可能开；
   - `InstinctManager.java:227-259`：`InstinctType.DEFAULT` 在非杀手队伍不会走「杀手直觉」分支。
2. core 2.0.29 只有两道、都治不到自定义警长：
   - `com.habitrain.core.client.mixin.InstinctSheriffGateMixin`（`@Mixin(value = SREClient.class, remap = false)`）只在 `role.identifier() == TMMRoles.VIGILANTE`（**原版警长 id**）且 `habitrain$hasExplicitInstinctGrant(role)` 为假时把 `isInstinctEnabled` 强压成 false；
   - `InstinctKillerTeamMixin.habitrain$noSheriffXray(role)` = `role != null && !role.isVigilanteTeam() && role.isKillerTeam()`，只处理「警长队伍又算杀手」这种。
3. 我们开的四处：
   - `AddonRoles.java:292-293` v2 `RoleVisibilityProfile.canUseInstinct()` + `:392` `.setCanUseInstinct(true)`（当年为觉醒绿框加管线）；
   - `GaoxiaodiRoles.java:142-144` 同一段 + `:215` `.setCanUseInstinct(true)`（当年想让他「摸到荒」）。

**修法**

- `role\GaoxiaodiRoles.java`：删掉 `.visibility(...canUseInstinct()...)` 与 `.setCanUseInstinct(true)`、删 `RoleVisibilityProfile` import，并在原处留注释「警长不该有杀手直觉」。
- `role\AddonRoles.java`（长虹仙）：**保留** `.setCanUseInstinct(true)`（本能管线要能开），紧跟一行 `.setAllInstinctType(io.wifi.starrailexpress.api.InstinctType.NONE)` —— 非觉醒期按本能什么都不描；觉醒期绿框不受影响，因为 `client\XiaoyuInstincts` 挂的是 `RoleInstinctEvents.OBSERVER_HIGHLIGHT_EVENT`，`InstinctManager.java:213-225` 先于类型判定执行，命中即 `custom(GREEN)` 返回。

**验证**：`933/933`；jar `1,150,168` / `1A84AE09…`；`dist\` 已更新；客户端整合包与服务端未更新（java 在跑 / 未重启）。未实机 —— 需要确认「高小弟按本能无框」「长虹仙觉醒 10 秒仍有绿框」。

**2026-11-09 追加（用户定案）：「觉醒技能解锁本能，效果结束后再锁本能」**

- 角色定义层**不再给**长虹仙 `canUseInstinct`（`AddonRoles` 里 `.visibility(canUseInstinct())` 与 `.setCanUseInstinct(true)` 都删了，只留 `.setAllInstinctType(InstinctType.NONE)` 兜底）。
- 改成**客户端按觉醒状态动态上锁**：`client\XiaoyuInstincts.java` 注册 `ClientTickEvents.END_CLIENT_TICK` → `tickAwakenInstinctLock(LocalPlayer)`：`SREClient.gameComponent.getRole(player)` 是长虹仙时，按 `ChanghongXianRoleData.isAwakenActive()` 去 `role.setCanUseInstinct(awake)`。只改客户端镜像，服务端定义不动 —— `SREClient.isInstinctEnabled()` 读的就是这份镜像，所以 HUD 与按键效果跟着觉醒窗口走。
- 为什么不靠 Mixin：`isInstinctEnabled()` 是静态读取，改镜像里的标志位等效且便宜；`InstinctType.NONE` 继续兜住「万一别处把本能打开」时的玩家描框。
- 绿框本身不受影响：`OBSERVER_HIGHLIGHT_EVENT` 回调只认 `isAwakenActive()`，且 `WorldRendererMixin` 无条件调 `getCachedInstinctHighlight`。
- 校验器同步：原 `role: instinct pipeline enabled (setCanUseInstinct)`（查角色字节码）改成 `role: instinct unlocked only while awakened (client tick)`（查 `XiaoyuInstincts` 字节码）；源码级新增「角色定义不许再给 setCanUseInstinct(true)」+「`setCanUseInstinct(awake)` 存在」两条。
- 验证：`934/934`；jar `1,150,662` / `864607F6…`；`dist\` 已更新。未实机：觉醒 10 秒内本能键可用、结束后立刻锁回。

---

#### 11.23 倒戈者：判胜与击杀/死亡分栏都按「杀手中立」（2026-12-09 修）

**现象**：他的击杀/死亡在统计里记进平民栏，与结算画面的中立栏对不上；另外「只剩倒戈者 + 最后一名平民」会立刻判好人胜。

**原因**：2026-12-03 方案 B 让他保留原职业，官方胜负循环（`SREMurderGameMode.java:449-461`）与统计分类（`GameMode.java:342-350` / `:383-391`）都按**角色对象**判定，名单里的人既不算平民也不算杀手。

**修法**（全部在 `mixin\TraitorFactionMixin` / `TraitorTeamKillStatMixin` / `Traitors` / `AddonRoles`）：

1. **存活计数不改**：`canIncreaseSurvivingKillers` 不包。用户 2026-12-09 定案，倒戈者的设计口径是「归属中立偏杀手阵营，随杀手阵营获胜」，即**杀手中立**，与官方 `wind_yaose`（`ModRoles.java:422-428`，`setNeutrals(true).setNeutralForKiller(true)`、`canUseKiller=false`）同类。官方 `SRERole#isKiller()`（`:269`）把 `isNeutrals` / `isNeutralForKiller` 都排除，所以杀手中立不算杀手存活 → 真杀手全灭时 `tickServerGameLoop:461` 直接判 `PASSENGERS`，他即使活着、握着刀也判负。这是**官方口径，不是 bug**。
   - 依据：全仓只有辉夜（`THKaguyaRole.java:52`）和妹红（`THMokouRole.java:23`）重写 `canIncreaseSurviving*`，理由都是「死亡后复活后仍在场」；官方也没有任何「中立 + 有刀」的角色，所以这一格官方是空的，我们按最接近的「杀手中立」处理。
2. `TraitorTeamKillStatMixin` 新增四个 `WrapOperation`：凶手是倒戈者 → `incrementTotalCivilian/SheriffKills` 改记 `incrementTotalNeutralKills`；受害者是倒戈者 → 对应 Deaths 改记中立死亡。仍复用同一个 `XIAOYU_KILL_STACK` 调用栈（嵌套 `killPlayer` 安全）。
3. `AddonRoles.clearRoundState` 显式调 `HuangRoleData#clearBloodTargets()`（原来是没人调用的死方法），给「开局名额」加一道保险。
4. `Traitors.registerJoinSync` 改成**空表也发包**：客户端整表替换，重连时不留上一局名单。
5. `Traitors` 类注释按现行为重写（旧列表还写着 12-03 已删掉的注入，属于文档漂移）。

6. **芙兰/幽魂的存活统计**（2026-12-09 17:52 用户选「第 3 档」）：新增 `mixin\TraitorLastStandCountMixin.java`，`@WrapOperation` 只作用于 `GhostPlayerComponent#checkLastStand` / `#checkFuranLastStand` 里的 `SREGameWorldComponent#getRole(UUID)` 调用——倒戈者返回 `null`，循环的 `if (role == null) continue` 让他两边都不算。不碰胜负判定、不碰其他角色、不碰网络包。
   - 为什么是 addon 侧兜底而不是等上游：上游那两个方法读的是**角色对象**上的 `isInnocent()`，对象全服共享，没法区分「同一张卡、不同阵营」的玩家；`require = 0` 让上游重命名/挪方法时静默失效而不崩客户端。
   - 上游建议改法（已写进给上游的 issue 草稿）：`:163`/`:197` 的 `role.isInnocent()` 换成 `gameWorld.canIncreaseSurvivingInnocents(p)`，`:198` 的 `role.canUseKiller()` 换成 `canIncreaseSurvivingKillers(sp)`，其余两个条件保留。上游合了之后**删掉这个 Mixin 即可**，两边算出来一样。

**不改**：黑灯受众。`SREWorldBlackoutComponent.java:118` 仍按角色对象判（`!canUseKiller() && !isNeutralForKiller() && !canIgnoreBlackout`），用户实测「关灯后倒戈者实际不受影响」，动它风险大于收益。

**验证**：`.\gradlew.bat build --no-daemon` → `62/63 checks passed, 0 failed, 1 skipped`；产物 `build\libs\xiaoyu-1.1.0.jar` 2,892,499 字节（2026-12-09 17:53，SHA256 `A9D922D5…`），`javap` 确认 `xiaoyu$skipTraitorInLastStandCount` 在包内、注解 `target` 指向 `SREGameWorldComponent#getRole(UUID)`。**未实机**，需确认：① 只剩倒戈者 + 1 平民时**立刻判好人胜**（官方杀手中立口径）；② 真杀手还在时他杀掉最后一名平民 → 杀手胜、他记中立胜；③ 他被杀 → 好人胜；④ 统计面板里他的击杀/死亡落在中立栏；⑤ 真平民死光时芙兰背水一战/幽魂读秒能正常触发。

---

## 12. 酒狐 `xiaoyu:jiuhu`（2026-11-29 第一～三阶段落地）

设计定稿：`docs\jiuhu-design.md`（470 行，22 项决策 + 台词表 + 授权说明）。本节只记**实现落点与踩到的坑**。

**已实现（服务端规则，未实机验证）**

| 阶段 | 内容 | 文件 |
|---|---|---|
| 1 | 注册、状态、喂食、认主（E 面板）、好感 0-5、阵亡→墓碑、右键复活、主人离场处理 | `role\JiuhuRoles/JiuhuRoleData/JiuhuMechanics/JiuhuLines`、`entity\JiuhuTombstoneEntity`、`event\JiuhuEvents`、`network\JiuhuBindC2S`、`client\JiuhuPanelScreen/JiuhuControlKeys/JiuhuClientSupport/JiuhuTombstoneRenderer` |
| 2 | 五子棋（单方块 + 3×3 `VoxelShape` + BER 手绘、G 放置/收回、10s 放置 CD、胜利 3 分钟 CD、7 条中断） | `block\JiuhuGomokuBlock/JiuhuGomokuBlockEntity/AddonBlocks`、`role\JiuhuGomoku/JiuhuSkills`、`client\JiuhuGomokuRenderer` |
| 3 | 蛋糕（Lv5 发放，任何人右键变新酒狐，互不影响主人） | `item\JiuhuCakeItem`、`AddonItems.JIUHU_CAKE`、`role\JiuhuMechanics#transformIntoFox/giveCake` |

**关键决策（都有用户原话兜底，改之前先看 `docs\jiuhu-design.md`）**

- 死亡走 **A 路径**：`OnPlayerDeath` 触发时官方已经 `setGameMode(SPECTATOR)` 且尸体已生成，所以回调里直接「按 UUID 找 `PlayerBodyEntity` 并 discard + 建墓碑 + `setPenaltyWithCameraLimit(-1, 墓碑, true)`」。**阵亡不清背包、不清金币**（用户 2026-11-29 明确纠正，别按原版死亡直觉写）。
- 墓碑是**普通 `Entity` 子类**，不是 `Mob`：`Entity` 上没有 `isPersistenceRequired()` / `removeWhenFarAway()`，`checkDespawn()` 本身是空实现，天生不会被清 —— 别照 Mob 抄这两个 `@Override`（会编译不过）。
- 五子棋**是技能不是物品**：棋盘用 `setBlockAndUpdate` 放（冒险模式也能放），收回是同维度不限距离 `discard`；冷却自己按状态拦，`RoleSkill.cooldownSeconds(0)` 避免和官方冷却叠两层。
- 棋盘渲染先用 `RenderType.debugQuads()` 手画（无贴图、无 geckolib）；`getRenderShape` 必须 `INVISIBLE`，否则原版会拿 `models/block` 去烘方块模型。
- 台词气泡靠客户端 mod `talkbubbles` 从聊天消息里解析玩家名，所以 `JiuhuLines.speak` 只广播 `Component.literal(玩家名 + " ")` + 翻译键，**不要自建头顶渲染**。
- 好感 6 次喂食：喂食者 1 次 → Lv0（只能被选成主人）；主人再喂 5 次 → Lv1..5。喂错种类只扣**主人**好感，最低 Lv1。
- 复活消耗：主人 SAN 变 1/9（`mood.setMood(mood.getMood()/9f)`）+ 清主人全部物品（含钥匙信件）+ 金币清零；酒狐自己不清。**一局只能被复活一次**（2026-12-10 用户定案）：复活成功置 `JiuhuRoleData.revived`，第二次死亡 `onFoxDeath` 的 `canTomb` 判 `!isRevived()` → 不再生成墓碑，只给主人一条 actionbar `message.xiaoyu.jiuhu.revive_used`；换主人不重置，处决/会议的 `forceKill` 也占这次数。校验器有 `B06` 断言防回退。

**踩坑**

- 1.21.1 的 `Inventory` 没有 compartment API，清背包要「先捞出要留的 `TMMItems.KEY` / `ModItems.LETTER_ITEM`，再 `clearContent()` 加回」。
- `UseItemCallback` 返回 `InteractionResultHolder<ItemStack>`（不是 `InteractionResult`）；`use` 里客户端要先返回 `success` 才会做使用动作。
- pwsh 里 `Select-Object` 管道会把 gradle 退出码变成 1，输出里有 `BUILD SUCCESSFUL` 就正常。

**验证**：`build --no-daemon` → `RESULT: 965/965 checks passed`、`BUILD SUCCESSFUL`；`dist\xiaoyu-1.0.0.jar` = 1,209,281 字节 / `49E49BC6…`。**未实机**：喂食判定、墓碑锁相机、复活扣 SAN、五子棋落子与中断、蛋糕变身都还没在游戏里跑过。

**已实现**：第四阶段 winefox 模型渲染与 27 条语音。狐狸模型由客户端渲染器替换玩家模型，酒狐本身不采用 JEB_ 的随机玩家皮肤。
- 2026-11-30：认主入口从「独立 E 面板」改成「背包内点头像」（用户要求 E 保持开背包，与太渊一致）。删了 client\JiuhuControlKeys.java、client\JiuhuPanelScreen.java，新增 client\JiuhuHeadWidget.java，注入点在 mixin\client\InventoryPlayerGridMixin.java。
- 2026-11-30（性能优化，用户拍板只做两项）：① `JiuhuRoles.isJiuhu(Player)` 加「本层有没有酒狐」早退（`clientHasFox`，由 `JiuhuFoxRenderSupport#tickPresence` 每 tick 刷），因为 `Entity#getEyeHeight()` 是全局热方法，没有酒狐的对局里每次只做一次布尔判断；② 渲染同步里 `setItemSlot` 改成 `ItemStack.matches` 不同才写（避免每帧白跑 `onEquipItem`），棋盘状态 `RoleData.getNullable` 按 tick 缓存到 `BOARD_PLACED`。顺带清死代码（`JiuhuFoxEntity.SIT`、`JiuhuEvents.asTombstone/isFox`）、合并两份 `isJiuhu`、把 `clearAll()` 接到 `ClientPlayConnectionEvents.DISCONNECT`（原来没人调用，换世界会攥着旧 `ClientLevel`）。**用户明确否掉距离 LOD**（远处不画不好），也不动模型几何。970/970，jar `FF198344`。
- 2026-12-16：修复 JEB_ 生效时酒狐模型退回原版玩家模型的问题。随机修饰符分配排除酒狐，强制或手动分配时由 `ModifierAssigned` 回调移除 JEB_。墓碑仍对追踪范围内玩家可见，只有复活操作限制主人。
- 2026-12-16：为酒狐增加 `ServerPlayer.die()` 外部阵亡兜底。决斗等外部系统绕过 `GameUtils.killPlayer` 时，改走官方判死流程，确保尸体清理、墓碑生成和 `OnPlayerDeath` 善后仍能执行。

### 2026-11-30 追加：变声器做成技能（Y 切换）
- 第二技能 `xiaoyu:jiuhu_voice`（显示名「变声器」），排在五子棋后面：官方 **Y**（`key.noellesroles.next_ability`）切技能，**G**（`key.noellesroles.ability`）按一下换档：1 → 2 → 3 → 关 → 1。
- 档位存在 `JiuhuRoleData.voiceLevel`（0 = 关，1..5；默认 2，取「能听出变化又不塑料」的中间档），不再用全局静态值——一局可以有多个酒狐，各管各的。
- 效果只是 `VOICE_HELIUM`（无粒子无图标），音高倍率 `1.3 + (level-1)*0.25`：1 级 ≈1.30、2 级 ≈1.55、3 级 ≈1.80；再高就是花栗鼠，所以循环上限取 3（`/xiaoyu jiuhu voice <1-5>` 仍可手动设到 5 试听）。
- 真正的变调在**听者客户端**的 SRE `VoiceExtraEffectsPlugin` 里做（WSOLA）；说话的人自己听不到，且必须装并连上 SVC。
- 验证：`build --no-daemon` → 973/973，jar `2A051E68`，`dist` 与整合包均已覆盖；**未实机**。
### 2026-11-30 追加：小鱼拍板的六条（实现已按此改）

- 吃蛋糕变酒狐：**清空原职业物品，只留房间钥匙与信**（不清金币）——杀手吃蛋糕不能白带刀。
- 狐耳狐尾：**放弃不做**（模型不做了；主人赢棋仍然只给 100 金币 + 好感 +1）。
- 好感度 HUD：**粉色小爱心 + 「好感度 x/5」**（字也是粉色），底部居中，只画给自己。
  贴图 `assets/xiaoyu/textures/gui/jiuhu_heart.png`（9×9，程序化生成）。
- 墓碑碰撞箱：**不调**，保持 0.8×1.2。
- 19 套换装：**不做**，只带基础款 winefox。
- 旧职业 RoleData 残留：**不管**（别人要求过的行为，我们不兜底）。
- 处决/会议这种 `forceKill`：**确认也会留墓碑**，这是预期行为，不加例外。


## 2026-12-02 开发基线升级到 habitrain_core 2.0.39

- 官方发布 2.0.39（`E:\桌面\habitrain_core-2.0.39.jar`，21,848,143 字节），服务端已用新版；本工程开发基线同步切换。
- 改动：`build.gradle` 的 `modImplementation files("libs/habitrain_core-2.0.39.jar")`；`fabric.mod.json` 的 `depends.habitrain_core` 由 `>=2.0.26` 提到 `>=2.0.39`；`tools/verify_xiaoyu_jar.ps1` 的对应断言同步。
- 双版本实测：本工程源码对 **2.0.26 / 2.0.39 都能 `compileJava` 通过**（v2 API 是纯增量）。
- 2.0.39 相对 2.0.26 的差异：`RoleFactionProfile.Builder` 新增一组 boolean 重载（`killer()/innocent()/neutral()/vigilanteTeam()/neutralForKiller()/neutralForInnocent()/mafiaTeam()`）、`RoleVisibilityProfile.killerBuilder()`、`RoleKey.parse(String)`、`ManagedSRERole` 多一个 `definition` 字段；**`applyCommonProfiles` 里 `setNeutralForKiller` 与 `setNeutrals` 的执行顺序对调**（先 neutralForKiller 后 neutrals）。本工程角色都写了显式 `.notNeutral()`，两版最终结果一致，不受影响。
- 教训：为验证换版本，曾用 `Get-Content … | Set-Content -Encoding UTF8` 改 `build.gradle`，PS 5.1 按 GBK 读、UTF8 写，把中文注释写坏并吞掉换行（`compileOnly voicechat-api` 被并进注释）。**改含中文注释的文件一律用 write/edit 工具**，已整份重写修好。

### 2026-12-06 太渊附身后按 G 脱离不了（根因：原版一键一绑定）

**现象**：附身成功后按 G 没有反应，卡在附身里出不来。

**根因（不是我们的包/状态机，是原版按键分发）**：

- 1.21.1 的 `KeyMapping` 里 `MAP` 是 `Map<Key, KeyMapping>`，构造器**无条件 `MAP.put(key, this)`**，
  而 `KeyMapping.set(Key, boolean)` 只取 `MAP.get(key)` 这**一个**。
  也就是说：**同一个键绑多个动作时，只有最后注册的那个能收到点击**（控制界面里显示的红字冲突就是它）。
- 玩家 `options.txt` 里 G 上同时挂着三个：`habitrain_core.drone_scan`、`noellesroles.ability`、
  `xiaoyu.taiyuan.detach`。官方技能键在我们之后注册 → 我们的 mapping `consumeClick()` 永远返回 false
  → `TaiyuanControlKeys` 里 `while (detachKey.consumeClick())` 一次都没进过。
- 同一问题也影响 Y（`xiaoyu.taiyuan.exit_realm` vs `stupid_express.switch_personality`）。
- E（选人面板）反而是靠「vanilla 背包界面出现后替换成我们的 Screen」工作的，所以没暴露。

**修法**（`client\TaiyuanControlKeys.java`）：G / Y 不再依赖 `consumeClick`，
改成每个 client tick 用 `InputConstants.isKeyDown(window, boundKey)` 读 GLFW 状态 + 边沿检测
（`lastDetachDown` / `lastExitRealmDown`），有界面（聊天/背包）时不触发。
键码用新增的 `mixin\client\KeyMappingAccessor`（`@Accessor("key")`）读**当前**绑定值，
玩家在控制里改键仍然生效。按下时官方技能键照样会响应——旁观者技能链在
`RoleSkill.java:441` 的 `if (!player.isSpectator())` 处 return，没有副作用。

**教训**：以后给本工程加「只在某个特殊状态才用的按键」，不要和官方技能键抢同一个键再用 `consumeClick`；
要么轮询 GLFW，要么另绑一个没人用的键。

## 2026-12-06 认领大神优化版（分支 adopt-expert，提交 9b670f7）

- 来源：`临时_20261206.tar.xz` 里 `临时/xiaoyu/xiaoyu/`（306 文件 / 156 java / 21,523 行）。差异报告 `E:\yuanma\_intake_20261206\EXPERT-CHANGES.md`（改动 109、新增 16、删除 0）。
- 基线：`star_rail_express 5.0.0`、`habitrain_core 2.1.2`（依赖声明 >=2.1.0）、`mod_version 1.1.0`；jar 名字随之变成 `xiaoyu-1.1.0.jar`。
- 移植内容：宿主占用锁、里世界回滚快照、回合生命周期（beginRound/所有权标记）、刷新配置 v2（`xiaoyu-spawn-meta.json` + revision）、管理终端并发编辑（EditSession/EditConflict）、按键改为借官方 `abilityBind` + 读写原版 `clickCount`、注册自检 + `XiaoyuMixinPlugin`（`required:true`）、酒狐渲染器重写（自写 bake/renderRecursively）、`/xiaoyu jiuhu voice` 试听、`ChanghongBowEnchantments` 独立类、7 个 JUnit 测试、`tools/verify_xiaoyu_jar.py`（62 条）。
- 我们保留：`HuangRoles` 删掉 `.setNeutralForKiller(false)`（否则荒被 `isNeutrals=true` 打回中立栏）、倒戈者改回「中立结算」、`/xiaoyu spawn` 诊断、中文名「小鱼」。
- 按用户要求：删除 `MutePsychoDroneMixin`（连可选 mixin 配置一起删）；保留大神的「复活必须站墓碑 6 格内」；GeckoLib 仍按大神的写法打内嵌 jar（整合包侧的独立 geckolib 由小鱼删除）。
- 校验：`build --no-daemon` → `RESULT: 62/63 checks passed, 0 failed, 1 skipped`，19 个单测全绿；产物 `build\libs\xiaoyu-1.1.0.jar` 2,884,242 字节 / `6C9ABDB5`，已复制 `dist\xiaoyu-1.1.0.jar`。
- 本机注意：Windows 商店的 `python.exe` 是占位壳，`gradlew verify` 会退回 PowerShell 校验器；要跑大神那份 Python 校验需 `set XIAOYU_PYTHON=<真 python 路径>`（本机可用 bundled python）。
- **未部署整合包**：本机整合包还是 SRE 4.3.0 + core 2.0.39，1.1.0 的 `depends` 会在加载期直接拒载。等小鱼把包升到 SRE 5.0.0 + core 2.1.x 后再复制 jar。

## 2026-12-06 最新版本 1.1.0（main 合入，含本轮全部修复）

- 分支 `adopt-expert` 已快进合入 `main`，`main` 头 = `087c645`。提交序列：`9b670f7`（认领优化版/新基线）→ `6d2dca1`（文档）→ `bd6f2aa`（太渊脱离服务端权威 + 万业真血原子化）→ `7fcb9a8`（五子棋九格 + 吃喝任务 50% + 太渊 Y 键与文案）→ `087c645`（游魂 15 秒文案统一）。
- 这一轮相对大神原版的改动：
  1. **太渊按 G 不脱离/延迟**：客户端不再依赖「本地同步状态」，附身/里世界里也接管官方技能键，统一发 `TaiyuanDetachC2S.AUTO`，由服务端按真实状态分派 `DETACH_TO_REALM` / `EXIT_REALM`；客户端 4 tick 去抖，顺带修掉「刚进里世界就出来」。
  2. **万业真血扣款/复活原子化**：同 tick 去重（不再是 20 tick 节流，避免吞掉合法重试）；`REVIVING` 重入锁 + 先占名额、先扣 100 金币再复活，失败退款；清掉目标周围所有同名尸体，避免「复活出两个」。
  3. **五子棋改真 3×3 九格**：`JiuhuGomokuBlock` 加 `PART` 属性，九格同一方块类型、只在中心格放方块实体；右键任一格都换算到中心棋盘；拆任意一格级联拆整盘；放置失败整盘回滚。
  4. **酒狐吃喝任务 50%**：`JiuhuTaskBiasMixin` 在 `generateTaskInternal` RETURN 处，只对酒狐把结果替换成未占用的 EAT/DRINK（50%），不动其他角色。
  5. **太渊 Y 键与文案**：`exitRealmKey` 默认 `Y`（G 也能提前结束）；介绍页深绿色、2 格、15 秒 CD、3 格、游魂 15 秒，与实现一致。
  6. **游魂 15 秒**：介绍/简介与进入游魂的 actionBar 提示统一（此前介绍写 25 秒是旧文案）。
- 校验：`build --no-daemon` → `RESULT: 62/63 checks passed, 0 failed, 1 skipped`，19 个单测全绿。产物 `build\libs\xiaoyu-1.1.0.jar` **2,888,250 字节 / `88116507`**，已复制 `dist\xiaoyu-1.1.0.jar`。
- 给上游的缺陷清单：`docs/HANDOFF-2026-12-06-upstream.md`（芙兰背水一战的双口径、`setNeutralForKiller` 副作用、结算分栏语义、`NoSuchMethodError` 兼容、原版一键一绑定提示）。
- 部署前提（未做）：整合包需先升到 `star_rail_express 5.0.0` + `habitrain_core 2.1.x`，并**删掉整合包里独立的 `geckolib-fabric-*.jar`**（1.1.0 已内嵌 GeckoLib，同 id 会拒载）；服端 jar 同样待停服后上传。
- 芙兰（倒戈者按角色对象计数导致背水一战不触发）：**上游修法已定、issue 草稿已备**（见 §11.23 第 6 条）；本工程先用 `TraitorLastStandCountMixin` 做局部兜底（只作用于那两个计数方法），上游合了之后删掉即可。

## 2026-12-10 上游 12-10 重构适配（Mike 补丁 + 基线重建）

- **上游改了什么**：`StarRail-Express` 12-10 大重构（上游 `1a7b407`）删掉了 `ModItems.SMOKE_PELLET`；把 `SREPlayerTaskComponent` 的 `disabledTasks` 字段改成私有方法 `getDisabledTasks()`（`SREPlayerTaskComponent.java:284`），`player` / `tasks` 变成 `final`。本工程因此编译期直接断（`cannot find symbol` / `Shadow field was not located`）。
- **Mike 的适配补丁 `d35a9a9`**（2026-12-10 15:33，已合进 `main`）：`XiaoyuActionGate` / `TaiyuanEvents` 删掉 `SMOKE_PELLET` 两处引用；`JiuhuTaskBiasMixin` 的 `@Shadow` 从字段改成方法 `getDisabledTasks()`，并给 `player` / `tasks` 加 `@Final`。本工程不需要再动这些点。
- **基线重建**：SRE `1a7b407` → `star_rail_express-5.0.0.jar` **13,642,499 字节**；core `335b57e` → `habitrain_core-2.1.2.jar` **12,926,268 字节**（比 12-08 的 12,652,920 涨 1.7MB，新增乘客名册 / 角色档案 GUI）。两个 jar 替换进 `libs\` 后 `build --no-daemon` = `62/63 checks passed, 0 failed, 1 skipped`。
- **里世界道具口径（2026-12-10 用户定案）**：里世界只放行通用烟雾弹 `SMOKE_GRENADE`；幽鹭的 `YOULU_SMOKE` 是角色技能道具，**不算烟雾弹、不放行**。这条只作用于太渊——`XiaoyuActionGate.isItemBlocked`（客户端）和 `TaiyuanEvents` 的 UseItem 回调（服务端 `TaiyuanEvents.java:285`）都先判太渊身份/状态，其它角色直接 `pass`，进里世界也不受影响。
- **本机构建环境补充**：`verify`（第 1 层校验）需要 Python 3，而这台机器 PATH 里的 `python.exe` 是 Microsoft Store 的占位符（跑起来只弹商店）。2026-12-10 起用 `tools\python-path.txt`（一行绝对路径，已加 `.gitignore`）指向随 DSH 自带的 Python 3.12.14：`C:\Users\yvjingyuan\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe`；换机器时删掉该文件、改设 `XIAOYU_PYTHON` 或装 Python 3 即可。
- **交付**：产物 `build\libs\xiaoyu-1.1.0.jar` **2,892,536 字节 / `FACE87DF578E8427F75204B1FA80AED53B3822357DBDF8C895E44720A5FA42AA`**（2026-12-10 18:03 重编），已复制 `dist\`；整合包与服端待「游戏退出 / 服务器停机」后替换。

## 2026-12-14 适配 SRE 分观察者职业视图（倒戈者名牌修复）

- **根因**：SRE 12-14 更新（上游 `26e3a11`）把职业视图改成按观察者快照下发（`RoleVisibilityService.snapshot`），
  只按角色对象判定 `own.isKillerTeam()` / `role.isVisibleKillerTeammate()`。倒戈者保留原平民职业、
  只在 `Traitors` 里记 UUID，官方快照看不到他：杀手收不到倒戈者的 `roles/teammates`（角色名行、
  「杀手帮凶」、头像下「杀手同伙」全没了），倒戈者自己也收不到杀手队友名单；另外 `Traitors.mark/sync`
  之后没有触发角色视图重发。
- **改动**：
  - 新增 common Mixin `mixin\RoleVisibilityTraitorMixin.java`（`@Mixin(RoleVisibilityService.class)`，
    `snapshot(ServerPlayer)` TAIL）：仅在 PLAYING 访问级别下，杀手查看者补倒戈者目标的
    `teammates` 与可见角色；倒戈者查看者补所有杀手侧目标与倒戈者；尊重 `isHideRoleInfoWhenSeen`，
    旁观/结算/未开始不补。
  - `role\behavior\WanyeBloodMechanic.java`：`Traitors.mark/sync` 后补
    `SRERoleWorldComponent.KEY.get(dead.level()).sync()`，让在线客户端立刻收到新快照。
  - `client\YaqiPlayerHeadWidget.java`：「杀手同伙」优先读 `isVisibleTeammate(id)`（v2 队友标记），
    保留原角色对象判断兜底。
  - `xiaoyu.mixins.json` 注册 `RoleVisibilityTraitorMixin`。
- **基线**：本机重建 `star-rail-express`（`26e3a11`），`libs\star_rail_express-5.0.0.jar` 换为
  **14,077,662 字节 / `F4FC06AD4C7B7AF3F6E280022D62CB3FCA1AA8BD7C23A57FC1796D2582DE7FB6`**；
  core 仍用 12-10 的 `habitrain_core-2.1.2.jar`（本次未重建）。
- **验证**：`build --no-daemon` → `RESULT: 63/64 checks passed, 0 failed, 1 skipped`（BUILD SUCCESSFUL）；
  产物 `build\libs\xiaoyu-1.1.0.jar` **2,898,148 字节 / `252E1C2588471F64B94EECBEA47863DB7FF3C851FEE4BA3B1489D26088D268DE`**，
  已复制到工作区 `dist\xiaoyu-1.1.0.jar`。**未实机验证、未上传服端**。

## 2026-12-16 重新构建团队基线并修正倒戈者职业视图

- 先将 SRE 5.0.0（`26e3a11`）的开发包发布到本机 Maven，再构建 Core 2.1.2（`f12b5f0`）。本次 Core 编译和测试通过。更新本地编译依赖，验证器默认对照同工作区的 `../star-rail-express`，仍可用 `SRE_SRC_DIR` 指定其他源码目录。
- 取代 12 月 14 日的快照尾部补写。补写直接读取原职业，绕过了官方伪装处理。现在只在官方快照的三处队友判断补充玩家的倒戈状态，由官方处理隐藏、伪装、查验与旁观权限。妖姬头像只认快照队友标记，避免把查验到的职业误当队友。
- 增加 `RoleVisibilityContractTest`，检查快照注入点和目标条目。上线前仍需在同一 SRE 基线实测倒戈前后双向名牌、伪装、查验、旁观与重连。

## 13. 版本库与同步规则（2026-12-07）

- **云端权威**：`Appletrain/xiaoyu-addon`（本工程）、`Appletrain/pifu-mod`（皮肤包），均为私有仓库。
- **动手前先同步**（硬性）：
  1. `git pull --ff-only`，确认在 `Appletrain/*` 的最新 `main`；
  2. 对照主 mod `Appletrain/StarRail-Express-Further-modifications` 最新提交（当前基线 `3d82285`，2026-12-16）与 `libs\` 里的 jar 版本，别拿老基线开发；
  3. 基线不一致就先换 jar、`build --no-daemon` 全绿、提交，再写需求。
- **每次交付都推云端，但推送要先经小鱼同意**：`commit` → 征得同意 → `push main` → 打 tag → 再征得同意 → `push tag`。AI Agent **不得自行 push**，没同意就只留本地提交。
- **当前基线**：SRE `5.0.0`（提交 `91248fc`，jar 14,463,037 字节）/ core `2.1.2`（编译基线，提交 `3d82285`，jar 13,855,502 字节）/ GeckoLib `4.9.2`（打包进 jar，整合包要删掉独立 geckolib）。

### 13.1 工作区同步脚本 `sync.ps1` / `sync.sh`（2026-12-11 记录，尚未在本机使用）

> 这两条是**团队工作区**（`Appletrain/appletrain-workspace`）的拉取命令，不是本工程自己的构建命令。脚本在仓库根：`sync.ps1`（Windows）/ `sync.sh`（Linux/macOS），不是每个 mod 仓库里的东西。本机目前没跑过，等小鱼决定什么时候用。

**一、首次在新电脑上从零拉取（clone 工作区 + 拉齐所有子仓库）**

```powershell
# Windows PowerShell：clone 工作区 -> 进目录 -> 跑同步脚本
git clone https://github.com/Appletrain/appletrain-workspace.git; cd appletrain-workspace; powershell -ExecutionPolicy Bypass -File .\sync.ps1
```

```bash
# Linux / macOS
git clone https://github.com/Appletrain/appletrain-workspace.git && cd appletrain-workspace && ./sync.sh
```

- `-ExecutionPolicy Bypass` 只是**这一次**绕过 PowerShell 的脚本执行策略（本机默认可能是 Restricted），不修改系统设置；如果你已经放行过，直接 `.\sync.ps1` 就行。
- 脚本按 `workspace.manifest.json` 逐个 `mods/*` 克隆：目录不存在就 `git clone --branch <manifest 分支>`，所以 **`mods/xiaoyu` 也会被自动 clone**，不用单独拉。

**二、日常一键更新（工作区已经存在）**

```powershell
# Windows PowerShell，在 appletrain-workspace 根目录执行
powershell -ExecutionPolicy Bypass -File .\sync.ps1
```

```bash
# Linux / macOS
./sync.sh
```

**脚本实际做了什么（按 `sync.ps1` 源码，185 行）**

1. **工作区自己**：工作区仓库干净才 `git pull --ff-only`；有本地改动就打印 `local edits present; skipping workspace pull` 跳过。
2. **`-ConfigureMaven`（可选）**：用 `gh` 把 `gpr.user` / `gpr.key` 写进 `~/.gradle/gradle.properties`，供 GitHub Packages 拉依赖；本机没装 `gh` 时只提示手动配置。
3. **第三方 jar（`shared-libs\`）**：**只在目录为空时**从 `workspace.manifest.json` 的 `vendor_release_repo` / `vendor_release_tag` 下载（先试 `gh release download`，失败回退 GitHub Releases API）。已经有 jar 就不动，**不会自动升级**。
4. **每个子仓库**：没有 `.git` 就 clone；有未提交改动则打印 `[DIRTY-SKIP] ... has uncommitted changes; skipping pull` **直接跳过**；干净才 `fetch` + `checkout <分支>` + `pull --ff-only`。
5. **`-Build`（可选）**：同步完接着跑 `build-all.ps1` 做 L1→L4 全量构建；不加就只拉代码、不构建。

**使用前要知道的四件事**

- **有本地改动的仓库会被静默跳过**（只打 `[DIRTY-SKIP]`）。我们平时 `mods/xiaoyu` 经常有没提交的改动，所以跑完要自己翻输出确认哪些仓库真的更新了，别以为「脚本跑完 = 全是最新」。
- **只做快进**（`pull --ff-only`）：本地和远端分叉时它会失败，不会替你 merge/rebase —— 就像 2026-12-11 推送前那样，需要手动 `git fetch` + `git rebase origin/main`。
- **会切分支**：脚本会 `checkout` 到 manifest 里的分支（一般是 `main`）；你在别的分支上做实验时别跑，否则被切走（有未提交改动时该仓库会被跳过，算是兜底）。
- **不部署**：脚本不碰整合包、不碰远端服；部署仍然按 §3 的交付流程（游戏退出后复制、SFTP 上传前确认停机）。

## 2026-12-16 固定 CI 上游提交

工作区滚动发布的同版本 SRE 曾缺少职业视图接口，导致云端编译失败。CI 读取 gradle.properties 中两个完整提交号，按 SRE、Core 顺序构建并按版本取包。更新基线时同时更新提交号，避免混用旧二进制。上游更新通知只触发验证，不自动更换依赖。

## 2026-12-16 酒狐模型与名字的观察者视角修复

- **根因**：客户端酒狐渲染原先从 SRE 职业快照判断目标是否为酒狐；普通观察者拿不到其他阵营角色的职业快照，模型替换条件因此为假。
- **改动**：服务端发送 `JiuhuNameVisibilityS2C`，向各客户端同步酒狐 UUID 用于模型渲染；对杀手侧与中立观察者另下发需要模糊名字的 UUID。客户端沿用 `OnRenderRoleName.RENDER_PLAYER_NAME`，将酒狐准星名牌套用 `ChatFormatting.OBFUSCATED`。阵营按服务端 `isKillerTeam` 与中立角色信息判定，包含倒戈者。
- **刷新与清理**：开局、角色分配/移除、玩家加入/离开时更新；对局结束或客户端断线清空。
- **验证**：`build --no-daemon` → `RESULT: 64/64 checks passed`，`BUILD SUCCESSFUL`。未实机验证。

- 官方先发 OnDeathWithBody 再发 OnPlayerDeath。按玩家与尸体 UUID 配对，结合当前对局名册、Core 休息区和淘汰状态验证。仅官方确认的本次阵亡可复活，非致死伤害不发放资格。
- 万业真血按施放者和目标分别防重入。预扣 100 金币，官方复活后仍未回到对局就退款，不占用两次名额。若已经恢复存活，后续语音或回放异常不导致重复退款。
- 倒戈保留原职业。荒阵亡不撤销倒戈。SRE 主循环直接查共享职业，绕过按玩家判断的阵营方法，因此增加 TraitorSurvivalMixin。倒戈者不计入两边存活，仅剩倒戈者时基础结果为乘客胜，特殊胜利沿用官方流程。
- 单人游戏客户端名单与服务端分离。显示副本仅用于本地 HUD、本能和夜视，结算单独使用倒戈者职业。仍需实机覆盖休息区、连点、断线重连、伪装、名牌、回放与跨局清理。

## 2026-12-16 统一倒戈者客户端职业表现

- 将 SREClient、心情 HUD、时间 HUD、状态栏和夜视分别使用独立 Mixin，注入只在各自目标类的方法中寻找，避免跨目标混用方法选择器导致客户端启动时注入失败。
- 倒戈者结算继续使用 xiaoyu:huang_thrall 显示副本，服务端原职业和职业技能保持不变。队友名牌读取官方快照的 teammates 标记。
- 已完成该轮 JUnit、验证器和完整构建。游戏内客户端与多人同步仍需实机验证。

## 2026-12-17 酒狐与太渊外部阵亡的启动修复

- 两个 `ServerPlayer.die` 注入点保留各自的角色判断和攻击者识别，共用受管 Mixin 包外的 `event.ExternalDeathCause`。普通静态辅助方法留在 Mixin 内且未声明为 `private` 会导致加载玩家类时抛出 `InvalidMixinException`。
- 酒狐保留墓碑回调，防重入集合使用 `@Unique`，与荒的同名字段隔离。太渊保留护盾结算后的游魂转换。两者均调用非强制的 `GameUtils.killPlayer`。
- `MixinVisibilityTest` 通过 ASM 检查公共端和客户端配置中注册的 Mixin，避免普通静态辅助方法再次引发启动崩溃。

## 2026-12-17 长虹仙毒箭接入官方命中流程

- 移除在 `ServerLivingEntityEvents.ALLOW_DAMAGE` 里直接调用 `GameUtils.killPlayer` 的实现，改在 `AbstractArrow.onHitEntity` 命中回调识别长虹仙的药水毒箭并交给官方阵亡流程。
- Mixin 优先级低于官方 `ArrowMixin`，由游侠/丘比特等现有命中逻辑先处理；普通箭、非长虹仙射出的箭与灵矢机制不变。击杀者仍明确传射手，死因沿用 `DeathReasons.ARROW`。
- 加入静态回归断言；`build --no-daemon` 成功，`69/69 checks passed`。未实机验证。

## 2026-12-17 修复酒狐外部箭矢阵亡的凶手归属

- 外部系统直接调用酒狐 `die()` 且死因来自箭矢/子弹时，`DamageSource.getEntity()` 可能是弹射物。只检查玩家实体会把凶手传成 `null`，影响官方阵亡流程中的击杀者归属、统计或依赖凶手的回调。
- `ExternalDeathCause.resolveAttacker` 现在依次检查责任实体与直接实体；如果是 `Projectile`，再读取其玩家主人。过滤酒狐自身，避免自伤错误登记成另一玩家击杀。
- 阵亡仍按 C 路径拦截外部 `die()`，再转交官方 A 路径 `GameUtils.killPlayer`；不改酒狐是否阵亡、墓碑生成或尸体清理规则。
- 已加入静态回归断言。构建结果以本轮验证为准；未实机验证。

## 2026-12-16 太渊外部阵亡回流官方护盾流程

- 外部插件绕过 `GameUtils.killPlayer` 直接调用 `ServerPlayer.die()` 时，取消原始调用并改走非强制的官方判死流程。普通护盾、按死因生效的弱效护盾、疯魔护甲与 `AfterShieldAllowPlayerDeath*` 统一由 SRE 结算，太渊只在官方确认护盾后仍会阵亡时转游魂。
- 从 `DamageSource` 映射已知原版伤害类型到 SRE 死因，玩家持刀攻击映射为刀击；无法识别的类型按通用死因处理，弱效护盾仍遵循自身配置的死因范围。移除了 Mixin 内直接检查和扣盾的代码。
- `ForceDeathContextMixin` 在官方 `GameMode.killPlayer` 调用期间透传 `forceDeath`。太渊本人遭强制阵亡时保持真死；被附身宿主遭强制阵亡时跳过替抗，由原有阵亡回调让太渊脱离并进入里世界。
- 游魂转换现在回报成功状态。角色转换失败时，太渊自己的原阵亡继续执行；替宿主转换失败时放行宿主阵亡，不取消原事件。
- 新增回归测试覆盖护盾流程转交、死因映射、强制阵亡上下文嵌套与转换结果分支。`build --no-daemon` 全绿，静态校验 64/64。
- 未实机验证；GitHub 同步时因本机无法解析 `github.com` 未能完成，本地既有荒/倒戈者改动保持不动。

## 2026-12-16 修正长虹仙日月转轮音效范围

- 【日月转轮】施放音效改为复用逐玩家广播，确保同维度远处玩家也能听见。此前 `level.playSound(null, ...)` 在音量 1.0 时仍只有 16 格传播范围，与全员可听的技能说明不符。
- `build --no-daemon` 成功，静态校验 64/64；未实机验证。
