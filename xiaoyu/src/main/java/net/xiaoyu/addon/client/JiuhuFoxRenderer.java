package net.xiaoyu.addon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.entity.JiuhuFoxEntity;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.cache.object.GeoBone;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/**
 * 酒狐 winefox 模型的实体渲染器。
 *
 * <p>缩放必须跟车万女仆一致：模型包 {@code geckolib/maid_model.json} 里给
 * {@code geckolib:winefox} 写的是 {@code "render_entity_scale": 0.65}，
 * {@code GeckoEntityMaidRenderer} 就是拿这个值去缩放的。我们固定成 0.65，
 * 否则模型会比女仆里看到的大 1/0.65 ≈ 1.54 倍。
 *
 * <p>GeckoLib 4 的 {@code GeoRenderer} 没有 {@code scaleWidth/scaleHeight/scaleDepth} 字段，
 * 缩放只能覆写 {@link #scaleModelForRender}。
 */
public class JiuhuFoxRenderer extends GeoEntityRenderer<JiuhuFoxEntity> {

    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath("xiaoyu", "textures/entity/jiuhu/jiuhu_fox.png");

    /** 与车万女仆模型包里的 {@code render_entity_scale} 保持一致。 */
    private static final float MODEL_SCALE = 0.65F;

    /**
     * 两个骨架各自的脑袋根骨：{@code AllHead} 是本体（女仆形），
     * {@code AllHead2} 是残留血量的 FOX 小狐狸那一套。藏头要把整棵子树都藏掉，
     * 否则头发（Hair → BaseHair/SideHair/LongHair…）和耳朵（Ear → Left_ear/Right_ear）
     * 还会挂在原地。
     */
    private static final String[] HEAD_ROOTS = {"AllHead", "AllHead2"};

    public JiuhuFoxRenderer(EntityRendererProvider.Context context) {
        super(context, new JiuhuFoxModel());
        this.shadowRadius = 0.4F;
        // 手持物：原版 PlayerRenderer 自带的那层被我们整只接管后不再执行，得自己补一层
        addRenderLayer(new JiuhuHeldItemLayer(this));
    }

    @Override
    public void scaleModelForRender(float widthScale, float heightScale, PoseStack poseStack,
            JiuhuFoxEntity animatable, BakedGeoModel model, boolean isReRender, float partialTick,
            int packedLight, int packedOverlay) {
        poseStack.scale(MODEL_SCALE, MODEL_SCALE, MODEL_SCALE);
        super.scaleModelForRender(widthScale, heightScale, poseStack, animatable, model, isReRender,
                partialTick, packedLight, packedOverlay);
    }

    /**
     * 第一人称藏头：相机就在头骨里，不藏的话头发糊满屏幕（小鱼 m03159）。
     *
     * <p>只藏**正在画的那一份**，画完立刻还原——模型实例是所有酒狐共用的，
     * 不还原的话旁边第三人称的酒狐也会缺头。
     */
    @Override
    public void preRender(PoseStack poseStack, JiuhuFoxEntity animatable, BakedGeoModel model,
            MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender, float partialTick,
            int packedLight, int packedOverlay, int colour) {
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick,
                packedLight, packedOverlay, colour);
        if (animatable.isHeadHidden()) {
            applyHeadHidden(model, true);
        }
    }

    @Override
    public void postRender(PoseStack poseStack, JiuhuFoxEntity animatable, BakedGeoModel model,
            MultiBufferSource bufferSource, VertexConsumer buffer, boolean isReRender, float partialTick,
            int packedLight, int packedOverlay, int colour) {
        // 无条件还原：即使这一帧没藏，也把它当作上一次可能没还原的兜底
        applyHeadHidden(model, false);
        super.postRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick,
                packedLight, packedOverlay, colour);
    }

    private static void applyHeadHidden(BakedGeoModel model, boolean hidden) {
        for (String name : HEAD_ROOTS) {
            model.getBone(name).ifPresent(bone -> setTreeHidden(bone, hidden));
        }
    }

    private static void setTreeHidden(GeoBone bone, boolean hidden) {
        bone.setHidden(hidden);
        for (GeoBone child : bone.getChildBones()) {
            setTreeHidden(child, hidden);
        }
    }

    @Override
    public ResourceLocation getTextureLocation(JiuhuFoxEntity animatable) {
        return TEXTURE;
    }
}
