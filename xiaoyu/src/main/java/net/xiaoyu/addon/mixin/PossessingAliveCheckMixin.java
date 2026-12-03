package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 附身中的太渊是**真旁观**（{@code SPECTATOR}），但官方把「旁观」算成死亡。
 *
 * <p>这和鹈鹕吞人的处理完全一样：{@code PelicanAliveCheckMixin} 注入
 * {@code GameUtils#isPlayerAliveAndSurvivalIgnoreShitSplit}，让被吞的玩家继续算「活着」。
 * 这里给附身中的太渊做同一件事 —— 否则胜负结算、技能链、存活人数都会把他当死人。
 *
 * <p>只认 {@code POSSESSING}：里世界仍是 ADVENTURE，游魂也是 ADVENTURE，不受影响。
 */
@Mixin(GameUtils.class)
public class PossessingAliveCheckMixin {

    @Inject(method = "isPlayerAliveAndSurvivalIgnoreShitSplit", at = @At("HEAD"), cancellable = true)
    private static void xiaoyu$possessingIsStillAlive(Player player,
            CallbackInfoReturnable<Boolean> cir) {
        if (player != null && TaiyuanMechanics.isPossessingBody(player)) {
            cir.setReturnValue(true);
        }
    }

    /**
     * 胜负判定用的是 {@code isPlayerEliminated(...)}（{@code SREMurderGameMode} 里统计
     * {@code killerAlive} / {@code civilianAlive}），它的实现是
     * {@code !isAlive() || isCreative() || isSpectator()} —— **不经过**上面那个方法。
     *
     * <p>不补这一条：最后一名杀手太渊一旦附身（旁观），立刻被算成"已淘汰" → 乘客胜利。
     */
    @Inject(method = "isPlayerEliminated", at = @At("HEAD"), cancellable = true)
    private static void xiaoyu$possessingNotEliminated(Player player,
            CallbackInfoReturnable<Boolean> cir) {
        if (player != null && TaiyuanMechanics.isPossessingBody(player)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isPlayerEliminatedIgnoreShitSplit", at = @At("HEAD"), cancellable = true)
    private static void xiaoyu$possessingNotEliminatedRaw(Player player,
            CallbackInfoReturnable<Boolean> cir) {
        if (player != null && TaiyuanMechanics.isPossessingBody(player)) {
            cir.setReturnValue(false);
        }
    }

    /**
     * 旁观/创造判定：很多 HUD 与角色判定拿它当"这个人已经出局"。
     * 附身中的太渊要按**正常存活玩家**对待，否则 HUD 会被当成旁观者隐藏。
     */
    @Inject(method = "isPlayerSpectatingOrCreativeIgnoreShitSplit", at = @At("HEAD"),
            cancellable = true)
    private static void xiaoyu$possessingNotSpectator(Player player,
            CallbackInfoReturnable<Boolean> cir) {
        if (player != null && TaiyuanMechanics.isPossessingBody(player)) {
            cir.setReturnValue(false);
        }
    }

    /**
     * 语音群组判定：SRE 的「死亡玩家语音频道」就是靠这个方法的。
     *
     * <ul>
     * <li>客户端 {@code SREClient} 每 30 秒检查 {@code isPlayerSpectator(client.player)}，
     *     成立就发 {@code JoinSpecGroupPayload(true)}；</li>
     * <li>服务端 {@code SREReceiverRegister.joinVoice} 再检查一次，成立就
     *     {@code TrainVoicePlugin.addPlayer(...)}，把人塞进 hidden 的 "Train Spectators" 群组。</li>
     * </ul>
     *
     * <p>两头都是这一个方法，所以补这里即可：附身中的太渊不再被拉进死亡频道。
     */
    @Inject(method = "isPlayerSpectator", at = @At("HEAD"), cancellable = true)
    private static void xiaoyu$possessingNotInVoiceDeathGroup(Player player,
            CallbackInfoReturnable<Boolean> cir) {
        if (player != null && TaiyuanMechanics.isPossessingBody(player)) {
            cir.setReturnValue(false);
        }
    }
}
