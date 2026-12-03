# 酒狐 · 变声器 方案（2026-11-30，未实现）

> 用户要求：先看官方「变声怪杰」怎么做的，出方案，先不做。
> 结论先说：**能做，而且不用自己写音频处理**——官方那套是「语音药水效果 + 客户端 SVC 音频处理」，
> 我们只需要给玩家挂一个现成的 MobEffect，效果由官方插件自动完成。

---

## 一、官方是怎么做的

### 1.1 角色侧（`noellesroles:voice_changer` 变声怪杰）
`org\agmas\noellesroles\game\roles\neutral\voice_changer\VoiceChangerPlayerComponent.java`

- 蹲下 + G：标记准星玩家（不通知对方，可多人，20 秒冷却）
- G：对全部已标记目标施加当前选中的变声效果（60 秒，60 秒冷却）
- Y：切换变声种类；蹲下 + Y：切换变声等级（0~4，即 1~5 级）

核心只有一行：

```java
target.addEffect(ModEffects.of(effect, 60 * 20, currentVoiceLevel, false, false, true));
//                                             时长   等级(amplifier)   无粒子 无图标
```

即：**变声 = 给玩家挂一个 MobEffect**，没有任何音频代码。

### 1.2 效果清单（14 种，`VoiceChangerPlayerComponent.VOICE_EFFECTS`）

| # | 常量 | 中文名 | 处理层 |
|---|---|---|---|
| 1 | `VOICE_HELIUM` | 氦气语音 | PCM（WSOLA 变调，1 级 ≈ 1.3 倍，每级 +0.25） |
| 2 | `VOICE_ECHO` | 回响语音 | 官方侧 |
| 3 | `HEAVY_METAL_VOICE` | 重金属语音 | 官方侧 |
| 4 | `VOICE_BEEP` | 蜂鸣语音 | 官方侧 |
| 5 | `VOICE_CHORUS` | 合唱语音 | PCM（延迟线 + LFO） |
| 6 | `VOICE_DISTORTION` | 失真语音 | PCM（tanh 削波，drive 2.5→6.1） |
| 7 | `VOICE_HELMET` | 头盔语音 | OpenAL 低通 |
| 8 | `VOICE_REVERB` | 混响语音 | OpenAL EFX |
| 9 | `VOICE_REVERSE` | 倒放语音 | PCM（分块倒放） |
| 10 | `VOICE_ROBOT` | 机器人语音 | 官方侧 |
| 11 | `VOICE_STUTTER` | 口吃语音 | PCM（重复小段） |
| 12 | `VOICE_SYNTH` | 合成人声 | PCM（基频量化 + 每级 +2 半音） |
| 13 | `VOICE_TREMOLO` | 颤音语音 | PCM（幅度 LFO） |
| 14 | `VOICE_UNDERWATER` | 水下语音 | OpenAL 低通 + PCM 衰减 |

### 1.3 同步链路（关键）
`org\agmas\noellesroles\voice\VoiceEffectSync.java`

- 服务端每 **10 tick** 扫所有玩家的这 14 个效果；
- 有就向**其他玩家**发 `ClientboundUpdateMobEffectPacket`（隐藏粒子/图标，40 tick 兜底时长），
  没有就发移除包；
- 所以**任何模组**只要 `addEffect(ModEffects.VOICE_XXX, ...)`，10 tick 内全场客户端都能查到，不需要我们自己发包。

### 1.4 客户端处理
`org\agmas\noellesroles\voice\VoiceExtraEffectsPlugin.java`（SRE 注册的 `voicechat` 入口之一，仅客户端）

- `ClientReceiveSoundEvent`：拿到 SVC 收到的 PCM，按说话者身上的效果做变调/失真/合唱/颤音/口吃/倒放；
- `OpenALSoundEvent.Post`：头盔/水下/混响做源级滤波；
- 判断方式是**听者客户端**查 `mc.level.getPlayerByUUID(speaker).hasEffect(...)`，
  即「谁在说话，就按谁身上的效果处理」。

---

## 二、三种做法

| | A. 复用官方效果 | B. 只变预录台词 | C. A + B |
|---|---|---|---|
| 变的是 | 玩家**真人语音**（SVC 麦克风） | 我们那 25 条 `jiuhu/**` 台词 | 两者 |
| 依赖 | SVC（客户端 + 服务端） | 无 | SVC |
| 实现量 | ~120 行（复用现成效果） | ~10 行（`playSound` 的 pitch 参数） | ~130 行 |
| 玩家没开麦时 | 听不出变化 | 照样能听到 | 两者都有 |
| 风险 | 无麦玩家觉得"没效果" | pitch 会改变时长、粗糙 | 需要两套参数对齐 |

**建议 C**：主机制走 A（和官方体验一致，还能骗人），同时给 B 一个轻量 pitch 偏移，
这样没开麦的房间里也听得出来"酒狐变声了"。

---

## 三、酒狐版设计（待拍板）

### 3.1 获取
- 现有定稿：**酒狐赢棋 → 变声器**（`m00470` 第 12 条；目前代码里是空接口）。
- 落地：`JiuhuGomokuBlockEntity#finish` 在酒狐赢时给 `JiuhuRoleData.voiceChangerOwned = true`（或发一个物品）。

### 3.2 使用
- 倾向做成**技能**（不占物品栏）：`Y` 切换种类、蹲下 + `Y` 切换等级、`G` 对自己施加。
- 与官方一致的做法：`player.addEffect(ModEffects.of(VOICE_EFFECTS.get(type), 60*20, level, false, false, true))`。
- 台词 `playVoice` 同时用 `pitch = 1.0 + (type==氦气 ? 0.3 : 0)` 之类的小偏移。

### 3.3 代码落点（预估）
| 文件 | 改动 |
|---|---|
| `role\JiuhuVoiceChanger.java`（新） | 种类/等级索引、`apply`、`cycleType`、`cycleLevel` |
| `role\JiuhuRoleData.java` | `voiceType`（int）、`voiceLevel`（int）、`voiceChangerOwned`（bool）+ NBT |
| `role\JiuhuSkills.java` | 新增 `jiuhu_voice` 技能（G 施加；Y / 蹲下+Y 读键位在技能上下文里区分） |
| `role\JiuhuGomokuBlockEntity.java` | 酒狐赢 → 置 `voiceChangerOwned` |
| `role\JiuhuLines.java` | `playVoice(..., float pitch)` |
| `lang` | 技能名 + 切换提示（中英各 3~4 条） |

---

## 四、前提与风险

1. **SVC 已具备**：服务端 `/mods` 有 `voicechat-fabric-1.21.1-2.6.22.jar`，客户端整合包也有同名 jar → 链路成立。
2. **只影响真人语音**：我们 25 条预录台词是普通游戏音效，不经过 SVC，默认**不受**这些效果影响（所以要 B 补）。
3. **听者侧生效**：必须装了 SVC 且连上语音才听得到；没麦的玩家只会"听别人变声"，自己用变声器听不出。
4. 效果是隐藏的（无粒子无图标），玩家只能靠听，没有视觉提示；需要我们自己发一条提示。
5. 官方 `voice_silence`（沉默）、`voice_range_boost`（扩音）不在这 14 种里，是另一套机制，不能顺手复用。
6. 变声效果是**叠加**的（多个效果按固定顺序串联），要避免和别的角色叠加出怪声。

---

## 五、待拍板

1. 变声器**只对自己**用，还是也能对**准星目标**用（可以拿去坑人）？
2. 持续 / 冷却：官方是 60 秒 / 60 秒，照抄吗？
3. 14 种全开 + 5 级，还是只挑几种（例如氦气 / 合唱 / 合成人声 / 颤音，都是"好听/可爱"向）？
4. 台词要不要跟着变调（B 部分）？
5. 获取：赢一局给一次（打一局用一次），还是赢过一次就永久解锁？
6. 键位：G 施加 + Y 切种类 + 蹲下 Y 切等级（跟官方一致），还是简化成 G 施加、Y 只切种类？
