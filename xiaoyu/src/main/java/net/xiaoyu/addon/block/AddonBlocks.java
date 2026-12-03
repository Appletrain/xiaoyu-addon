package net.xiaoyu.addon.block;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.xiaoyu.addon.XiaoyuAddon;

/** 新方块的注册入口（酒狐五子棋棋盘）。 */
public final class AddonBlocks {

    /** 棋盘方块（无掉落、无物品形态：只由酒狐的 G 技能放置）。 */
    public static Block JIUHU_GOMOKU;

    public static BlockEntityType<JiuhuGomokuBlockEntity> JIUHU_GOMOKU_BE;

    private AddonBlocks() {
    }

    public static void register() {
        JIUHU_GOMOKU = Registry.register(
                BuiltInRegistries.BLOCK,
                XiaoyuAddon.id("jiuhu_gomoku"),
                new JiuhuGomokuBlock(BlockBehaviour.Properties.of()
                        .strength(1.0F)
                        .sound(SoundType.WOOD)
                        .noOcclusion()));

        JIUHU_GOMOKU_BE = Registry.register(
                BuiltInRegistries.BLOCK_ENTITY_TYPE,
                XiaoyuAddon.id("jiuhu_gomoku"),
                BlockEntityType.Builder.of(JiuhuGomokuBlockEntity::new, JIUHU_GOMOKU).build(null));
    }
}
