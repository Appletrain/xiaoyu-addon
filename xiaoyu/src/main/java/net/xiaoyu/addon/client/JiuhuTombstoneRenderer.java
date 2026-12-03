package net.xiaoyu.addon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.entity.JiuhuTombstoneEntity;
import software.bernie.geckolib.cache.object.BakedGeoModel;
import software.bernie.geckolib.renderer.GeoEntityRenderer;

/**
 * 酒狐墓碑的渲染（GeckoLib，车万女仆的墓碑模型）。
 *
 * <p>和女仆保持一致的三点：
 * <ul>
 *   <li>模型是 bedrock 几何，GeckoLib 按 1 单位 = 1/16 格处理，正好 1 格宽、约 1.43 格高；</li>
 *   <li>贴图按维度三选一（主世界 / 下界 / 末地）；</li>
 *   <li>不投影子、不写名字 —— 复活权限靠右键判定，不靠名牌提示。</li>
 * </ul>
 *
 * <p>朝向：墓碑是十字形，正面朝 +Z 是模型自带的方向；这里跟随实体 {@code yBodyRot}，
 * 让它在被放下时朝着酒狐倒下的方向。
 */
public class JiuhuTombstoneRenderer extends GeoEntityRenderer<JiuhuTombstoneEntity> {

    /** 墓碑模型 1 格宽、22.9 单位高（≈1.43 格），不再缩放；只做一点点贴地修正。 */
    private static final float GROUND_OFFSET = 0.02F;

    public JiuhuTombstoneRenderer(EntityRendererProvider.Context context) {
        super(context, new JiuhuTombstoneModel());
        this.shadowRadius = 0.4F;
        this.shadowStrength = 0.5F;
    }

    @Override
    public void render(JiuhuTombstoneEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource buffer, int packedLight) {
        super.render(entity, entityYaw, partialTick, poseStack, buffer, packedLight);
    }

    @Override
    public void preRender(PoseStack poseStack, JiuhuTombstoneEntity animatable, BakedGeoModel model,
                          MultiBufferSource bufferSource, com.mojang.blaze3d.vertex.VertexConsumer buffer,
                          boolean isReRender, float partialTick, int packedLight, int packedOverlay, int colour) {
        // 几何原点在方块底部中心，但 bedrock 的 cube 从 y=1.6 单位起，抬 0.02 格避免与地面 z-fighting
        poseStack.translate(0.0D, GROUND_OFFSET, 0.0D);
        super.preRender(poseStack, animatable, model, bufferSource, buffer, isReRender, partialTick, packedLight, packedOverlay, colour);
    }

    @Override
    public ResourceLocation getTextureLocation(JiuhuTombstoneEntity animatable) {
        return model.getTextureResource(animatable);
    }
}
