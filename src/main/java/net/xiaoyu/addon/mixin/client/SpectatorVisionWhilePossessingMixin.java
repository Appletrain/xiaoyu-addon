package net.xiaoyu.addon.mixin.client;

import io.wifi.starrailexpress.client.SREClient;
import net.xiaoyu.addon.client.TaiyuanClientSupport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 附身中的太渊虽然服务端是旁观模式（GameType.SPECTATOR），但客户端不能露出「旁观者视角」：
 * 源 Mod 里凡是 {@code SREClient.isPlayerSpectatingOrCreative()} 为真的地方都会多画一层
 * 只有旁观者才看得到的信息 —— 头顶目标角色名（RoleNameRenderer#renderHud 第 270 行那段无事件
 * 兜底）、尸体名字/凶手（PlayerBodyHud）、魔术师伪装、纵火犯状态等。附身者靠这点就能白嫖
 * 全场身份，与「附身只能看宿主视角」的设计冲突。
 *
 * <p>这里直接把客户端缓存的这个判定在「附身中」按回 false：旁观者专属渲染全部回到普通玩家
 * 水平，自己仍受真实 GameType.SPECTATOR 控制（自由视角、不能交互、躲开子弹等都不受影响），
 * 脱离附身后判定恢复。选择改这一个静态方法而不是逐个 event，是因为 RoleNameRenderer 里
 * 角色名那一段是硬编码 if、没给 OnRenderRoleName 留口子。
 */
@Mixin(SREClient.class)
public class SpectatorVisionWhilePossessingMixin {

    @Inject(method = "isPlayerSpectatingOrCreative", at = @At("HEAD"), cancellable = true)
    private static void xiaoyu$hideSpectatorOnlyInfo(CallbackInfoReturnable<Boolean> cir) {
        if (TaiyuanClientSupport.isPossessingLocal()) {
            cir.setReturnValue(false);
        }
    }
}
