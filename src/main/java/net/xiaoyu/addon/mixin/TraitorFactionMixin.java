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
    @org.spongepowered.asm.mixin.Shadow
    @org.spongepowered.asm.mixin.Final
    private net.minecraft.world.level.Level world;

    private boolean xiaoyu$isConverted(UUID id) {
        return world.isClientSide() ? Traitors.onClient(id) : Traitors.isTraitor(id);
    }

    private static boolean xiaoyu$isConvertedPlayer(Player player) {
        return player != null && Traitors.isTraitor(player);
    }

    @WrapMethod(method = "isNeutralForKiller")
    private boolean xiaoyu$neutralAlly(Player player, Operation<Boolean> original) {
        return xiaoyu$isConverted(player.getUUID()) || original.call(player);
    }

    @WrapMethod(method = "canIncreaseSurvivingInnocents")
    private boolean xiaoyu$traitorNotCountedAsInnocent(Player player, Operation<Boolean> original) {
        return !xiaoyu$isConverted(player.getUUID()) && original.call(player);
    }

    @WrapMethod(method = "canIncreaseSurvivingKillers")
    private boolean xiaoyu$excludeConvertedKiller(net.minecraft.server.level.ServerPlayer player,
                                                  Operation<Boolean> original) {
        return !xiaoyu$isConverted(player.getUUID()) && original.call(player);
    }

    @WrapMethod(method = "isKillerTeam(Ljava/util/UUID;)Z")
    private boolean xiaoyu$traitorIsKillerTeamByUuid(UUID id, Operation<Boolean> original) {
        return xiaoyu$isConverted(id) || original.call(id);
    }

    @WrapMethod(method = "isKillerTeam(Lnet/minecraft/world/entity/player/Player;)Z")
    private boolean xiaoyu$traitorIsKillerTeamByPlayer(Player player, Operation<Boolean> original) {
        return xiaoyu$isConverted(player.getUUID()) || original.call(player);
    }

    @WrapMethod(method = "isKillerTeamStatic")
    private static boolean xiaoyu$traitorIsKillerTeamStatic(Player player, Operation<Boolean> original) {
        return xiaoyu$isConvertedPlayer(player) || original.call(player);
    }

    @WrapMethod(method = "isInnocent(Ljava/util/UUID;)Z")
    private boolean xiaoyu$traitorNotInnocentByUuid(UUID id, Operation<Boolean> original) {
        return !xiaoyu$isConverted(id) && original.call(id);
    }

    @WrapMethod(method = "isInnocent(Lnet/minecraft/world/entity/player/Player;)Z")
    private boolean xiaoyu$traitorNotInnocentByPlayer(Player player, Operation<Boolean> original) {
        return !xiaoyu$isConverted(player.getUUID()) && original.call(player);
    }

    @WrapMethod(method = "canSeeKillerTeammate")
    private boolean xiaoyu$traitorSeesKillerTeammates(Player player, Operation<Boolean> original) {
        return xiaoyu$isConverted(player.getUUID()) || original.call(player);
    }

    @WrapMethod(method = "canPickUpRevolver")
    private boolean xiaoyu$traitorCannotPickUpRevolver(Player player, Operation<Boolean> original) {
        return !xiaoyu$isConverted(player.getUUID()) && original.call(player);
    }
}
