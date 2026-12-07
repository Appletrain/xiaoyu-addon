package net.xiaoyu.addon.client;

import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.entity.JiuhuFoxEntity;
import software.bernie.geckolib.animation.AnimationState;
import software.bernie.geckolib.model.GeoModel;

/**
 * winefox 模型（车万女仆自定义包 {@code geckolib:winefox}，作者 tartaric_acid，CC BY-NC-SA 4.0）。
 *
 * <p>资源放在我们自己的命名空间下（{@code assets/xiaoyu/geo|animations|textures}），
 * 因为整合包里没装车万女仆本体，不能引用它的资源路径。
 *
 * <p>⚠️ 路径必须写到扩展名：GeckoLib 4 是直接拿这个 {@link ResourceLocation} 去
 * {@code ResourceManager} 里找文件的，不会替你补 {@code .geo.json}。
 */
public class JiuhuFoxModel extends GeoModel<JiuhuFoxEntity> {

    private static final ResourceLocation MODEL =
            ResourceLocation.fromNamespaceAndPath("xiaoyu", "geo/jiuhu_fox.geo.json");
    private static final ResourceLocation ANIMATION =
            ResourceLocation.fromNamespaceAndPath("xiaoyu", "animations/jiuhu_fox.animation.json");
    private static final ResourceLocation TEXTURE =
            ResourceLocation.fromNamespaceAndPath("xiaoyu", "textures/entity/jiuhu/jiuhu_fox.png");

    private static final double MID_THROTTLE_DIST_SQR = 16.0D * 16.0D;
    private static final double FAR_THROTTLE_DIST_SQR = 32.0D * 32.0D;

    @Override
    public ResourceLocation getModelResource(JiuhuFoxEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(JiuhuFoxEntity animatable) {
        return TEXTURE;
    }

    @Override
    public ResourceLocation getAnimationResource(JiuhuFoxEntity animatable) {
        return ANIMATION;
    }

    @Override
    public void handleAnimations(JiuhuFoxEntity animatable, long instanceId,
            AnimationState<JiuhuFoxEntity> animationState, float partialTick) {
        float effectivePartialTick = partialTick;
        double distSqr = animatable.getCameraDistanceSqr();
        if (distSqr > FAR_THROTTLE_DIST_SQR) {
            effectivePartialTick = 0.0F;
        } else if (distSqr > MID_THROTTLE_DIST_SQR) {
            effectivePartialTick = Math.round(partialTick * 2.0F) * 0.5F;
        }
        super.handleAnimations(animatable, instanceId, animationState, effectivePartialTick);
    }
}
