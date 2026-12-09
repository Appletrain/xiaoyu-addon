package net.xiaoyu.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Mixin;

import java.util.UUID;

@Mixin(SREGameWorldComponent.class)
public abstract class TraitorFactionMixin {

    @WrapMethod(method = "canIncreaseSurvivingInnocents")
    private boolean xiaoyu$traitorNotCountedAsInnocent(Player player, Operation<Boolean> original) {
        return !Traitors.isTraitor(player) && original.call(player);
    }

    /*
     * 这里**故意不**包 canIncreaseSurvivingKillers。
     *
     * 倒戈者的设计口径是「归属中立偏杀手阵营，随杀手阵营获胜」（2026-12-09 用户定案），
     * 与官方 wind_yaose（ModRoles.java:422-428，setNeutrals(true).setNeutralForKiller(true)、
     * canUseKiller=false）同类：官方 SRERole#isKiller() 把 isNeutrals / isNeutralForKiller 都排除，
     * 所以杀手中立一律不算「杀手存活」。
     *
     * 后果照官方走：真杀手全灭的瞬间 SREMurderGameMode.tickServerGameLoop（:461）判 PASSENGERS，
     * 倒戈者即使活着、握着刀也判负。官方全仓只有辉夜（THKaguyaRole:52）和妹红（THMokouRole:23）
     * 重写存活计数，理由都是「死亡后复活」，我们没有这个机制，不该借那条特例。
     */

    @WrapMethod(method = "isKillerTeam(Ljava/util/UUID;)Z")
    private boolean xiaoyu$traitorIsKillerTeamByUuid(UUID id, Operation<Boolean> original) {
        return Traitors.isTraitor(id) || original.call(id);
    }

    @WrapMethod(method = "isKillerTeam(Lnet/minecraft/world/entity/player/Player;)Z")
    private boolean xiaoyu$traitorIsKillerTeamByPlayer(Player player, Operation<Boolean> original) {
        return Traitors.isTraitor(player) || original.call(player);
    }

    @WrapMethod(method = "isKillerTeamStatic")
    private static boolean xiaoyu$traitorIsKillerTeamStatic(Player player, Operation<Boolean> original) {
        return Traitors.isTraitor(player) || original.call(player);
    }

    @WrapMethod(method = "isInnocent(Ljava/util/UUID;)Z")
    private boolean xiaoyu$traitorNotInnocentByUuid(UUID id, Operation<Boolean> original) {
        return !Traitors.isTraitor(id) && original.call(id);
    }

    @WrapMethod(method = "isInnocent(Lnet/minecraft/world/entity/player/Player;)Z")
    private boolean xiaoyu$traitorNotInnocentByPlayer(Player player, Operation<Boolean> original) {
        return !Traitors.isTraitor(player) && original.call(player);
    }

    @WrapMethod(method = "canSeeKillerTeammate")
    private boolean xiaoyu$traitorSeesKillerTeammates(Player player, Operation<Boolean> original) {
        return Traitors.isTraitor(player) || original.call(player);
    }

    @WrapMethod(method = "canPickUpRevolver")
    private boolean xiaoyu$traitorCannotPickUpRevolver(Player player, Operation<Boolean> original) {
        return !Traitors.isTraitor(player) && original.call(player);
    }
}
