package net.xiaoyu.addon.mixin.client;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.xiaoyu.addon.client.TraitorDisplayRole;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/**
 * 客户端把「倒戈者」的角色查询换成一个显示副本（阵营/体力条/本能改掉，id 与颜色保留）。
 *
 * <h2>为什么只改客户端</h2>
 * 服务端要靠真实职业算技能、商店、聊天身份；客户端的身份栏、本能、体力条、结算分栏则全读角色对象。
 * 同一个 {@code SREGameWorldComponent} 类两端都在用，所以这里用 {@code world.isClientSide()} 兜住。
 *
 * <p>实测反馈（2026-11-01）就是这四个表现不对：没有杀手直觉 / 还有体力条 / 左上角阵营仍是绿色 /
 * 结算不在中立栏。它们分别读 {@code canUseInstinct()}、{@code getMaxSprintTime()}、
 * {@code isInnocent()/isNeutrals()}，都在这个返回值里。
 */
@Mixin(SREGameWorldComponent.class)
public abstract class TraitorDisplayRoleMixin {

    @Shadow
    @Final
    private Level world;

    @Inject(method = "getRole(Lnet/minecraft/world/entity/player/Player;)Lio/wifi/starrailexpress/api/SRERole;",
            at = @At("RETURN"), cancellable = true)
    private void xiaoyu$displayRole(Player player, CallbackInfoReturnable<SRERole> cir) {
        if (player == null || !world.isClientSide()) {
            return;
        }
        if (!Traitors.isTraitor(player.getUUID())) {
            return;
        }
        SRERole replaced = TraitorDisplayRole.copyOf(cir.getReturnValue());
        if (replaced != null) {
            cir.setReturnValue(replaced);
        }
    }

    @Inject(method = "getRole(Ljava/util/UUID;)Lio/wifi/starrailexpress/api/SRERole;",
            at = @At("RETURN"), cancellable = true)
    private void xiaoyu$displayRoleById(UUID id, CallbackInfoReturnable<SRERole> cir) {
        if (id == null || !world.isClientSide()) {
            return;
        }
        if (!Traitors.isTraitor(id)) {
            return;
        }
        SRERole replaced = TraitorDisplayRole.copyOf(cir.getReturnValue());
        if (replaced != null) {
            cir.setReturnValue(replaced);
        }
    }
}
