package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.cca.SREGameRoundEndComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.server.level.ServerLevel;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.UUID;

/**
 * 结算画面小皇冠按「玩家级阵营」判定（2026-11-02）。
 *
 * <p>皇冠本身是官方已有的：{@code RoundTextRenderer} 里 {@code if (entry.hasWin)} 画一个金色皇冠
 * （`RoundTextRenderer.java:381-388`），{@code hasWin} 由 {@code GameUtils.recordWinStats} 里
 * {@code roundEnd.setPlayerWin(...)} 逐个写。
 *
 * <p>问题是那个判定读的是**角色对象**：{@code playerRole.winWithKiller()} / {@code winWithInnocent()}。
 * 倒戈者（{@link Traitors}）保留平民职业，所以：平民赢时他被算赢（错，实际他站杀手一侧）、
 * 杀手赢时他反而没有皇冠（错）。这里在官方统计跑完之后按名单纠正一次：
 * <ul>
 * <li>{@code KILLERS} 胜 → 倒戈者算赢（有皇冠）；</li>
 * <li>其它结局（平民/超时/中立/恋人…）→ 倒戈者算输。</li>
 * </ul>
 *
 * <p>只改「皇冠/胜败」这一项，不碰官方的 {@code PlayerStats} 计数（那些累加发生在纠正之前，
 * 仍按角色对象记一次，属于已知观感差异，见 README §11.10）。改完必须 {@code sync()}：
 * 皇冠由客户端读同步过的 {@code RoundEndData.hasWin} 决定。
 */
@Mixin(GameUtils.class)
public class TraitorWinCrownMixin {

    @Inject(method = "recordWinStats", at = @At("RETURN"))
    private static void xiaoyu$traitorWinnerCrown(ServerLevel world, SREGameRoundEndComponent roundEnd,
                                                  SREGameWorldComponent gameComponent, boolean onlyOneWinner,
                                                  CallbackInfo ci) {
        if (world == null || world.isClientSide()) {
            return;
        }
        if (Traitors.size() == 0) {
            return;
        }
        boolean killersWon = roundEnd.getWinStatus() == GameUtils.WinStatus.KILLERS;
        for (UUID id : Traitors.snapshot()) {
            roundEnd.setPlayerWin(id, killersWon);
        }
        roundEnd.sync();
    }
}
