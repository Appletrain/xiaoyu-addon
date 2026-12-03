package net.xiaoyu.addon.mixin.client;

import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.client.TaiyuanClientSupport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
/**
 * 附身中的太渊在客户端也不能被当成「旁观者」。
 *
 * <h2>为什么 {@code PossessingAliveCheckMixin} 不够</h2>
 * 那个是**通用** Mixin，判定走 {@code TaiyuanMechanics.isPossessingBody(Entity)}，而它要求
 * {@code entity instanceof ServerPlayer} —— 客户端拿到的是 {@code LocalPlayer}，永远返回 false。
 * 所以客户端里凡是走 {@code GameUtils.isPlayerSpectatingOrCreative(...)} 的分支照样按旁观者走，
 * 实测残留两处身份泄漏（{@code RoleNameRenderer}）：
 *
 * <ul>
 * <li>{@code getPlayerRange}：旁观者准星 8 格就能读到玩家名，正常只有 2 格；</li>
 * <li>{@code RENDER_PLAYER_MODIFIER} 的默认分支：只有旁观者才把目标的
 *     修正者词条（爱慕者/操纵者…）拼在名字后面。</li>
 * </ul>
 *
 * <p>放在 **client** mixin 配置里（{@code xiaoyu.client.mixins.json}），服务端不会加载，
 * 因此不可能影响判死、胜负、语音组这些服务端判定 —— 那些仍由通用 Mixin 负责。
 * 只认本地玩家，别人的旁观状态不受影响。
 */
@Mixin(GameUtils.class)
public class PossessingNotSpectatorClientMixin {

    @Inject(method = "isPlayerSpectatingOrCreativeIgnoreShitSplit", at = @At("HEAD"), cancellable = true)
    private static void xiaoyu$possessingIsNotSpectatorOnClient(Player player,
            CallbackInfoReturnable<Boolean> cir) {
        if (player == null) {
            return;
        }
        Minecraft client = Minecraft.getInstance();
        if (client != null && client.player == player && TaiyuanClientSupport.isPossessingLocal()) {
            cir.setReturnValue(false);
        }
    }
}
