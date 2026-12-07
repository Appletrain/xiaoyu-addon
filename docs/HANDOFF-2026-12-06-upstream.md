# 交接说明（2026-12-06）：xiaoyu 1.1.0 给上游作者的缺陷清单

这份文件是给「官方 mod / 上游」维护者的：把我们在做 xiaoyu Addon 时踩到的、**属于上游侧**的问题集中列出来，附位置、现象、复现和建议改法。本工程自己的改动见文末，不需要你们处理。

## 0. 交付物与环境

- 本包内容：
  - `xiaoyu-src-1.1.0.zip`：源码（git `HEAD:xiaoyu`，含 `src`、`docs`、`tools`、`README.md`、`*.gradle`、`fabric.mod.json` 等）
  - `xiaoyu-git-1.1.0.bundle`：完整 git 历史（`main` 与 `adopt-expert` 同一提交），`git clone xiaoyu-git-1.1.0.bundle xiaoyu` 即可还原
  - `xiaoyu-1.1.0.jar`：构建产物，2,888,250 字节，SHA256 前 8 位 `88116507`
  - 本文件
- 依赖：StarRailExpress **5.0.0**、habitrain_core **2.1.0 / 2.1.2**（`depends` 写 `>=2.1.0`）、Fabric API 0.116.x、Minecraft 1.21.1、JDK 21。GeckoLib 4.9.2 已内嵌进 jar。
- 构建：`JAVA_HOME=<jdk21> ./gradlew build --no-daemon`。
  - Windows 上 `tools/verify_xiaoyu_jar.py` 需要真 Python：设 `XIAOYU_PYTHON=<python 路径>`；系统商店版 `python.exe` 是占位壳，会失败。
  - **`libs/*.jar` 不入库**（体积原因）：构建前请把 `star_rail_express-5.0.0.jar`、`habitrain_core-2.1.x.jar`、`geckolib-fabric-1.21.1-4.9.2.jar`、`wathe-1.3.2.jar`、`ratatouille-1.4.3-1.21.1.jar`、`sre-lib-1.0.3.jar`、`voicechat-api-2.6.0.jar` 放进 `xiaoyu/libs/`。

---

## 1. 需要上游修的问题

### 1.1 芙兰「背水一战」把「只改阵营、不换职业」的玩家仍算作平民（最优先）

- 位置：`org.agmas.noellesroles.game.roles.innocence.ghost.GhostPlayerComponent#checkLastStand(SREGameWorldComponent)`
- 现状：该方法遍历在线玩家，用 **角色对象** 判断平民：

  ```java
  if (role.isInnocent() && !role.canUseKiller() && !role.isNeutrals()) count++;
  ```

- 问题：扩展 mod 若采用「保留原职业、只把玩家划到杀手侧」的做法（我们的「倒戈者 / 万业真血」就是这样），该玩家的 `SRERole` 仍是平民对象 → 仍被计入平民数。
- 后果：场上只剩芙兰 + 倒戈者时，`count == 1` 永远不成立，**背水一战不触发**（整局都进不去 last stand）。
- 复现：任意一局，把一名平民变成「杀手侧但保留职业」，再让其他平民全部阵亡，观察芙兰不触发。
- 建议：
  - 计数改用组件级判定（可被扩展覆写）：`SREGameWorldComponent#isInnocent(UUID)` / `canIncreaseSurvivingInnocents(ServerPlayer)`；或
  - 增加一个钩子，例如 `SRERole#countsAsInnocentForLastStand(Player)`，默认仍是原来的三元判定。

### 1.2 `SRERole#setNeutralForKiller(boolean)` 与名字不符：无条件 `isNeutrals = true`

- 位置：`io.wifi.starrailexpress.api.SRERole#setNeutralForKiller`
- 现状（字节码与源码一致）：

  ```java
  public SRERole setNeutralForKiller(boolean forKiller) {
      this.isNeutralForKiller = forKiller;
      this.isNeutrals = true;   // 与参数无关，永远置 true
      return this;
  }
  ```

- 后果：调用 `setNeutralForKiller(false)` 也会把角色打成中立 → 结算进中立栏、`isKiller()` 变 false、拿不到击杀金币奖励。
- 我们踩过：`HuangRoles` 里 `.setNeutrals(false).setNeutralForKiller(false)` 曾把「荒」变成「杀手中立」。
- 建议：让该方法只改 `isNeutralForKiller`；或拆成单独的 `setNeutrals(boolean)` 并在 javadoc 标注「此方法会置中立」。

### 1.3 结算分栏顺序与 `isKiller()` 语义不一致

- 位置：`io.wifi.starrailexpress.client.gui.RoundTextRenderer`（结算分栏）
- 现状：分栏时 `isNeutrals()` 判在 `canUseKiller()` 之前；而 `SRERole#isKiller()` 要求 `!isNeutrals`。
- 后果：「`canUseKiller = true` 且 `isNeutrals = true`」的角色会在**中立栏**，但 `isKiller()` 返回 false，扩展 mod 很难靠一套字段对齐「判定 / 显示」。
- 建议：提供单一的 `getFactionForDisplay()`（好人 / 杀手 / 中立 / 中立杀手），并写清优先级。

### 1.4 `NoSuchMethodError: SRERole.isNeutralForKiller()` 的兼容性

- 现象：某次运行中 `RoundTextRenderer`（第 318 行附近）调用 `SRERole.isNeutralForKiller()` 抛 `NoSuchMethodError`，说明当时存在新旧 jar 混搭，或方法被移除后旧调用点未清。
- 建议：保留 `isNeutralForKiller()` / `getNeutralForKiller()` 作为 `@Deprecated` 兼容方法；发布页明确「客户端与服务端必须同版本」。

### 1.5（提示，非 bug）1.21.1 原版 `KeyMapping` 是一键一绑定

- 事实：`KeyMapping` 构造器无条件 `MAP.put(key, this)`，`KeyMapping.set(key, pressed)` 只取 `MAP.get(key)` 这一个。同一个键绑了多个动作时，**只有最后注册的那个能收到点击**。
- 影响：扩展角色如果把技能键绑到官方 `key.noellesroles.ability`（G）再用 `consumeClick()`，会被饿死（我们的太渊就踩过）。
- 建议：文档里提示「扩展角色请复用官方 `abilityBind`，或另绑一个没人用的键」；或由 core 提供额外的按键注册口。

---

## 2. 本工程这边已经修好的（不需要上游处理）

- **太渊按 G 脱离不了 / 延迟 / 连按才行**：客户端在本地状态包未到时不敢抢键，官方技能链又因旁观直接 return。改成客户端统一发 `TaiyuanDetachC2S.AUTO`，服务端按真实状态分派 `DETACH_TO_REALM` / `EXIT_REALM`，并加 4 tick 去抖。
- **万业真血扣款/复活不是原子的**：同 tick 去重、`REVIVING` 重入锁、先扣 100 金币再复活、失败退款、清掉目标周围所有同名尸体。
- **五子棋只有中间能下**：改成真 3×3 九格（`PART` 属性 + 九格同拆 + 放置失败整盘回滚）。
- **酒狐吃喝任务**：`JiuhuTaskBiasMixin` 只对酒狐把任务刷新偏到 EAT/DRINK（50%），不影响其他角色。
- **太渊 Y 键与文案**：`exitRealmKey` 默认 Y；介绍页与提示统一为 15 秒。

---

## 3. 验证状态

- `build --no-daemon`：`RESULT: 62/63 checks passed, 0 failed, 1 skipped`（`tools/verify_xiaoyu_jar.py`）。
- 通过 19 个 JUnit 测试（`src/test/java`：宿主占用、里世界回滚、刷新配置、派发编解码、太渊脱离编解码等）。
- **未实机**：1.1.0 尚未在正式服跑过，上线前需要在真实对局里回归一次。
