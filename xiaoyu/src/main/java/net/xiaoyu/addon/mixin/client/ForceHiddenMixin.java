package net.xiaoyu.addon.mixin.client;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.XiaoyuEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 让「绝对隐匿」状态对**所有人**隐身（含杀手同伙）。
 *
 * <h2>为什么要抢先于源 Mod 的 {@code EntityMixinForInvisible}</h2>
 * 源 Mod 在 {@code Entity#isInvisibleTo} 的 HEAD 处重写了规则：
 * <pre>
 * if (viewer 不是旁观者) {
 *     if (viewee 与 viewer 都是杀手阵营 &amp;&amp; viewer 能看杀手同伙) {
 *         return false;      // ← 同伙看得见隐身的杀手（这是它给其它职业的设计）
 *     }
 *     return true;
 * }
 * </pre>
 * 效果是：**附身中的太渊会被杀手同伙看到名字与轮廓**。用户 2026-10-20 反馈"附身状态能被看到"。
 *
 * <p>本 Mixin 用 {@code priority = 1500}（高于默认 1000）**先执行并直接取消**，
 * 只对挂了 {@link XiaoyuEffects#HIDDEN} 标记的玩家生效，
 * 所以**不影响**其它职业（例如妖姬黑雾）原有的同伙可见行为。
 */
@Mixin(value = Entity.class, priority = 1500)
public abstract class ForceHiddenMixin {

    @Inject(method = "isInvisibleTo", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$forceHidden(Player viewer, CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof Player self)) {
            return;
        }
        if (!self.hasEffect(XiaoyuEffects.HIDDEN)) {
            return;
        }
        // 创造模式的 OP 仍然看得见（便于管理员调试/执法）
        if (viewer != null && viewer.isCreative() && viewer.hasPermissions(2)) {
            return;
        }
        cir.setReturnValue(true);
    }
}
