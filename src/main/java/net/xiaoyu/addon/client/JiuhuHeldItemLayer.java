package net.xiaoyu.addon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.xiaoyu.addon.entity.JiuhuFoxEntity;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoRenderer;
import software.bernie.geckolib.renderer.layer.GeoRenderLayer;

/**
 * 酒狐手持物渲染层。
 *
 * <p>为什么必须自己画：我们从 {@code PlayerRenderer} 整只接管了身体，原版那套
 * {@code ItemInHandLayer} 跟着一起被 cancel 掉了，所以手里什么都不显示。
 *
 * <h2>挂点照车万女仆的 **Gecko 版**</h2>
 * 女仆有两套手持物实现，winefox 是 Gecko 模型，要走下面那套：
 * <ul>
 *   <li>{@code LayerMaidHeldItem}（旧 Bedrock 模型）：挂 {@code armRight/armLeft} 大臂骨，
 *       偏移是 {@code X(-90) → Y(180) → translate(±1/16, 0.125, -0.525)}；</li>
 *   <li>{@code GeckoLayerMaidHeld}（Gecko 模型）：挂 {@code rightHandBones()/leftHandBones()}——
 *       **手部定位骨**，偏移只有 {@code translate(0, -0.0625, -0.1)} + {@code X(-90)}。</li>
 * </ul>
 * 我们一开始照的是旧版（大臂 + 一长串偏移），位置一直不对；改成 Gecko 版后实测正好
 * （用户 2026-11-30 确认「现在就是最好的位置」）。
 *
 * <h2>为什么还要补一个枢轴位移</h2>
 * GeckoLib 在 {@code renderForBone} 交给我们的矩阵是「绕枢轴」的
 * {@code T(pivot) · R · S · T(-pivot)}，而女仆那边 {@code translateMatrixToBone + translateToPivotPoint}
 * 得到的原点就在枢轴上。再乘一个 {@code T(pivot)} 两者才等价——这一条是实测确认的
 * （开着才是正确位置），不要删。
 */
public class JiuhuHeldItemLayer extends GeoRenderLayer<JiuhuFoxEntity> {

    /** 手部定位骨（winefox 的 geo 里就这两根）。 */
    private static final String RIGHT_HAND = "RightHandLocator";
    private static final String LEFT_HAND = "LeftHandLocator";

    /** 女仆 Gecko 版的固定偏移：先下移 1/16 格、再往前 0.1 格，然后让物品竖着朝天。 */
    private static final float OFFSET_Y = -0.0625F;
    private static final float OFFSET_Z = -0.1F;
    private static final float ROT_X_DEGREES = -90.0F;

    public JiuhuHeldItemLayer(GeoRenderer<JiuhuFoxEntity> renderer) {
        super(renderer);
    }

    @Override
    public void renderForBone(PoseStack poseStack, JiuhuFoxEntity animatable, GeoBone bone, RenderType renderType,
            MultiBufferSource bufferSource, VertexConsumer buffer, float partialTick, int packedLight,
            int packedOverlay) {
        boolean right = RIGHT_HAND.equals(bone.getName());
        boolean left = LEFT_HAND.equals(bone.getName());
        if (!right && !left) {
            return;
        }
        ItemStack stack = right ? animatable.getMainHandItem() : animatable.getOffhandItem();
        if (stack.isEmpty()) {
            return;
        }

        poseStack.pushPose();
        // 把原点挪回枢轴，抵消 GeckoLib 的 T(-pivot)（见类注释）
        poseStack.translate(bone.getPivotX() / 16.0, bone.getPivotY() / 16.0, bone.getPivotZ() / 16.0);
        poseStack.translate(0.0F, OFFSET_Y, OFFSET_Z);
        poseStack.mulPose(Axis.XP.rotationDegrees(ROT_X_DEGREES));
        Minecraft.getInstance().getItemRenderer().renderStatic(
                stack,
                right ? ItemDisplayContext.THIRD_PERSON_RIGHT_HAND : ItemDisplayContext.THIRD_PERSON_LEFT_HAND,
                packedLight,
                packedOverlay,
                poseStack,
                bufferSource,
                animatable.level(),
                animatable.getId());
        poseStack.popPose();
    }
}
