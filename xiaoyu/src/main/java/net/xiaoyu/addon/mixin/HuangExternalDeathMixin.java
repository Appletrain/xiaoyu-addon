package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.catalog.HuangRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 荒被「外部死法」打死时，把死亡拉回官方判死链路。
 *
 * <h2>为什么需要它</h2>
 * 2026-11-02 的服端日志里，荒是这么死的：
 * <pre>
 * [15:45:50] TheJgg_ was killed while fighting SUKURACCCC
 * [15:45:50] SUKURACCCC was killed while fighting TheJgg_
 * </pre>
 * 这类来自决斗/外部系统的击杀直接调 {@code ServerPlayer#die(...)}，**完全绕开**
 * {@code GameUtils.killPlayer} 与 {@code OnPlayerDeath} —— 于是：
 * <ul>
 *   <li>不会生成 {@code PlayerBodyEntity}（没有尸体可摸、没有尸检）；</li>
 *   <li>官方掉枪逻辑（{@code NRDeathEvents} 里挂在 {@code OnPlayerDeath} 上的
 *       {@code clearItem(左轮类)}）根本不执行 ⇒ 用户看到的「荒死后不掉枪」。</li>
 * </ul>
 *
 * <p>所以在 {@code die} 的 HEAD 处拦一道：回合进行中、正主是荒、又还没进入旁观，
 * 就 cancel 并改走 {@link GameUtils#killPlayer} —— 尸体、掉枪、统计、死亡回调全部补齐。
 *
 * <h2>为什么不会递归</h2>
 * 官方 {@code killPlayer} 不调用 {@code die()}（它只把玩家切成 SPECTATOR 并派发事件），
 * 所以走官方判死不会再次进到这里；万一将来改版改成内部调 {@code die}，
 * {@link #ROUTING} 这道闸也会让内层直接放行。
 */
@Mixin(ServerPlayer.class)
public class HuangExternalDeathMixin {

    /** 正在改道中的玩家（防止 killPlayer 内部再触发 die 时无限递归）。 */
    private static final Set<UUID> ROUTING = ConcurrentHashMap.newKeySet();

    @Inject(method = "die", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$routeHuangExternalDeath(DamageSource source, CallbackInfo ci) {
        ServerPlayer self = (ServerPlayer) (Object) this;
        if (self.level() == null || self.level().isClientSide()) {
            return;
        }
        if (ROUTING.contains(self.getUUID()) || self.isSpectator()) {
            return;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(self.level());
        if (game == null || !game.isRunning() || !game.isRole(self, HuangRoles.HUANG)) {
            return;
        }
        Player killer = source != null && source.getEntity() instanceof Player p && p != self ? p : null;
        ROUTING.add(self.getUUID());
        try {
            ci.cancel();
            self.setHealth(Math.max(1.0F, self.getMaxHealth()));
            GameUtils.killPlayer(self, true, killer, GameConstants.DeathReasons.GENERAL_ATTACK);
            XiaoyuAddon.LOGGER.info("[xiaoyu] 荒被外部死法击杀，已改走官方判死（补尸体与掉枪）：killer={}",
                    killer == null ? "无" : killer.getName().getString());
        } finally {
            ROUTING.remove(self.getUUID());
        }
    }
}
