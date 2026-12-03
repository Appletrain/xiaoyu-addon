package net.xiaoyu.addon.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 酒狐的第一人称眼高。
 *
 * <p>{@code Entity#getEyeHeight(Pose)} 是 final 的，子类改不了，只能拦。
 * 相机（{@code Camera#setup} → {@code Entity#getEyePosition} → {@code getEyeY}）和
 * 绝大多数射线都走它，所以改这里的收益最大。
 *
 * <p>为什么需要：winefox 整体乘 0.65 后头顶只有约 1.57 格，而原版玩家眼高 1.62，
 * 第一人称相机悬在狐狸头顶上方，正好把头发拍进画面（用户 2026-11-30 反馈）。
 * 降到 {@link JiuhuRoles#JIUHU_EYE_HEIGHT} 后相机落在头部方块内部，背面剔除掉头面，
 * 视觉上就是“从狐狸眼睛看出去”。
 *
 * <p>两端都改：客户端决定相机，服务端决定交互射线，只改一边会出现
 * “客户端瞄到了、服务端判定差半格”的错位。
 */
@Mixin(Entity.class)
public abstract class JiuhuEyeHeightMixin {

    /**
     * 真正决定相机高度的是**无参**的 {@code getEyeHeight()}（它直接读 {@code eyeHeight} 字段），
     * 不是带 {@link Pose} 的那个（那个只按姿势查 {@code EntityDimensions#eyeHeight()}）。
     *
     * <p>2026-11-30 踩过：只拦了带 Pose 的版本，{@code Camera#setup} 走的是无参版本，
     * 所以把 {@link JiuhuRoles#JIUHU_EYE_HEIGHT} 从 1.46 改到 0.96 游戏里完全没有变化。
     * 两个都拦，姿势相关逻辑（潜行/游泳的碰撞与眼位）与相机才能一致。
     */
    @Inject(method = "getEyeHeight()F", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$jiuhuEyeHeightNoPose(CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof Player player && JiuhuRoles.isJiuhu(player)) {
            cir.setReturnValue(JiuhuRoles.JIUHU_EYE_HEIGHT);
        }
    }

    @Inject(method = "getEyeHeight(Lnet/minecraft/world/entity/Pose;)F", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$jiuhuEyeHeight(Pose pose, CallbackInfoReturnable<Float> cir) {
        if ((Object) this instanceof Player player && JiuhuRoles.isJiuhu(player)) {
            cir.setReturnValue(JiuhuRoles.JIUHU_EYE_HEIGHT);
        }
    }
}
