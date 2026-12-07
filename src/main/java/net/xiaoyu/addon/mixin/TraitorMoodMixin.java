package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.cca.SREPlayerMoodComponent;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 倒戈者不再受「心情 / san 值」影响。
 *
 * <h2>官方是怎么放行的</h2>
 * 心情值存在 {@code SREPlayerMoodComponent} 里，三个入口都先看角色对象的
 * {@code role.getMoodType() == MoodType.REAL}：
 * <ul>
 *   <li>{@code getMood()}（{@code SREPlayerMoodComponent.java:223-231}）：不是 REAL 就返回 1</li>
 *   <li>{@code setMood(float)}（{@code :233-255}）：不是 REAL 就把值钉回 1</li>
 *   <li>{@code addMood(float)}（{@code :304-321}）：不是 REAL 就钉 1</li>
 * </ul>
 * 杀手用 {@code MoodType.FAKE}、中立多半是 {@code NONE}，所以这两类天然免疫；
 * 倒戈者保留原职业（REAL）⇒ 做任务回心情、黑灯掉心情、低心情进抑郁全都会作用到他，
 * 这是 2026-11-01 用户实测报的第二个问题。
 *
 * <p>因为 {@code getMoodType()} 没有玩家参数、无法按人区分，这里改在**组件方法**上：
 * 命中名单就 {@code getMood()} 返回 1、{@code setMood}/{@code addMood} 直接取消。
 *
 * <p>客户端那份角色对象已经换成 {@code TraitorDisplayRole} 的副本（{@code MoodType.FAKE}），
 * 所以两边一致：HUD 走杀手那一套，心情条不再按好人显示。
 */
@Mixin(SREPlayerMoodComponent.class)
public abstract class TraitorMoodMixin {

    @Shadow
    @Final
    private Player player;

    @Inject(method = "getMood", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorMoodAlwaysFull(CallbackInfoReturnable<Float> cir) {
        if (xiaoyu$isTraitor()) {
            cir.setReturnValue(1f);
        }
    }

    @Inject(method = "setMood", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorIgnoreSetMood(float mood, CallbackInfo ci) {
        if (xiaoyu$isTraitor()) {
            ci.cancel();
        }
    }

    @Inject(method = "addMood", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorIgnoreAddMood(float value, CallbackInfo ci) {
        if (xiaoyu$isTraitor()) {
            ci.cancel();
        }
    }

    private boolean xiaoyu$isTraitor() {
        return this.player != null && Traitors.isTraitor(this.player.getUUID());
    }
}
