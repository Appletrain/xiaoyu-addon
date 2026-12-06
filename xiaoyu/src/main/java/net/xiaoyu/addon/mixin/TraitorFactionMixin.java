package net.xiaoyu.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.server.level.ServerPlayer;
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

    // 2026-12-03 用户拍板方案 B：倒戈者按「杀手中立」结算，不再算作杀手存活。
    // 原来这里有一个 canIncreaseSurvivingKillers → true 的注入（真杀手全灭后靠他续命），
    // 与结算画面的中立栏不一致，已删除；胜负现在完全跟随 official 的 isKiller() 判定。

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
