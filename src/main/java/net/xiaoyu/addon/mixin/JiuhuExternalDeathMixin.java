package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.SRE;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.event.ExternalDeathCause;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 将外部绕过 SRE 的酒狐直接 die() 调用转回官方阵亡流程。 */
@Mixin(ServerPlayer.class)
public abstract class JiuhuExternalDeathMixin {

    @Unique
    private static final Set<UUID> ROUTING = ConcurrentHashMap.newKeySet();

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$routeExternalJiuhuDeath(DamageSource source, CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (self.level() == null || self.level().isClientSide() || self.isSpectator()
                || SRE.isLobby || ROUTING.contains(self.getUUID())) {
            return;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(self.level());
        if (game == null || !game.isRunning() || !JiuhuRoles.isJiuhu(game, self)) {
            return;
        }

        Player attacker = source != null && source.getEntity() instanceof Player player && player != self
                ? player : null;
        ResourceLocation reason = ExternalDeathCause.resolve(source, attacker);

        ROUTING.add(self.getUUID());
        try {
            ci.cancel();
            // die() 已进入致死阶段，恢复生命值后让官方判死流程统一生成尸体并触发酒狐墓碑回调。
            self.setHealth(Math.max(1.0F, self.getMaxHealth()));
            GameUtils.killPlayer(self, true, attacker, reason);
            XiaoyuAddon.LOGGER.info("[xiaoyu] 酒狐外部 die() 已转交官方判死: player={} attacker={} reason={}",
                    self.getGameProfile().getName(),
                    attacker == null ? "null" : attacker.getName().getString(), reason);
        } finally {
            ROUTING.remove(self.getUUID());
        }
    }
}
