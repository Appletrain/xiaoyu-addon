package net.xiaoyu.addon.mixin.client;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.client.TaiyuanClientSupport;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(GameUtils.class)
public class PossessingNotSpectatorClientMixin {

    @WrapMethod(method = "isPlayerSpectatingOrCreativeIgnoreShitSplit")
    private static boolean xiaoyu$possessingIsNotSpectatorOnClient(Player player, Operation<Boolean> original) {
        return !xiaoyu$isLocalPossessing(player) && original.call(player);
    }

    @WrapMethod(method = "isPlayerAliveAndSurvivalIgnoreShitSplit")
    private static boolean xiaoyu$possessingIsAliveOnClient(Player player, Operation<Boolean> original) {
        return xiaoyu$isLocalPossessing(player) || original.call(player);
    }

    @WrapMethod(method = "isPlayerEliminated")
    private static boolean xiaoyu$possessingNotEliminatedOnClient(Player player, Operation<Boolean> original) {
        return !xiaoyu$isLocalPossessing(player) && original.call(player);
    }

    @WrapMethod(method = "isPlayerEliminatedIgnoreShitSplit")
    private static boolean xiaoyu$possessingNotEliminatedRawOnClient(Player player, Operation<Boolean> original) {
        return !xiaoyu$isLocalPossessing(player) && original.call(player);
    }

    @WrapMethod(method = "isPlayerSpectator")
    private static boolean xiaoyu$possessingNotVoiceSpecOnClient(Player player, Operation<Boolean> original) {
        return !xiaoyu$isLocalPossessing(player) && original.call(player);
    }

    @org.spongepowered.asm.mixin.Unique
    private static boolean xiaoyu$isLocalPossessing(Player player) {
        if (player == null) {
            return false;
        }
        Minecraft client = Minecraft.getInstance();
        return client != null && client.player == player && TaiyuanClientSupport.isPossessingLocal();
    }
}
