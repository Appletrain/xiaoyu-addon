package net.xiaoyu.addon.block;

import com.mojang.serialization.MapCodec;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * 五子棋棋盘方块（设计 §7.1，2026-12-06 改成真 3×3 九方块）。
 *
 * <p>以前只放一个方块、靠 3×3 的 {@link VoxelShape} 撑视觉，结果射线打到外圈八格时
 * 那八格是空气，{@code useWithoutItem} 根本不会触发——表现就是「只有中间一格能下」。
 * 现在九个格子都是真方块，用 {@link #PART} 标记各自的位置，方块实体只在中心（PART=4），
 * 外圈点下来由方块自己转交给中心。
 *
 * <p>视觉仍由 {@code JiuhuGomokuRenderer} 在中心实体上画整张 3×3 桌面，所以九个方块
 * 都是 {@link RenderShape#INVISIBLE}。
 */
public class JiuhuGomokuBlock extends BaseEntityBlock {

    public static final MapCodec<JiuhuGomokuBlock> CODEC = simpleCodec(JiuhuGomokuBlock::new);

    /** 0..8，行优先：0=左上(dx=-1,dz=-1)，4=中心，8=右下。 */
    public static final IntegerProperty PART = IntegerProperty.create("part", 0, 8);

    /** 棋盘只在中心格持有方块实体。 */
    public static final int CENTER_PART = 4;

    /** 每格自己的薄板形状（1×1×0.15），九块拼起来就是 3×3。 */
    private static final VoxelShape SHAPE = Shapes.box(0.0, 0.0, 0.0, 1.0, 0.15, 1.0);

    public JiuhuGomokuBlock(Properties properties) {
        super(properties.noOcclusion());
        registerDefaultState(defaultBlockState().setValue(PART, CENTER_PART));
    }

    @Override
    protected MapCodec<? extends BaseEntityBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(PART);
    }

    @Override
    public RenderShape getRenderShape(BlockState state) {
        return RenderShape.INVISIBLE;
    }

    @Override
    public VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return state.getValue(PART) == CENTER_PART ? new JiuhuGomokuBlockEntity(pos, state) : null;
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide) {
            return null;
        }
        return (lvl, pos, st, be) -> {
            if (be instanceof JiuhuGomokuBlockEntity board) {
                board.serverTick();
            }
        };
    }

    @Override
    public InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide) {
            return InteractionResult.SUCCESS;
        }
        BlockPos center = centerOf(pos, state);
        if (level.getBlockEntity(center) instanceof JiuhuGomokuBlockEntity board) {
            // 命中点用的是世界坐标，所以外圈八格点进来也能算出正确的格子
            return board.onRightClick(player, hit);
        }
        return InteractionResult.PASS;
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!state.is(newState.getBlock()) && level instanceof ServerLevel serverLevel) {
            BlockPos center = centerOf(pos, state);
            if (level.getBlockEntity(center) instanceof JiuhuGomokuBlockEntity board) {
                // 不能在 onRemove 里直接递归拆方块，推迟到下一 tick，交给方块实体统一清九格
                serverLevel.getServer().execute(board::onBoardRemoved);
            }
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    /** 由任意一格反推中心格。 */
    public static BlockPos centerOf(BlockPos pos, BlockState state) {
        int part = state.getValue(PART);
        int dx = part % 3 - 1;
        int dz = part / 3 - 1;
        return pos.offset(-dx, 0, -dz);
    }

    /** 由中心格 + 行列偏移得到 PART 值。 */
    public static int partOf(int dx, int dz) {
        return (dz + 1) * 3 + (dx + 1);
    }
}
