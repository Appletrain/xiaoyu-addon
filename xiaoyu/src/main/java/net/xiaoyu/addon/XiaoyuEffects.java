package net.xiaoyu.addon;

import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import org.agmas.noellesroles.content.effects.SimpleMobEffect;

/**
 * 本模组自己注册的药水效果（只作为**状态标记**用，不带任何 tick 逻辑）。
 *
 * <h2>{@link #HIDDEN} —— 「绝对隐匿」</h2>
 * 太渊在**附身 / 游魂 / 里世界**时挂上它，配合客户端 Mixin
 * {@code net.xiaoyu.addon.mixin.client.ForceHiddenMixin}（优先级 1500，
 * 比源 Mod 的 {@code EntityMixinForInvisible} 高）让
 * {@code Entity#isInvisibleTo} 对**所有人**返回 true。
 *
 * <p>为什么必须自己造一个标记效果：
 * <ul>
 * <li>只调 {@code setInvisible(true)} 不够 —— 源 Mod 的 {@code EntityMixinForInvisible}
 *     会让**杀手同伙看见隐身的杀手**（这是它给其它职业的设计）；</li>
 * <li>想覆盖它就必须能判断"这个玩家是不是正处于我要隐藏的状态"，
 *     而**别的客户端**只有同步过来的**药水效果**，拿不到对方的 RoleData。</li>
 * </ul>
 * 所以用一个"空效果"当跨客户端标记：效果本身不影响任何数值。
 */
public final class XiaoyuEffects {

    /** 绝对隐匿（仅状态标记；由客户端 Mixin 读取）。 */
    public static final Holder<MobEffect> HIDDEN = Registry.registerForHolder(
            BuiltInRegistries.MOB_EFFECT,
            XiaoyuAddon.id("taiyuan_hidden"),
            new SimpleMobEffect(MobEffectCategory.BENEFICIAL, 0x1A1A22));

    /**
     * 游魂标记（{@code xiaoyu:taiyuan_wraith}）—— 客户端据此禁道具 / 画倒计时。
     *
     * <p>为什么要单独一个效果：游魂现在是一个**独立角色**（{@code xiaoyu:youhun}），
     * 客户端拿不到"自己是不是游魂"的可靠同步字段，但**药水效果一定同步**。
     */
    public static final Holder<MobEffect> WRAITH = Registry.registerForHolder(
            BuiltInRegistries.MOB_EFFECT,
            XiaoyuAddon.id("taiyuan_wraith"),
            new SimpleMobEffect(MobEffectCategory.BENEFICIAL, 0x2B1B3A));

    /**
     * 游魂「附身中」标记（{@code xiaoyu:taiyuan_held}）。
     *
     * <p>为什么要单独一个标记：游魂平时是**可被选中**的（WRAITH 用来给杀手留反制空间），
     * 但一旦附身（HOLD），它就是"贴在宿主身上的一团影子"——不应该再被准星/技能选中。
     * {@code UntargetableWhileHeldMixin} 里按"HIDDEN &&（不是游魂 或 带 HELD）"判定，
     * 这样只影响**附身中的游魂**，不影响未附身的游魂。
     */
    public static final Holder<MobEffect> HELD = Registry.registerForHolder(
            BuiltInRegistries.MOB_EFFECT,
            XiaoyuAddon.id("taiyuan_held"),
            new SimpleMobEffect(MobEffectCategory.BENEFICIAL, 0x3A2B4A));

    private XiaoyuEffects() {
    }

    /** 强制类加载（在 common 初始化里调一次，确保两端都注册）。 */
    public static void register() {
        // 静态字段在类加载时已完成注册，这里只是触发类初始化
        XiaoyuAddon.LOGGER.debug("[xiaoyu] 已注册状态标记效果: {}", HIDDEN.value());
    }
}
