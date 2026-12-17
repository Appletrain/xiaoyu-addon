package net.xiaoyu.addon.event;

import io.wifi.starrailexpress.game.GameConstants.DeathReasons;
import io.wifi.starrailexpress.index.TMMItems;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;

/** 外部 die() 回流时保留 SRE 弱效护盾依赖的死因。攻击者由各角色按自身规则认定。 */
public enum ExternalDeathCause {
    KNIFE, GENERAL_ATTACK, ARROW, TRIDENT, FALL_DAMAGE, DROWNED, LAVA, GENERIC;

    /** 从直接攻击实体或弹射物主人还原外部 die() 的玩家攻击者。 */
    public static Player resolveAttacker(DamageSource source, Player victim) {
        if (source == null) {
            return null;
        }
        Player attacker = asOtherPlayer(source.getEntity(), victim);
        if (attacker != null) {
            return attacker;
        }
        return asOtherPlayer(source.getDirectEntity(), victim);
    }

    private static Player asOtherPlayer(Entity entity, Player victim) {
        if (entity instanceof Player player) {
            return player == victim ? null : player;
        }
        if (entity instanceof Projectile projectile && projectile.getOwner() instanceof Player player
                && player != victim) {
            return player;
        }
        return null;
    }

    public static ResourceLocation resolve(DamageSource source, Player attacker) {
        String messageId = source == null ? "" : source.getMsgId();
        boolean knifeAttack = attacker instanceof ServerPlayer player
                && player.getMainHandItem().is(TMMItems.KNIFE);
        // 只在实际判死时读取 SRE 常量，避免枚举初始化触发游戏注册。
        return switch (classify(messageId, knifeAttack)) {
            case KNIFE -> DeathReasons.KNIFE;
            case GENERAL_ATTACK -> DeathReasons.GENERAL_ATTACK;
            case ARROW -> DeathReasons.ARROW;
            case TRIDENT -> DeathReasons.TRIDENT;
            case FALL_DAMAGE -> DeathReasons.FALL_DAMAGE;
            case DROWNED -> DeathReasons.DROWNED;
            case LAVA -> DeathReasons.LAVA;
            case GENERIC -> DeathReasons.GENERIC;
        };
    }

    static ExternalDeathCause classify(String messageId, boolean knifeAttack) {
        return switch (messageId) {
            case "player" -> knifeAttack ? KNIFE : GENERAL_ATTACK;
            case "arrow" -> ARROW;
            case "trident" -> TRIDENT;
            case "fall" -> FALL_DAMAGE;
            case "drown" -> DROWNED;
            case "lava" -> LAVA;
            default -> GENERIC;
        };
    }
}
