package net.xiaoyu.addon.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.xiaoyu.addon.client.JiuhuFoxRenderSupport;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 酒狐的模型替换点：把酒狐玩家渲染成 winefox。
 *
 * <p>与 {@link AnimalDisguiseRenderMixin}（妖姬变形，priority 1500）同一个注入点，
 * 这里用 **1600** 让我们先执行：酒狐是**职业**，比临时变形优先级高 ——
 * 一个人既是酒狐又被妖姬变形时，应该看到狐狸而不是动物。
 *
 * <p>为什么必须 Mixin：Minecraft 没有公开的「替换玩家渲染器」API，
 * 源 Mod 的皮革噶得、丰饶猪也都是这么做的。
 *
 * <p>第一人称：原版会跳过相机所在实体，所以自己看不到自己的狐狸身体 ——
 * 与用户确认过的「第一人称看不到自己」一致（设计 §10）。
 */
@Mixin(value = PlayerRenderer.class, priority = 1600)
public abstract class JiuhuFoxRenderMixin {

    @Inject(method = "render(Lnet/minecraft/client/player/AbstractClientPlayer;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
            at = @At("HEAD"), cancellable = true)
    private void xiaoyu$renderAsFox(AbstractClientPlayer player, float yaw, float tickDelta,
            PoseStack poseStack, MultiBufferSource bufferSource, int packedLight, CallbackInfo ci) {
        if (!JiuhuFoxRenderSupport.isJiuhu(player)) {
            return;
        }
        if (JiuhuFoxRenderSupport.render(player, yaw, tickDelta, poseStack, bufferSource, packedLight)) {
            ci.cancel();
        }
    }
}
