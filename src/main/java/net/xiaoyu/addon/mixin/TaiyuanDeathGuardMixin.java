package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.SRE;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.index.TMMItems;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import net.xiaoyu.addon.role.catalog.TaiyuanRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 将外部直接调用的 die() 拉回 SRE 官方判死流程。
 *
 * <p>外部插件直接调用 die() 会跳过 SRE 的护盾结算与死亡事件。这里取消原始调用，
 * 再以非强制判死进入 GameUtils.killPlayer，让 SRE 处理普通护盾、弱效护盾和疯魔护甲，
 * 最后由 TaiyuanEvents 的 AfterShield 事件判断是否转成游魂。
 */
@Mixin(ServerPlayer.class)
public class TaiyuanDeathGuardMixin {

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$routeExternalTaiyuanDeath(DamageSource source, CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (self.level() == null || SRE.isLobby || TaiyuanMechanics.isReallyDying(self)) {
            return;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(self.level());
        if (game == null || !game.isRunning() || !TaiyuanRoles.isTaiyuan(game, self)) {
            return;
        }

        ci.cancel();
        // 原版 die() 已经进入致死阶段。先恢复生命值，再让官方阵亡事件决定盾是否挡下。
        self.setHealth(self.getMaxHealth());

        ServerPlayer attacker = TaiyuanMechanics.attackerOf(source);
        ResourceLocation reason = switch (mapDamageCause(
                source == null ? "" : source.getMsgId(),
                attacker != null && attacker.getMainHandItem().is(TMMItems.KNIFE))) {
            case KNIFE -> GameConstants.DeathReasons.KNIFE;
            case GENERAL_ATTACK -> GameConstants.DeathReasons.GENERAL_ATTACK;
            case ARROW -> GameConstants.DeathReasons.ARROW;
            case TRIDENT -> GameConstants.DeathReasons.TRIDENT;
            case FALL_DAMAGE -> GameConstants.DeathReasons.FALL_DAMAGE;
            case DROWNED -> GameConstants.DeathReasons.DROWNED;
            case LAVA -> GameConstants.DeathReasons.LAVA;
            case GENERIC -> GameConstants.DeathReasons.GENERIC;
        };
        XiaoyuAddon.LOGGER.info("[太渊上卿] 外部 die() 已转交官方判死: player={} attacker={} reason={}",
                self.getName().getString(),
                attacker == null ? "null" : attacker.getName().getString(),
                reason);
        GameUtils.killPlayer(self, true, attacker, reason);
    }

    /** 将可识别的原版伤害类型换成 SRE 死因，供弱效护盾按死因正常判定。 */
    enum DamageCause {
        KNIFE,
        GENERAL_ATTACK,
        ARROW,
        TRIDENT,
        FALL_DAMAGE,
        DROWNED,
        LAVA,
        GENERIC
    }

    static DamageCause mapDamageCause(String messageId, boolean knifeAttack) {
        return switch (messageId) {
            case "player" -> knifeAttack ? DamageCause.KNIFE : DamageCause.GENERAL_ATTACK;
            case "arrow" -> DamageCause.ARROW;
            case "trident" -> DamageCause.TRIDENT;
            case "fall" -> DamageCause.FALL_DAMAGE;
            case "drown" -> DamageCause.DROWNED;
            case "lava" -> DamageCause.LAVA;
            default -> DamageCause.GENERIC;
        };
    }
}
