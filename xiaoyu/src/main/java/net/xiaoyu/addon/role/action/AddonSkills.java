package net.xiaoyu.addon.role.action;

import com.habitrain.core.api.role.v2.skill.RoleSkillSpec;
import io.wifi.starrailexpress.api.RoleSkill;
import io.wifi.starrailexpress.api.data.RoleData;
import io.wifi.starrailexpress.cca.SRETrainWorldComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.util.SREItemUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.ItemStack;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.event.AddonEvents;
import net.xiaoyu.addon.item.AddonItems;
import net.xiaoyu.addon.sound.AddonSounds;

import java.util.List;

import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import net.xiaoyu.addon.role.catalog.AddonRoles;
import net.xiaoyu.addon.role.catalog.YaqiRoles;
import net.xiaoyu.addon.role.state.ChanghongXianRoleData;
import net.xiaoyu.addon.role.state.YaqiRoleData;
/**
 * 长虹仙的技能注册（统一技能系统 RoleSkill：自动冷却 / HUD / 旁观与 SKILL_BANED 拦截）。
 *
 * 本批实现两个技能：
 *
 * ① 【日月转轮】—— 普通技能（G 键，不按潜行），冷却 80 秒：
 * 引阴阳道法 → 全员可听的音效（{@code AddonSounds.MOON_SUN_CAST}；
 * 2026-09-16 由原版钟声 {@code SoundEvents.BELL_RESONATE} 换成用户给的视频背景音）；
 * 开启 {@link #GLOW_AURA_TICKS} tick（10 秒）的**跟随光环**：光环内走到哪，身边 {@link #GLOW_RADIUS}
 * 格内的玩家就被点亮 {@link #GLOW_DURATION_TICKS} tick（5 秒）
 * （{@code MobEffects.GLOWING} → **全场可见**，用户明确要求的老行为；
 * 2026-09-15 由「施放瞬间一次性 3 秒」改为「跟随 10 秒 + 每人 5 秒」）；
 * 累计释放 {@link ChanghongXianRoleData#AWAKEN_REQUIRED_CASTS} 次 → 本局解锁【长虹贯日】。
 *
 * ② 【长虹贯日】—— 觉醒技（潜行 + G），冷却 {@link #CHANGHONG_GUANRI_COOLDOWN_SECONDS} 秒：
 * <pre>
 * 需已解锁（本局释放【日月转轮】3 次），否则提示还差几次、且不消耗冷却；
 *   · 觉醒状态 10 秒（{@link ChanghongXianRoleData#AWAKEN_DURATION_TICKS}）：
 *     20 格内**全员无差别**获得绿色透视描边 —— 不是「所有人可见该效果」，
 *     而是长虹仙自己临时获得「透视玩家」的能力；
 *     客户端实现见 {@code net.xiaoyu.addon.client.XiaoyuInstincts}
 *     （源 Mod 的 instinct 系统：RoleInstinctEvents.OBSERVER_HIGHLIGHT_EVENT）；
 *   · 额外 3 秒加速 III（{@link ChanghongXianRoleData#AWAKEN_SPEED_TICKS}，amplifier 2）；
 *   · 破暗之光（用户 2026-09-15 追加、同日改定）：**只作用于长虹仙自己** —— 清除自身失明/黑暗各一次
 *     + 自身夜视 5 秒。**不再给全体玩家**（全体版本只保留在【黑灯阵亡】那条路径）。
 *     与那条路径共用 {@link AddonEvents#grantLightBlessing} 这同一份实现，避免两处行为漂移；
 *   · 全图可听（用户 2026-09-17 改定：**觉醒技的音效无论玩家在哪都能听见**）：觉醒的三声 ——
 *     钟声 + 信标激活 + 用户提供的觉醒背景音乐（{@link AddonSounds#CHANGHONG_AWAKEN_MUSIC}，
 *     从视频提取并做 EBU R128 归一化）—— 全部改走 {@link #broadcastSoundGlobally} 逐人发包；
 *   · 全体玩家屏幕浮现【长虹将至】标题（{@link #TITLE_FADE_IN_TICKS} + {@link #TITLE_STAY_TICKS}
 *     + {@link #TITLE_FADE_OUT_TICKS} = 1 秒，用原版标题包发送，**金色**）；
 *   · 昼夜演出：触发瞬间转为白天，{@link #AWAKEN_DAY_HOLD_TICKS} tick（10 秒）后**改回夜晚**
 *     —— 用户 2026-09-15 定案（上一版是 5 秒后转日出）。写法照源 Mod 的**钟表匠**：
 *     直接写世界时间（{@code ClockmakerPlayerComponent.java:172-175} 的 {@code setDayTime}）
 *     + 同步地图时间组件状态，见 {@link #startAwakenSkyShow}。
 * 按用户要求：**不保留跳跃提升 IV**。
 * ⚠️ 灵矢**不再由觉醒技发放**：改由 ① 的【日月转轮】凝唤，觉醒技只做觉醒。
 * </pre>
 *
 * ⚠️ 跳跃效果字段是 {@code MobEffects.JUMP}（本源 Mod 映射集里没有 JUMP_BOOST）。
 * ⚠️ 冷却秒数由 {@code RoleSkill.Builder.cooldownSeconds()} 内部换算成 tick。
 */
public final class AddonSkills {

    /** 【日月转轮】技能 id */
    public static final ResourceLocation MOON_SUN_WHEEL_ID = XiaoyuAddon.id("moon_sun_wheel");

    /** 【长虹贯日】（觉醒技，潜行 + G）技能 id */
    public static final ResourceLocation CHANGHONG_GUANRI_ID = XiaoyuAddon.id("changhong_guanri");

    /** 【日月转轮】冷却（秒） */
    public static final int MOON_SUN_WHEEL_COOLDOWN_SECONDS = 80;

    /**
     * 【长虹贯日】冷却（秒）—— 觉醒技。
     * 用户 2026-09-14 指定：觉醒之后，蹲下 + G 的觉醒技改成 240 秒一次（4 分钟）。
     */
    public static final int CHANGHONG_GUANRI_COOLDOWN_SECONDS = 240;

    /** 加速 III 的 amplifier（0=I, 2=III） */
    public static final int AWAKEN_SPEED_AMPLIFIER = 2;

    /** 【日月转轮】跟随光环的半径（格）—— 需求里的「5×5 距离」按「半径 5 格」实现 */
    public static final double GLOW_RADIUS = 5.0D;

    /** 光环内每名目标身上的发光时长（tick）= 5 秒（用户 2026-09-15 改定：原 3 秒） */
    public static final int GLOW_DURATION_TICKS = 20 * 5;

    /**
     * 跟随光环本身的持续时间（tick）= 10 秒（用户 2026-09-15 改定）。
     *
     * 原来是「施放瞬间一次性给周围 5 格内的玩家发光 3 秒」；现在改为**持续性光环**：
     * 施放后 10 秒内，长虹仙走到哪，身边 5 格内的玩家就被点亮。
     */
    public static final int GLOW_AURA_TICKS = 20 * 10;

    /**
     * 目标的发光剩余时间低于这个值才续期（tick）= 4 秒。
     *
     * 为什么要有阈值：每 tick 无脑 {@code addEffect} 会给每个目标每 tick 发一个效果包
     * （10 秒 × N 人 = 几百个包）。沿用本工程既有做法（{@code AddonRoles} 里跳跃提升的刷新阈值）：
     * 只在快到期时续一次 —— 于是目标在光环内时剩余稳定在 4~5 秒，离开光环后最多 5 秒自然淡出。
     */
    public static final int GLOW_REFRESH_THRESHOLD_TICKS = 20 * 4;

    /** 觉醒技那声钟声的音量（按下 G 那一下已改用 {@link AddonSounds#MOON_SUN_CAST}，见下） */
    private static final float BELL_VOLUME = 1.0F;

    /**
     * 【日月转轮】按下 G 键那一刻的音量 / 音高。
     *
     * 用户 2026-09-16：把这一下换成新给的视频背景音（{@link AddonSounds#MOON_SUN_CAST}），
     * 音效文件已在 -20 LUFS 归一化，1.0 = 正常不刺耳。
     */
    private static final float CAST_VOLUME = 1.0F;
    private static final float CAST_PITCH = 1.0F;

    /** 觉醒音乐音量（全图广播；已归一化到 -20 LUFS，与其余音效响度一致） */
    private static final float AWAKEN_MUSIC_VOLUME = 1.0F;

    /**
     * 觉醒标题【长虹将至】的淡入 / 停留 / 淡出（tick）。
     * 用户要求「浮现 1s 结束」：5 + 10 + 5 = 20 tick = 1 秒。
     */
    private static final int TITLE_FADE_IN_TICKS = 5;
    private static final int TITLE_STAY_TICKS = 10;
    private static final int TITLE_FADE_OUT_TICKS = 5;

    /**
     * 【长虹贯日】白天持续时长（tick）：触发瞬间转白天，这么多 tick 之后**改回夜晚**。
     *
     * 用户 2026-09-15 定案：「现在的觉醒技是调成白天，新增加一个，10s 后时间改回晚上」→ 10 * 20 = 200 tick。
     */
    private static final int AWAKEN_DAY_HOLD_TICKS = 10 * 20;
    private static final float BELL_PITCH = 1.0F;

    private AddonSkills() {
    }

    /** 缓存的技能定义（构建一次，供 {@link #skillSpecs()} 复用）。 */
    private static RoleSkill.Definition moonSunWheelDefinition;
    private static RoleSkill.Definition changhongGuanriDefinition;
    /** 妖姬【黑雾】技能定义。 */
    private static RoleSkill.Definition yaqiMistDefinition;

    /**
     * 构建所有角色的技能定义（幂等）。
     *
     * <p>⚠️ 这里**不再**调用 {@code RoleSkill.register(...)}。接入 habitrain v2 后，
     * 技能必须作为 {@link com.habitrain.core.api.role.v2.definition.RoleDefinition} 的声明交给
     * Core，由 {@code RoleExtensionRegistry.registerDeclaredSkills()} 统一注册
     * （一手核对 Core 字节码：它最后调用的仍是
     * {@code RoleSkill.register(ResourceLocation, Definition...)},而那在 SRE 里是
     * {@code UNIFIED_SKILLS.put(role, List.copyOf(skills))} —— **整体替换**语义）。
     * 如果这里再自己注册一次，Core 在 freeze 阶段会用定义里的列表把它覆盖掉，
     * 造成「注册了但等于没注册」。
     *
     * <p>构建时机：{@code XiaoyuAddon.onInitialize()} 早于 Core 回调 provider。
     * {@code RoleSkill.skill(...)} 内部会做技能 id 唯一性校验，所以：
     * <ul>
     * <li>所有要用的角色 id 必须先注册（妖姬由 {@code YaqiRoles.register} 经 Core 注册）；</li>
     * <li>本方法在 provider 回调**之前**执行，因此长虹仙/妖姬的技能 id 不能重复。</li>
     * </ul>
     * 注意 {@code RoleSkill.skill(...)} 只做 id 唯一性校验、不要求角色已存在，
     * 所以这里可以先构建、后由各自的 RoleDefinition 声明。
     */
    public static void register() {
        if (moonSunWheelDefinition != null) {
            return;
        }
        moonSunWheelDefinition = buildMoonSunWheel();
        changhongGuanriDefinition = buildChanghongGuanri();
        yaqiMistDefinition = YaqiSkills.buildMist();

        XiaoyuAddon.LOGGER.info("[xiaoyu] 技能定义已构建（由 habitrain v2 声明注册）: "
                        + "长虹仙 2 个（{} / {}）+ 妖姬 1 个（{}）",
                MOON_SUN_WHEEL_ID, CHANGHONG_GUANRI_ID, YaqiSkills.MIST_ID);
    }

    /**
     * 长虹仙的技能声明列表。
     *
     * <p><b>顺序固定、一次全量</b>：{@code RoleDefinition.skills(...)} 与
     * {@code RoleSkill.register(...)} 一样是整体替换，绝不能分两次声明。
     *
     * @return 两个技能的有序列表（Wrapped in {@code RoleSkillSpec}）
     */
    public static List<RoleSkillSpec> skillSpecs() {
        if (moonSunWheelDefinition == null) {
            // 兜底：万一 onInitialize 的顺序被改动，这里补一次，避免声明出空技能列表
            register();
        }
        return List.of(
                RoleSkillSpec.of(moonSunWheelDefinition),
                RoleSkillSpec.of(changhongGuanriDefinition));
    }

    /**
     * 妖姬的技能声明列表（目前只有【黑雾】。
     *
     * <p>⚠️ 能力①【变形】**不是**按键技能 —— 它是「打开背包点击玩家头像」触发的，
     * 走 {@code YaqiTransformC2SPacket}，冷却由 {@link YaqiRoleData} 自己管，
     * 因此**不能**放进这里（{@code RoleSkill} 的冷却只对应按键触发）。
     */
    public static List<RoleSkillSpec> skillSpecsForYaqi() {
        if (yaqiMistDefinition == null) {
            register();
        }
        return List.of(RoleSkillSpec.of(yaqiMistDefinition));
    }

    // ---------- ① 【日月转轮】 ----------

    private static RoleSkill.Definition buildMoonSunWheel() {
        return RoleSkill.skill(MOON_SUN_WHEEL_ID, "skill.xiaoyu.changhong.moon_sun_wheel", ctx -> {
                            ServerPlayer player = ctx.player();
                            if (player == null || player.isSpectator()) {
                                return false;
                            }
                            ServerLevel level = player.serverLevel();
                            if (level == null) {
                                return false;
                            }

                            // ① 引阴阳道法（全员可听 —— except 传 null 即广播给该维度所有玩家）
                            //    用户 2026-09-16 改定：**按下 G 键这一下**换成新提取的视频背景音，
                            //    原来这里的原版钟声（SoundEvents.BELL_RESONATE）被替换掉；
                            //    同时明确「时钟的齿轮声和钟声不变」——即
                            //    AddonSounds.MOON_SUN_TICK（转动期间的齿轮滴答）与
                            //    AddonSounds.MOON_SUN_END_BELL（窗口结束钟声）一行未动。
                            level.playSound(null, player.getX(), player.getY(), player.getZ(),
                                    AddonSounds.MOON_SUN_CAST, SoundSource.PLAYERS, CAST_VOLUME, CAST_PITCH);

                            // ② 开启【日月转轮】跟随光环（用户 2026-09-15 改定）：
                            //    原来是「施放瞬间一次性给周围 5 格内的玩家发光 3 秒」，
                            //    现在是**持续性光环** —— 10 秒内走到哪，身边 5 格内的玩家就被点亮 5 秒。
                            //    逐 tick 的施加在 AddonRoles#tickChanghongXian（角色 tick 钩子）里；
                            //    这里先立刻施加一次，让施放瞬间就见效（返回的也是这次的人数）。
                            int revealed = AddonRoles.startMoonSunAura(player);

                            // ③ 凝唤一根仙弓灵矢（用户改定：灵矢由 G 键小技能获得，觉醒技不再发放）
                            boolean arrowGranted = SREItemUtils.insertStackInFreeSlot(
                                    player, new ItemStack(AddonItems.XIAN_ARROW));
                            player.displayClientMessage(Component.translatable(arrowGranted
                                    ? "message.xiaoyu.changhong.xian_arrow_gained"
                                    : "message.xiaoyu.changhong.xian_arrow_full"), true);

                            // ④ 计数 + 开启 20 秒「黑灯阵亡」窗口 + 解锁提示
                            ChanghongXianRoleData data = RoleData.getNullable(ChanghongXianRoleData.class, player);
                            if (data != null) {
                                int casts = data.addMoonSunCast();
                                data.startMoonSunWindow();           // 条件一：释放后 20 秒内阵亡才可能触发
                                AddonRoles.markMoonSunCast(player);  // 服务端绝对时间戳（阵亡判定不依赖 tick）
                                data.sync();
                                player.displayClientMessage(Component.translatable(
                                        "message.xiaoyu.changhong.moon_sun_wheel",
                                        casts, ChanghongXianRoleData.AWAKEN_REQUIRED_CASTS), true);
                                if (data.isAwakenUnlocked()) {
                                    player.displayClientMessage(
                                            Component.translatable("message.xiaoyu.changhong.awaken_unlocked"), false);
                                }
                            }

                            XiaoyuAddon.LOGGER.info("[日月转轮] 释放: player={} 透视人数={} 累计释放={} 灵矢={}",
                                    player.getName().getString(), revealed,
                                    data == null ? -1 : data.getMoonSunCasts(),
                                    arrowGranted ? "已凝唤" : "背包无空位");
                            return true;
                        })
                        .cooldownSeconds(MOON_SUN_WHEEL_COOLDOWN_SECONDS)
                        .showOnHud(true)
                        .announceToSelf(true)
                        .build();
    }

    // ---------- ② 【长虹贯日】（觉醒技：潜行 + G） ----------

    /**
     * 给该维度**所有**玩家发送【长虹将至】标题：淡入 5t + 停留 10t + 淡出 5t = 共 1 秒。
     *
     * 用原版标题包（{@code ClientboundSetTitleTextPacket} / {@code ClientboundSetTitlesAnimationPacket}），
     * 不需要自定义网络包，也不需要客户端渲染代码。
     */
    private static void broadcastAwakenTitle(ServerLevel level) {
        ClientboundSetTitlesAnimationPacket times = new ClientboundSetTitlesAnimationPacket(
                TITLE_FADE_IN_TICKS, TITLE_STAY_TICKS, TITLE_FADE_OUT_TICKS);
        ClientboundSetTitleTextPacket text = new ClientboundSetTitleTextPacket(
                Component.translatable("title.xiaoyu.changhong.awaken")
                        .withStyle(ChatFormatting.GOLD));   // 用户要求：觉醒标题字体金色
        for (ServerPlayer target : level.players()) {
            target.connection.send(times);
            target.connection.send(text);
        }
    }

    /**
     * 把音效**广播给该维度的每一名玩家** —— 无论双方相隔多远，听到的响度完全一致。
     *
     * <p>写法**照源 Mod 自己的「全图音效」写法**：
     * {@code SREWorldBlackoutComponent#playBlackoutSound}（{@code SREWorldBlackoutComponent.java:167-186}）
     * 与 {@code SREMonitorWorldComponent#triggerBroken}（{@code SREMonitorWorldComponent.java:53-64}）——
     * 逐人发 {@link ClientboundSoundPacket}，并把**声源坐标写成「接收者自己的坐标」**：
     * 每名玩家的收听距离恒为 0，客户端不做任何距离衰减，于是「在哪儿都听得见」且响度一致。
     *
     * <p>⚠️ 为什么不能再用 {@code level.playSound(null, x, y, z, ...)}：except 参数传 null 只表示
     * 「不排除任何人」，**传播半径仍由音量决定** —— 1.21.1 {@code ServerLevel#playSeededSound}
     * 把 {@code SoundEvent#getRange(volume)} 当作 {@code PlayerList.broadcast} 的距离，
     * 而可变距离事件的 {@code getRange} 在 volume ≤ 1.0 时**恒为 16 格**（只有 volume > 1.0 才是
     * 16×volume）。所以 volume = 1.0 时，只有声源 16 格内的玩家收得到声音包。
     *
     * <p>⚠️ 音源都已做 EBU R128 归一化（I = -20 LUFS），这里按 1.0 播就是「正常不刺耳」。
     *
     * @param level  目标维度（只发给同维度的玩家，与〖长虹将至〗标题的接收范围一致）
     * @param sound  要播的 {@link SoundEvent}（注册在 {@code BuiltInRegistries.SOUND_EVENT} 里）
     * @param volume 音量
     * @param pitch  音高
     */
    private static void broadcastSoundGlobally(ServerLevel level, SoundEvent sound, float volume, float pitch) {
        for (ServerPlayer target : level.players()) {
            target.connection.send(new ClientboundSoundPacket(
                    BuiltInRegistries.SOUND_EVENT.wrapAsHolder(sound),
                    SoundSource.PLAYERS,
                    target.getX(), target.getY(), target.getZ(),
                    volume, pitch, target.getRandom().nextLong()));
        }
    }

    /**
     * 【长虹贯日】的昼夜演出：触发瞬间地图转为**白天**，{@link #AWAKEN_DAY_HOLD_TICKS} tick（10 秒）后
     * 把时间**改回夜晚**（用户 2026-09-15 定案；上一版是 5 秒后转日出）。
     * <p>
     * 写法**照源 Mod 自己的钟表匠**（{@code ClockmakerPlayerComponent#executeTimeReduction}，
     * {@code ClockmakerPlayerComponent.java:172-175}）：直接把世界时间写下去
     * （{@code serverLevel.setDayTime(...)}），不另造一套时间机制。
     * <p>
     * 本模组额外做的一件事：把地图时间组件 {@link SRETrainWorldComponent} 的状态也改到**同一档**。
     * 原因：该组件在 {@code needsSync} 期间会每 tick 把自己那一档的 {@code timeOfDay.time} 回放到
     * {@code setDayTime}（{@code SRETrainWorldComponent.java:167-172}）。两边写成同一档才不会互相打架
     * （钟表匠不碰这个组件，所以它的时间会被地图配置覆盖，这里避开那个坑）。
     * <p>
     * ⚠️ 源 Mod 冻结了原版日光循环（{@code ServerLevelMixin} 在 {@code levelGameTimeFrozen} 时取消
     * {@code tickTime}），所以切到白天/夜晚之后不会被时间流逝推走。
     * ⚠️ 10 秒后的那一步带「对局仍在进行」保护：否则跨局时会把下一局的天色一起改掉。
     */
    private static void startAwakenSkyShow(ServerLevel level) {
        SRETrainWorldComponent train = SRETrainWorldComponent.KEY.get(level);
        java.util.UUID expectedRound = AddonRoundCleanup.roundId(level);
        // ① 立刻转白天（组件状态 + 世界时间同时写，两边一致）
        train.setTimeOfDay(SRETrainWorldComponent.TimeOfDay.DAY);
        level.setDayTime(SRETrainWorldComponent.TimeOfDay.DAY.time);
        // ② 10 秒后改回夜晚（钟表匠式：直接写世界时间；枚举也回到 NIGHT，组件重放只会重放到同一档）
        level.getServer().tell(new TickTask(
                level.getServer().getTickCount() + AWAKEN_DAY_HOLD_TICKS,
                () -> {
                    SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
                    if (gameWorld == null || !gameWorld.isRunning()
                            || !java.util.Objects.equals(expectedRound, AddonRoundCleanup.roundId(level))) {
                        return;   // 对局已结束或已切局：不要把下一局的天色也改掉
                    }
                    train.setTimeOfDay(SRETrainWorldComponent.TimeOfDay.NIGHT);
                    level.setDayTime(SRETrainWorldComponent.TimeOfDay.NIGHT.time);
                }));
    }

    private static RoleSkill.Definition buildChanghongGuanri() {
        return RoleSkill.skill(CHANGHONG_GUANRI_ID, "skill.xiaoyu.changhong.changhong_guanri", ctx -> {
                            ServerPlayer player = ctx.player();
                            if (player == null || player.isSpectator()) {
                                return false;
                            }
                            ServerLevel level = player.serverLevel();
                            if (level == null) {
                                return false;
                            }

                            ChanghongXianRoleData data = RoleData.getNullable(ChanghongXianRoleData.class, player);
                            if (data == null || !data.isAwakenUnlocked()) {
                                // 未解锁：提示还差几次，并且**不消耗冷却**（handler 返回 false）
                                player.displayClientMessage(Component.translatable(
                                        "message.xiaoyu.changhong.awaken_locked",
                                        data == null ? ChanghongXianRoleData.AWAKEN_REQUIRED_CASTS
                                                : data.getRemainingCastsToAwaken()),
                                        true);
                                return false;
                            }

                            // ① 觉醒状态：20 格全员无差别透视，持续 10 秒（客户端按此状态描绿框）
                            data.startAwaken();
                            data.sync();

                            // ② 额外 3 秒加速 III（跳跃提升 IV 按用户要求不保留）
                            player.addEffect(new MobEffectInstance(
                                    MobEffects.MOVEMENT_SPEED,
                                    ChanghongXianRoleData.AWAKEN_SPEED_TICKS,
                                    AWAKEN_SPEED_AMPLIFIER,
                                    false,
                                    true,
                                    true));

                            // ③ 破暗之光：**只作用于长虹仙自己** —— 清除自身失明/黑暗各一次 + 自身夜视 5 秒。
                            //    用户 2026-09-15 改定：觉醒技原来给全体，现在收窄为「只给自己」；
                            //    全体版本的破暗之光只保留在【黑灯阵亡】那条路径（AddonEvents）。
                            //    两条路径仍共用同一份实现 AddonEvents.grantLightBlessing，避免行为漂移。
                            AddonEvents.grantLightBlessing(player);
                            player.displayClientMessage(Component.translatable(
                                    "message.xiaoyu.changhong.awaken_light"), false);

                            // ④⑤ 觉醒音效：钟声 + 信标激活 + 用户给的背景音乐（视频提取）
                            //    用户 2026-09-17 改定：**全图玩家都会听到，无论在哪都能** ——
                            //    三声全部改走 {@link #broadcastSoundGlobally}（逐人发包，声源坐标 =
                            //    接收者自己的坐标），不再用 level.playSound(null, ...)：那条路在 1.21.1
                            //    只在「声源 16×volume 格」内发包（ServerLevel#playSeededSound 取
                            //    SoundEvent#getRange(volume)，volume=1.0 时恒为 16 格），所以远处的人
                            //    收不到包 —— 实机现象就是「只有身边的人听得见」。
                            //    响度/音高沿用原值（音量归一化到 -20 LUFS），只改「谁能听见」。
                            broadcastSoundGlobally(level, SoundEvents.BELL_RESONATE, BELL_VOLUME, 0.8F);
                            broadcastSoundGlobally(level, SoundEvents.BEACON_ACTIVATE, 0.6F, 1.2F);
                            broadcastSoundGlobally(level, AddonSounds.CHANGHONG_AWAKEN_MUSIC,
                                    AWAKEN_MUSIC_VOLUME, 1.0F);

                            // ⑥ 全体玩家屏幕浮现「长虹将至」1 秒（原版标题包，无需自定义网络包）
                            broadcastAwakenTitle(level);

                            // ⑦ 昼夜演出：白天 → 10 秒后转回夜晚（用户 2026-09-15 定案，写法照钟表匠）
                            startAwakenSkyShow(level);

                            XiaoyuAddon.LOGGER.info("[长虹贯日] 觉醒: player={} 持续={}tick 加速III={}tick 破暗之光=仅自身（灵矢改由 G 键技能发放）",
                                    player.getName().getString(),
                                    ChanghongXianRoleData.AWAKEN_DURATION_TICKS,
                                    ChanghongXianRoleData.AWAKEN_SPEED_TICKS);
                            return true;
                        })
                        .shifted(true)   // 只在潜行时触发（潜行 + G），且不参与 V 键技能轮换
                        .cooldownSeconds(CHANGHONG_GUANRI_COOLDOWN_SECONDS)
                        .showOnHud(true)
                        .announceToSelf(true)
                        .build();
    }
}
