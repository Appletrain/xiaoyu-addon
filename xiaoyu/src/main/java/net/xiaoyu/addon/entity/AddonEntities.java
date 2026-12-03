package net.xiaoyu.addon.entity;

import net.fabricmc.fabric.api.object.builder.v1.entity.FabricDefaultAttributeRegistry;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.xiaoyu.addon.XiaoyuAddon;

/**
 * 附属模组的实体类型注册。
 *
 * 注册写法对齐源 Mod（{@code org.agmas.noellesroles.init.ModEntities}，1.21.1 + 官方映射）：
 * <pre>
 * Registry.register(BuiltInRegistries.ENTITY_TYPE, id,
 *     FabricEntityTypeBuilder.&lt;T&gt;create(MobCategory.MISC, T::new)
 *         .dimensions(EntityDimensions.fixed(w, h))
 *         .trackRangeBlocks(4).trackedUpdateRate(10).build());
 * </pre>
 * 仙弓灵矢是投掷物（{@code MobCategory.MISC}），尺寸取 0.5×0.5 与原版箭一致。
 */
public final class AddonEntities {

    /** 仙弓灵矢实体：xiaoyu:xian_arrow */
    @SuppressWarnings("deprecation")   // FabricEntityTypeBuilder 在 fabric-object-builder 15.x 里已标记 @Deprecated 但仍可用（源 Mod 同款写法）
    public static final EntityType<XianArrowEntity> XIAN_ARROW = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            XiaoyuAddon.id("xian_arrow"),
            FabricEntityTypeBuilder.<XianArrowEntity>create(MobCategory.MISC, XianArrowEntity::new)
                    .dimensions(EntityDimensions.fixed(0.5F, 0.5F))
                    .trackRangeBlocks(4)
                    .trackedUpdateRate(10)
                    .build());

    /** 酒狐墓碑：xiaoyu:jiuhu_tombstone（不可动实体，见设计文档 D 段） */
    @SuppressWarnings("deprecation")
    public static final EntityType<JiuhuTombstoneEntity> JIUHU_TOMBSTONE = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            XiaoyuAddon.id("jiuhu_tombstone"),
            FabricEntityTypeBuilder.<JiuhuTombstoneEntity>create(MobCategory.MISC, JiuhuTombstoneEntity::new)
                    // 墓碑模型 0.8×1.2（车万女仆 EntityTombstone 同尺寸），碰撞箱不参与物理
                    .dimensions(EntityDimensions.fixed(0.8F, 1.2F))
                    .trackRangeBlocks(8)
                    .trackedUpdateRate(20)
                    .build());

    /**
     * 酒狐的**纯渲染**实体：xiaoyu:jiuhu_fox。
     *
     * <p>它永远不 {@code addFreshEntity}，只在客户端由 {@code JiuhuFoxRenderSupport}
     * 创建来承载 GeckoLib 动画；服务端逻辑与它无关。
     * 尺寸取玩家大小，这样影子/剔除距离与玩家一致。
     */
    @SuppressWarnings("deprecation")
    public static final EntityType<JiuhuFoxEntity> JIUHU_FOX = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            XiaoyuAddon.id("jiuhu_fox"),
            FabricEntityTypeBuilder.<JiuhuFoxEntity>create(MobCategory.MISC, JiuhuFoxEntity::new)
                    .dimensions(EntityDimensions.fixed(0.6F, 1.8F))
                    .trackRangeBlocks(10)
                    .trackedUpdateRate(20)
                    .build());

    private AddonEntities() {
    }

    /** 在主入口 onInitialize() 里调用（静态字段本身在类加载时完成注册，这里只做属性注册与日志）。 */
    public static void register() {
        // LivingEntity 构造时会去 DefaultAttributeRegistry 取这只实体的属性表，
        // 拿不到会在 AttributeMap 里空指针（1.21.1 实测：Rendering entity in world 崩溃）。
        // 我们的狐狸只是渲染载体，属性数值随便给，但注册这一步不能省。
        FabricDefaultAttributeRegistry.register(JIUHU_FOX, JiuhuFoxEntity.createFoxAttributes());
        XiaoyuAddon.LOGGER.info("[xiaoyu] 实体注册完成: {} （仙弓灵矢投掷物）/ {} （酒狐墓碑）/ {} （酒狐渲染载体）",
                XIAN_ARROW, JIUHU_TOMBSTONE, JIUHU_FOX);
    }
}
