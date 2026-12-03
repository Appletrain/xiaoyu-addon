package net.xiaoyu.addon.item;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import org.agmas.noellesroles.init.ModEffects;

/**
 * 开局安全时间（{@code ModEffects.SAFE_TIME}）的统一判定 —— 本工程物品专用。
 *
 * <p><b>为什么需要这个类</b>：官方的安全时间不是「玩家无敌」，而是
 * {@code GameMode#onRoundStart} 里调一次 {@code GameUtils#addItemCooldowns}，给三批东西统一上冷却：
 * <ol>
 * <li>{@code starrailexpress} / {@code stupidexpress} / {@code noellesroles} 三个命名空间的**全部物品**；</li>
 * <li>枪械标签 {@code TMMItemTags.GUNS} + 弓、钟、三叉戟、刀、警棍、狙击枪、黑灯等逐个；</li>
 * <li>额外给每个玩家挂 {@code SAFE_TIME} 与 {@code SKILL_BANED} 效果。</li>
 * </ol>
 * 官方物品（例如绯想之剑，在 {@code noellesroles} 里）因此会被第 1 条扫到，
 * {@code onTryHurt} 开头的 {@code getCooldowns().isOnCooldown(this)} 自然返回 FAIL —— 看起来像「它自己判了安全时间」。
 *
 * <p>本工程的物品都在 {@code xiaoyu:} 命名空间，三条都扫不到 ⇒ 必须自己判一次，
 * 否则安全时间里三真剑能一刀带走、长虹弓能射出灵矢、符纸能放出复制来的技能。
 *
 * <p>用效果而不是「回合第一分钟」来判断：官方效果会被 {@code GameUtils#removeSafeTime} /
 * 各游戏模式在开赛时显式移除，跟着它走就不会和别人改的 {@code safeTimeCooldown} 配置漂。
 */
public final class SafeTimeGuard {

    private SafeTimeGuard() {
    }

    /** 该实体当前是否处于安全时间（非生物实体一律 false）。 */
    public static boolean isBanned(Entity entity) {
        return entity instanceof LivingEntity living && living.hasEffect(ModEffects.SAFE_TIME);
    }
}
