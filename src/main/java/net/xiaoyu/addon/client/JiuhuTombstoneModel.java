package net.xiaoyu.addon.client;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.Level;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.entity.JiuhuTombstoneEntity;
import software.bernie.geckolib.model.GeoModel;

/**
 * 酒狐墓碑的模型（车万女仆 {@code models/bedrock/entity/tombstone.json}）。
 *
 * <p>TLM 里这块墓碑是 {@code SimpleBedrockModel} + {@code EntityTombstoneRenderer} 画的，
 * 我们换成 GeckoLib 的 {@link GeoModel} 读同一份 bedrock 1.12 几何 —— 模型文件是原样的，
 * 只是资源命名空间换到 {@code xiaoyu}（见 README 的授权说明：TLM 素材 CC BY-NC-SA 4.0）。
 *
 * <h2>为什么贴图按维度选</h2>
 * TLM 就带五套维度皮肤（overworld / nether / end / aether / twilight），我们只搬了会出现的
 * 前三套；aether 与 twilight 两个维度模组没装，缺省回主世界。
 *
 * <h2>为什么动画资源是一份空表</h2>
 * 墓碑是静态模型，但 GeckoLib 4 的 {@link GeoModel#getAnimationResource} 必须返回一个文件，
 * 所以放了一份 {@code animations/empty.animation.json}（{@code {"animations":{}}}）。
 */
public class JiuhuTombstoneModel extends GeoModel<JiuhuTombstoneEntity> {

    private static final ResourceLocation MODEL = XiaoyuAddon.id("geo/jiuhu_tombstone.geo.json");
    private static final ResourceLocation ANIMATION = XiaoyuAddon.id("animations/empty.animation.json");
    private static final ResourceLocation TEXTURE_OVERWORLD = XiaoyuAddon.id("textures/entity/jiuhu/tombstone_overworld.png");
    private static final ResourceLocation TEXTURE_NETHER = XiaoyuAddon.id("textures/entity/jiuhu/tombstone_the_nether.png");
    private static final ResourceLocation TEXTURE_END = XiaoyuAddon.id("textures/entity/jiuhu/tombstone_the_end.png");

    @Override
    public ResourceLocation getModelResource(JiuhuTombstoneEntity animatable) {
        return MODEL;
    }

    @Override
    public ResourceLocation getTextureResource(JiuhuTombstoneEntity animatable) {
        if (animatable != null && animatable.level() != null) {
            ResourceLocation dimension = animatable.level().dimension().location();
            if (dimension.equals(Level.NETHER.location())) {
                return TEXTURE_NETHER;
            }
            if (dimension.equals(Level.END.location())) {
                return TEXTURE_END;
            }
        }
        return TEXTURE_OVERWORLD;
    }

    @Override
    public ResourceLocation getAnimationResource(JiuhuTombstoneEntity animatable) {
        return ANIMATION;
    }
}
