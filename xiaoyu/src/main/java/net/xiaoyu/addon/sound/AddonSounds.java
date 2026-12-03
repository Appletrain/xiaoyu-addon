package net.xiaoyu.addon.sound;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.xiaoyu.addon.XiaoyuAddon;

import net.xiaoyu.addon.role.action.AddonSkills;
/**
 * 附属模组的自定义音效事件。
 *
 * 资源侧：
 * <ul>
 * <li>音频文件：{@code assets/xiaoyu/sounds/*.ogg}（mono OGG Vorbis，44.1 kHz，从用户给的三个视频里提取，
 * 裁掉了开头 ~0.44 秒静音，并统一做 EBU R128 归一化到 I=-20 LUFS / 峰值 -6 dB，保证三者响度一致、不刺耳）；</li>
 * <li>事件表：{@code assets/xiaoyu/sounds.json}（注意键里的 {@code "name"} 必须写成
 * {@code xiaoyu:xxx} 这种带命名空间的形式 —— 不写命名空间会被解析成 {@code minecraft:xxx}）。</li>
 * </ul>
 *
 * 代码侧：用 {@link SoundEvent#createVariableRangeEvent(ResourceLocation)} 注册到
 * {@code BuiltInRegistries.SOUND_EVENT}（可变传播距离，音量由播放时的 volume 参数控制）。
 * 与源 Mod 的做法一致（例如 {@code SoundEvents.BELL_RESONATE} 那种固定音量的事件用 createFixedRangeEvent）。
 *
 * 三个音的用途：
 * <ul>
 * <li>{@link #MOON_SUN_CAST} —— 【日月转轮】**按下 G 键那一刻**的音效（2026-09-16 换成用户给的视频背景音，替换了原版钟声）；</li>
 * <li>{@link #MOON_SUN_END_BELL} —— 【日月转轮】20 秒窗口**结束**时的钟声，全局可听（服务端 playSound(null,...)）；</li>
 * <li>{@link #MOON_SUN_TICK} —— 窗口**转动期间**的时间流逝音（齿轮声），只给使用者自己听（客户端循环播放）；</li>
 * <li>{@link #CHANGHONG_BOW_SHOT} —— 长虹弓射出灵矢时的音效（服务端广播，附近都能听见）。</li>
 * </ul>
 */
public final class AddonSounds {

    /** 日月转轮·结束钟声（全局可听） */
    public static final SoundEvent MOON_SUN_END_BELL = register("moon_sun_end_bell");

    /** 日月转轮·转动计时音（仅使用者自己听得见） */
    public static final SoundEvent MOON_SUN_TICK = register("moon_sun_tick");

    /**
     * 【日月转轮】**按下 G 键那一刻**的音效 —— 用户 2026-09-16 给的新视频背景音
     * （2.39 s 的素材裁掉开头 0.53 s 静音后 1.52 s，mono 44.1 kHz，EBU R128 归一化
     * I=-20 LUFS / 峰值 -6 dB，实测 mean -20.2 dB / max -4.9 dB）。
     *
     * **替换**了这里原来的原版钟声 {@code SoundEvents.BELL_RESONATE}。
     *
     * ⚠️ 用户同时明确「时钟的齿轮声和钟声不变」：{@link #MOON_SUN_TICK}（转动期间的齿轮滴答）
     * 与 {@link #MOON_SUN_END_BELL}（20 秒窗口结束的钟声）都保持原样。
     */
    public static final SoundEvent MOON_SUN_CAST = register("moon_sun_cast");

    /** 长虹弓射出音效 */
    public static final SoundEvent CHANGHONG_BOW_SHOT = register("changhong_bow_shot");

    /**
     * 觉醒技【长虹贯日】的音乐——用户给的视频背景音乐（5.90 s，裁掉开头 1.07 s 静音后 4.85 s，
     * EBU R128 归一化 I=-20 LUFS / 峰值 -6 dB）。**全图可听**：由
     * {@code AddonSkills#broadcastSoundGlobally} **逐人**发 {@code ClientboundSoundPacket}
     * （声源坐标 = 接收者自己的坐标 → 收听距离恒为 0，无距离衰减），
     * 该维度每一名玩家无论在哪都听得见 —— 2026-09-17 改定。
     */
    public static final SoundEvent CHANGHONG_AWAKEN_MUSIC = register("changhong_awaken_music");

    /**
     * 太渊上卿的**开局音乐**（用户 2026-10-21 提供，8.57 s，取自 mp4 视频音轨）。
     *
     * <p>照抄源 Mod 的 DIO 做法（{@code NRGameStateEvents:269-275}）：
     * 回合真正开始时，若有玩家抽到太渊，就在 **8 秒后**给**全体玩家**播放一次。
     * 播放走 {@code ServerPlayer#playNotifySound(event, SoundSource.PLAYERS, 0.5F, 1.0F)}。
     */
    public static final SoundEvent TAIYUAN_SPAWN_MUSIC = register("taiyuan_spawn_music");

    /**
     * 进入**里世界**的音效（用户 2026-10-22 提供，1.73 s）。
     * 太渊每次进入里世界时给**全体玩家**播放。
     */
    public static final SoundEvent TAIYUAN_REALM_ENTER = register("taiyuan_realm_enter");

    /**
     * 太渊**开启疯魔**时的音效（用户 2026-10-22 提供，30.3 s）。
     * 只有太渊的 Shift+G 大招走这里，**其它角色的疯魔音效不动**。
     */
    public static final SoundEvent TAIYUAN_FRENZY = register("taiyuan_frenzy");

    private AddonSounds() {
    }

    private static SoundEvent register(String path) {
        ResourceLocation id = XiaoyuAddon.id(path);
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
    }

    /** 在主入口 onInitialize() 里调用（静态字段本身在类加载时完成注册，这里只做日志/就绪保证）。 */
    public static void register() {
        XiaoyuAddon.LOGGER.info("[xiaoyu] 音效注册完成: {} / {} / {} / {} / {} / {}",
                MOON_SUN_CAST.getLocation(), MOON_SUN_END_BELL.getLocation(), MOON_SUN_TICK.getLocation(),
                CHANGHONG_BOW_SHOT.getLocation(), CHANGHONG_AWAKEN_MUSIC.getLocation(),
                TAIYUAN_SPAWN_MUSIC.getLocation(), TAIYUAN_REALM_ENTER.getLocation(),
                TAIYUAN_FRENZY.getLocation());
    }
}
