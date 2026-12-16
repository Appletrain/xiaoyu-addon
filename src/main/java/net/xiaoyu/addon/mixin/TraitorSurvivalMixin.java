package net.xiaoyu.addon.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.game.modes.SREMurderGameMode;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** 官方主循环直接查共享职业对象，绕开了按玩家查询的阵营接口。 */
@Mixin(SREMurderGameMode.class)
public abstract class TraitorSurvivalMixin {
    @ModifyExpressionValue(method = "tickServerGameLoop", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/api/SRERole;canIncreaseSurvivingInnocents()Z"))
    private boolean xiaoyu$countPassenger(boolean original, @Local ServerPlayer player) {
        return Traitors.countsForSurvival(original, player.getUUID());
    }

    @ModifyExpressionValue(method = "tickServerGameLoop", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/api/SRERole;canIncreaseSurvivingKillers()Z"))
    private boolean xiaoyu$countKiller(boolean original, @Local ServerPlayer player) {
        return Traitors.countsForSurvival(original, player.getUUID());
    }

    // 官方先判平民全灭。只剩倒戈者时不能让他们独立获胜，后续特殊胜利仍由官方处理。
    @ModifyExpressionValue(method = "tickServerGameLoop", at = @At(value = "FIELD",
            target = "Lio/wifi/starrailexpress/game/GameUtils$WinStatus;KILLERS:Lio/wifi/starrailexpress/game/GameUtils$WinStatus;"))
    private GameUtils.WinStatus xiaoyu$noSoloWin(GameUtils.WinStatus original,
                                                @Local(argsOnly = true) ServerLevel world) {
        return Traitors.onlyTraitorsAlive(world.players(), GameUtils::isPlayerEliminated, ServerPlayer::getUUID)
                ? GameUtils.WinStatus.PASSENGERS : original;
    }
}
