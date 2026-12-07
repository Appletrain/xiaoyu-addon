package net.xiaoyu.addon.client;

import java.util.List;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * 长虹弓模型的外包一层：**所有绘制行为原样委托**，只把 {@link #getTransforms()} 换成
 * {@link XiaoyuBowAdjust} 现场算出的"带偏移"变换。
 *
 * <p>为什么这样做：MC 1.21.1 渲染手持物品时，一/三人称的姿势都取自
 * {@code model.getTransforms().getTransform(ItemDisplayContext)}，因此**只要覆盖这个方法**，
 * 就能让作者在游戏里用命令实时改手持位置/角度/缩放，且**不需要重载资源、不需要重启**（每帧都会重新读取）。
 *
 * <p>注意：1.21.1 的 {@code BakedModel} 有 8 个抽象方法、且没有可直接继承的 {@code ForwardingBakedModel}，
 * 所以这里逐个委托（{@code getOverrides()} 尤其重要——拉弓状态就是靠它派发的）。
 */
@Environment(EnvType.CLIENT)
public final class XiaoyuBowModel implements BakedModel {

    private final BakedModel delegate;

    public XiaoyuBowModel(BakedModel delegate) {
        this.delegate = delegate;
    }

    @Override
    public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction direction, RandomSource random) {
        return this.delegate.getQuads(state, direction, random);
    }

    @Override
    public boolean useAmbientOcclusion() {
        return this.delegate.useAmbientOcclusion();
    }

    @Override
    public boolean isGui3d() {
        return this.delegate.isGui3d();
    }

    @Override
    public boolean usesBlockLight() {
        return this.delegate.usesBlockLight();
    }

    @Override
    public boolean isCustomRenderer() {
        return this.delegate.isCustomRenderer();
    }

    @Override
    public TextureAtlasSprite getParticleIcon() {
        return this.delegate.getParticleIcon();
    }

    @Override
    public ItemOverrides getOverrides() {
        return this.delegate.getOverrides();
    }

    /** 唯一被改写的方法：返回叠加了作者实时偏移的变换表。 */
    @Override
    public ItemTransforms getTransforms() {
        return XiaoyuBowAdjust.adjustTransforms(this.delegate.getTransforms());
    }
}
