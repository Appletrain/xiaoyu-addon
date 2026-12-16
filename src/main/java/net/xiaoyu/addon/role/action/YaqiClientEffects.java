package net.xiaoyu.addon.role.action;

import com.habitrain.core.api.EffectOwnershipApi;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;

import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import net.xiaoyu.addon.role.catalog.YaqiRoles;
/**
 * 妖姬「黑雾」形态的表现层辅助（**服务端**调用，类名里的 Client 指的是"给客户端看的效果"）。
 *
 * <h2>黑雾怎么表现（用户定案 2026-10-16）</h2>
 * <ul>
 * <li><b>隐身</b>：用户明确「可以让妖姬隐身」；</li>
 * <li><b>白色烟雾粒子</b>：用户记的「原版白色烟雾」= {@code ParticleTypes.WHITE_SMOKE}
 * （1.21.1 原版确实有，已用 javap 核对）；</li>
 * <li><b>速度 I</b>：需求原文「获得速度一」；</li>
 * <li><b>碰撞</b>：用户定案「靠隐身的副作用（不加额外效果）」——
 * 源 Mod 自己的 {@code CollisionRules.cantCollide} 里**已经**把
 * {@code MobEffects.INVISIBILITY} 算作不碰撞（{@code NRRulePredicateEvents.java:117}），
 * 所以这里**故意不**再加 {@code ModEffects.NO_COLLIDE}。</li>
 * </ul>
 *
 * <p>⚠️ 隐身效果会让玩家模型隐身，但**名字牌**默认还在。源 Mod 的皮革噶得是靠
 * 客户端渲染时 {@code pig.setCustomName(null)} + 不给玩家画名字来隐藏的；
 * 这里隐身是原版效果，名字牌是否隐藏取决于源 Mod 自己的名字渲染逻辑，
 * 若实机发现名字还挂在天上，需要单独处理（客户端渲染层）。
 */
public final class YaqiClientEffects {

    /** 隐身/速度的续期时长（tick）—— 只续 20 tick，靠角色 tick 不断续，避免残留。 */
    private static final int MIST_EFFECT_REFRESH_TICKS = 20;

    /**
     * 黑雾期间每次续期的粒子数量（每 tick 在玩家周围撒几粒白烟）。
     * 取小值：黑雾持续 10 秒 = 200 tick，2 粒/tick 已经是 400 粒，足够明显又不至于刷屏。
     */
    private static final int MIST_PARTICLE_COUNT = 2;

    private YaqiClientEffects() {
    }

    /**
     * 施加 / 续期黑雾效果，并撒白色烟雾粒子。
     *
     * <p>由 {@link YaqiRoles#tickYaqi} 每 tick 调用。
     */
    public static void applyMistEffects(ServerPlayer player) {
        // 已有外部效果时不冒领所有权，避免黑雾结束时把药水或其他职业的效果删掉。
        keepOwnedMistEffect(player, MobEffects.INVISIBILITY);
        keepOwnedMistEffect(player, MobEffects.MOVEMENT_SPEED);

        spawnMistParticles(player);
    }

    private static void keepOwnedMistEffect(ServerPlayer player, Holder<MobEffect> effect) {
        boolean alreadyOwned = EffectOwnershipApi.isClaimedBy(
                player.getUUID(), effect, AddonRoundCleanup.OWNER_YAQI_MIST);
        MobEffectInstance current = player.getEffect(effect);
        if (current != null && !alreadyOwned) {
            return;
        }
        if (current == null || current.getDuration() < 10) {
            player.addEffect(new MobEffectInstance(
                    effect, MIST_EFFECT_REFRESH_TICKS, 0, false, false, true));
            EffectOwnershipApi.claim(player, effect, AddonRoundCleanup.OWNER_YAQI_MIST);
        }
    }

    /**
     * 在玩家身上撒白色烟雾粒子。
     *
     * <p>用 {@code ServerLevel#sendParticles}（会广播给附近玩家），
     * 位置取玩家身体中段（{@code getY() + 1.0}），略微随机散布，看起来像"一团雾"。
     */
    private static void spawnMistParticles(ServerPlayer player) {
        ServerLevel level = player.serverLevel();
        level.sendParticles(
                ParticleTypes.WHITE_SMOKE,
                player.getX(), player.getY() + 1.0D, player.getZ(),
                MIST_PARTICLE_COUNT,
                0.35D, 0.6D, 0.35D,   // 散布半径
                0.01D);               // 速度
    }

    /**
     * 收尾：撤掉黑雾的隐身与速度。
     *
     * <p>只释放黑雾实际施加并登记的效果。已有但未登记的隐身或速度效果不会被黑雾冒领。
     */
    public static void clearMistEffects(ServerPlayer player) {
        if (player == null) {
            return;
        }
        EffectOwnershipApi.releaseAndRemoveIfOwned(
                player, MobEffects.INVISIBILITY, AddonRoundCleanup.OWNER_YAQI_MIST);
        EffectOwnershipApi.releaseAndRemoveIfOwned(
                player, MobEffects.MOVEMENT_SPEED, AddonRoundCleanup.OWNER_YAQI_MIST);
    }
}
