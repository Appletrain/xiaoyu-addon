package net.xiaoyu.addon.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.xiaoyu.addon.role.behavior.YouhunMechanics;
/**
 * 附身中的太渊**不能捡东西**。
 *
 * <h2>为什么需要它</h2>
 * 用户 2026-10-23 实测：附身中地上别人丢的道具会被"看不见的本体"捡走 ——
 * 因为拾取判定只看「实体走到物品上 + 背包有空位」，`isPickable=false` / 隐身 / 缩体型
 * 全都管不到这一条。要做出「旁观那种没有实体」的手感，就必须单独掐掉拾取入口。
 *
 * <p>注入点选 {@code ItemEntity#playerTouch(Player)}（1.21.1 映射已核对）：
 * 这是服务端**唯一**的物品拾取入口（玩家踩到物品 → 调 {@code playerTouch}）。
 * 只拦「附身中」——里世界 / 游魂的拾取不属于本次需求，保持原样。
 */
@Mixin(ItemEntity.class)
public abstract class NoPickupWhilePossessingMixin {

    @Inject(method = "playerTouch", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$noPickupWhilePossessing(Player player, CallbackInfo ci) {
        if (player instanceof ServerPlayer sp
                && (TaiyuanMechanics.isPossessingBody(sp)
                        || net.xiaoyu.addon.role.behavior.YouhunMechanics.isHoldingBody(sp))) {
            ci.cancel();
        }
    }
}
