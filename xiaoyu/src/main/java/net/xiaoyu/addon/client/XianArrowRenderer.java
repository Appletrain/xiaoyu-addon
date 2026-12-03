package net.xiaoyu.addon.client;

import net.minecraft.client.renderer.entity.ArrowRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.entity.XianArrowEntity;

/**
 * 仙弓灵矢实体的渲染器。
 *
 * 直接用原版的 {@link ArrowRenderer}（箭矢在飞行中的朝向/旋转/插地表现全部由它处理），
 * 只把贴图换成我们自己的 {@code xiaoyu:textures/entity/projectiles/xian_arrow.png}。
 * 该贴图是把**原版箭实体贴图**按长虹弓调色板重着色得到的（青晶箭头 / 深紫杆 / 赤霞箭羽），
 * 因此 UV 布局与原版完全一致，不会走形。
 *
 * 注册在 {@code XiaoyuAddonClient} 里：{@code EntityRendererRegistry.register(AddonEntities.XIAN_ARROW, XianArrowRenderer::new)}。
 */
public class XianArrowRenderer extends ArrowRenderer<XianArrowEntity> {

    /** 灵矢实体贴图 */
    public static final ResourceLocation TEXTURE =
            XiaoyuAddon.id("textures/entity/projectiles/xian_arrow.png");

    public XianArrowRenderer(EntityRendererProvider.Context context) {
        super(context);
    }

    @Override
    public ResourceLocation getTextureLocation(XianArrowEntity entity) {
        return TEXTURE;
    }
}
