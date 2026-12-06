package net.xiaoyu.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(GameUtils.class)
public class PossessingAliveCheckMixin {

    @WrapMethod(method = "isPlayerAliveAndSurvivalIgnoreShitSplit")
    private static boolean xiaoyu$possessingIsStillAlive(Player player, Operation<Boolean> original) {
        return (player != null && TaiyuanMechanics.isPossessingBody(player)) || original.call(player);
    }

    @WrapMethod(method = "isPlayerEliminated")
    private static boolean xiaoyu$possessingNotEliminated(Player player, Operation<Boolean> original) {
        return !(player != null && TaiyuanMechanics.isPossessingBody(player)) && original.call(player);
    }

    @WrapMethod(method = "isPlayerEliminatedIgnoreShitSplit")
    private static boolean xiaoyu$possessingNotEliminatedRaw(Player player, Operation<Boolean> original) {
        return !(player != null && TaiyuanMechanics.isPossessingBody(player)) && original.call(player);
    }

    @WrapMethod(method = "isPlayerSpectatingOrCreativeIgnoreShitSplit")
    private static boolean xiaoyu$possessingNotSpectator(Player player, Operation<Boolean> original) {
        return !(player != null && TaiyuanMechanics.isPossessingBody(player)) && original.call(player);
    }

    @WrapMethod(method = "isPlayerSpectator")
    private static boolean xiaoyu$possessingNotInVoiceDeathGroup(Player player, Operation<Boolean> original) {
        return !(player != null && TaiyuanMechanics.isPossessingBody(player)) && original.call(player);
    }
}
