package net.xiaoyu.addon.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.xiaoyu.addon.client.AnimalDisguiseRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 妖姬【变形】的模型替换点：把被变形的玩家**换成动物**渲染。
 *
 * <p>照搬源 Mod 皮革噶得的 {@code LeatherPigPlayerRenderMixin}：
 * 在 {@code PlayerRenderer.render} 的 {@code HEAD} 处拦截，
 * 先问 {@link AnimalDisguiseRenderer} 要不要接管；接管成功就 {@code ci.cancel()}，
 * 于是原版人形模型不再绘制。
 *
 * <p>⚠️ 这是本工程的"破例 Mixin"之一（另一处是 {@code InventoryPlayerGridMixin}）。
 * 之所以必须用 Mixin：Minecraft 没有提供「替换某实体渲染器」的公开 API，
 * 皮革噶得自己也走的 Mixin。
 *
 * <p>⚠️ 第一人称下自己看不到自己：原版 {@code LevelRenderer#renderLevel} 会跳过
 * 「相机所在实体」，所以还需要皮革噶得那样的第二个 Mixin（{@code LeatherPigSelfRenderMixin}）。
 * 需求里没有明确要求第一人称看到自己的动物身体，因此这里**只做第三人称**，
 * 暂不引入第三个 Mixin —— 如果你希望第一人称也看到鸡嘴/猪鼻，告诉我再加。
 *
 * <h2>⚠️ 与源 Mod「皮革噶得」抢同一个注入点（priority 就是为它设的）</h2>
 * 皮革噶得的猪形态是**被动**的 —— {@code LeatherPigPlayerComponent.serverTick()}
 * 只看「对局进行中 + 我的职业是 LEATHER_PIG」，不看任何技能状态：
 * <pre>
 * boolean shouldDisguise = gameWorld.isRunning() &amp;&amp; gameWorld.isRole(sp, ModRoles.LEATHER_PIG) &amp;&amp; ...
 * </pre>
 * 而妖姬的变形**不改变对方职业**（只加状态与效果），所以被变形者的
 * {@code isRole(LEATHER_PIG)} 仍为 true，它的
 * {@code LeatherPigPlayerRenderMixin} 照样会在这个同一个注入点
 * （{@code PlayerRenderer.render} HEAD + {@code cancellable}）抢着渲染那只猪。
 *
 * <p>两个 {@code @Inject(cancellable)} 挂同一处时，**谁先执行并 cancel，谁就赢**。
 * 官方那个 Mixin 没写 {@code priority}（默认 1000），所以这里显式设
 * {@code priority = 1500} 让我们**先执行**，从而稳定地由妖姬的动物形态接管 ——
 * 否则结果取决于 Mixin 的加载顺序，时对时错（实测风险，不是理论问题）。
 *
 * <p>副作用说明：变形结束后皮革噶得会**恢复成猪**（它的被动仍在），这是符合预期的
 * —— 妖姬只是临时盖住它 20 秒。
 */
@Mixin(value = PlayerRenderer.class, priority = 1500)
public abstract class AnimalDisguiseRenderMixin {

    @Inject(method = "render(Lnet/minecraft/client/player/AbstractClientPlayer;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"), cancellable = true)
    private void xiaoyu$renderAsAnimal(AbstractClientPlayer player, float yaw, float tickDelta,
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, CallbackInfo ci) {
        if (!AnimalDisguiseRenderer.isAnimal(player)) {
            return;
        }
        if (AnimalDisguiseRenderer.render(player, yaw, tickDelta, poseStack, bufferSource, packedLight)) {
            ci.cancel();
        }
    }
}
