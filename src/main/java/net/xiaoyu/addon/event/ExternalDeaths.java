package net.xiaoyu.addon.event;

import io.wifi.starrailexpress.api.role.RoleRuntime;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import net.xiaoyu.addon.role.catalog.HuangRoles;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;
import net.xiaoyu.addon.role.catalog.TaiyuanRoles;

/** Route vanilla deaths into the same SRE damage, shield and role conversion flow. */
public final class ExternalDeaths {
    private ExternalDeaths() {}
    private static final Set<UUID> ROUTING = ConcurrentHashMap.newKeySet();

    public static boolean routeHuang(ServerPlayer self, DamageSource source) {
        if (self.level() == null || self.level().isClientSide()) {
            return false;
        }
        if (ROUTING.contains(self.getUUID()) || self.isSpectator()) {
            return false;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(self.level());
        if (game == null || !game.isRunning() || !game.isRole(self, HuangRoles.HUANG)) {
            return false;
        }
        Player killer = source != null && source.getEntity() instanceof Player p && p != self ? p : null;
        ROUTING.add(self.getUUID());
        try {
            self.setHealth(Math.max(1.0F, self.getMaxHealth()));
            GameUtils.killPlayer(self, true, killer, GameConstants.DeathReasons.GENERAL_ATTACK);
            XiaoyuAddon.LOGGER.info("[xiaoyu] 荒被外部死法击杀，已改走官方判死（补尸体与掉枪）：killer={}",
                    killer == null ? "无" : killer.getName().getString());
        } finally {
            ROUTING.remove(self.getUUID());
        }
        return true;
    }

    public static boolean routeJiuhu(ServerPlayer self, DamageSource source) {
        if (self.level() == null || self.level().isClientSide() || self.isSpectator()
                || RoleRuntime.inLobby() || ROUTING.contains(self.getUUID())) {
            return false;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(self.level());
        if (game == null || !game.isRunning() || !JiuhuRoles.isJiuhu(game, self)) {
            return false;
        }

        Player attacker = source != null && source.getEntity() instanceof Player player && player != self
                ? player : null;
        ResourceLocation reason = ExternalDeathCause.resolve(source, attacker);

        ROUTING.add(self.getUUID());
        try {
            // die() 已进入致死阶段，恢复生命值后让官方判死流程统一生成尸体并触发酒狐墓碑回调。
            self.setHealth(Math.max(1.0F, self.getMaxHealth()));
            GameUtils.killPlayer(self, true, attacker, reason);
            XiaoyuAddon.LOGGER.info("[xiaoyu] 酒狐外部 die() 已转交官方判死: player={} attacker={} reason={}",
                    self.getGameProfile().getName(),
                    attacker == null ? "null" : attacker.getName().getString(), reason);
        } finally {
            ROUTING.remove(self.getUUID());
        }
        return true;
    }

    public static boolean routeTaiyuan(ServerPlayer self, DamageSource source) {
        if (self.level() == null || RoleRuntime.inLobby() || TaiyuanMechanics.isReallyDying(self)) {
            return false;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(self.level());
        if (game == null || !game.isRunning() || !TaiyuanRoles.isTaiyuan(game, self)) {
            return false;
        }

        // 原版 die() 已经进入致死阶段。先恢复生命值，再让官方阵亡事件决定盾是否挡下。
        self.setHealth(self.getMaxHealth());

        ServerPlayer attacker = TaiyuanMechanics.attackerOf(source);
        ResourceLocation reason = ExternalDeathCause.resolve(source, attacker);
        XiaoyuAddon.LOGGER.info("[太渊上卿] 外部 die() 已转交官方判死: player={} attacker={} reason={}",
                self.getName().getString(),
                attacker == null ? "null" : attacker.getName().getString(),
                reason);
        GameUtils.killPlayer(self, true, attacker, reason);
        return true;
    }
}
