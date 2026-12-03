package net.xiaoyu.addon.mixin.client;

import io.wifi.starrailexpress.util.TrueFalseAndCustomResult;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.xiaoyu.addon.client.TaiyuanInstincts;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让太渊的**标记载荷**压过目标侧的「别看见我」。
 *
 * <h2>为什么事件不够用（2026-10-25 小透明实测）</h2>
 * 源 Mod 的 {@code RoleInstinctRegister#registerNormalLogic} 自己也挂在
 * {@code CommonInstinctEvents.ALIVE_COMMON_BEFORE_EVENT} 上，并且**注册得比我们早**
 * （官方客户端初始化先跑）。它里面：
 *
 * <pre>
 * if (target instanceof Player tp &amp;&amp; isTargetInvisibleToInstinct(tp))
 *     return TrueFalseAndCustomResult.disallow();
 * </pre>
 *
 * 而 {@code isTargetInvisibleToInstinct} 写死了小透明 / 持烛者 / 捣蛋鬼 / 赌徒四个角色。
 * 事件分发是「首个非 pass 生效」，于是我们后注册的 BEFORE 监听器**永远轮不到执行**，
 * 后面 {@code getToggledOnBeSeenInstinctType()} 那条 NONE 分支也就无所谓了。
 * 事件没有优先级参数，无法靠注册顺序解决 → 只能在分发入口抢答。
 *
 * <p>因此直接注入 {@code InstinctManager#getCommonAliveInstinct} 的 HEAD：本地玩家是太渊、
 * 且目标在他自己的标记表里，就直接给出标记色并取消原方法。标记是太渊自己的载荷，
 * 理应压过目标侧的隐藏声明（否则「标记」这件事对小透明类角色完全失效）。
 */
@Mixin(targets = "org.agmas.noellesroles.client.utils.InstinctManager")
public class MarkedHighlightMixin {

    @Inject(method = "getCommonAliveInstinct", at = @At("HEAD"), cancellable = true)
    private static void xiaoyu$forceMarkedHighlight(LocalPlayer self, Entity target, boolean instinctEnabled,
            Minecraft client, CallbackInfoReturnable<TrueFalseAndCustomResult<Integer>> cir) {
        Integer color = TaiyuanInstincts.markColorOrNull(self, target);
        if (color == null) {
            return;
        }
        cir.setReturnValue(TrueFalseAndCustomResult.custom(color));
    }
}
