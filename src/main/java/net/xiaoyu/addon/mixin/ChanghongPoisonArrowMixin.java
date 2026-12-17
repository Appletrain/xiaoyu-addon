package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.SRE;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.phys.EntityHitResult;
import net.xiaoyu.addon.item.AddonItems;
import net.xiaoyu.addon.item.SafeTimeGuard;
import net.xiaoyu.addon.role.catalog.AddonRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** 在箭命中阶段把长虹仙毒箭交给 SRE 官方阵亡流程。 */
@Mixin(value = AbstractArrow.class, priority = 900)
public abstract class ChanghongPoisonArrowMixin {

    @Inject(method = "onHitEntity(Lnet/minecraft/world/phys/EntityHitResult;)V",
            at = @At("HEAD"), cancellable = true)
    private void xiaoyu$killWithChanghongPoisonArrow(EntityHitResult hit, CallbackInfo ci) {
        AbstractArrow arrow = (AbstractArrow) (Object) this;
        if (SRE.isLobby || arrow.level().isClientSide() || arrow.isRemoved()
                || !(arrow instanceof Arrow)
                || !(hit.getEntity() instanceof ServerPlayer victim)
                || !(arrow.getOwner() instanceof ServerPlayer shooter)
                || victim == shooter
                || !GameUtils.isPlayerAliveAndSurvival(victim)
                || SafeTimeGuard.isBanned(shooter)
                || SafeTimeGuard.isBanned(victim)
                || !AddonItems.isPoisonArrow(arrow.getPickupItemStackOrigin())) {
            return;
        }

        SREGameWorldComponent game = SREGameWorldComponent.KEY.getNullable(shooter.serverLevel());
        if (game == null || !game.isRunning() || !game.isRole(shooter, AddonRoles.CHANGHONG_XIAN)) {
            return;
        }

        // 只接管长虹仙毒箭；其他射手与弹药直接返回，继续由官方 ArrowMixin 处理。
        GameUtils.killPlayer(victim, true, shooter, GameConstants.DeathReasons.ARROW);
        arrow.discard();
        ci.cancel();
    }
}
