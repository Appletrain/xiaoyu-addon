package net.xiaoyu.addon.role.action;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import com.habitrain.core.api.MatchRestStateApi;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.xiaoyu.addon.block.AddonBlocks;
import net.xiaoyu.addon.block.JiuhuGomokuBlock;
import net.xiaoyu.addon.block.JiuhuGomokuBlockEntity;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import net.xiaoyu.addon.role.behavior.JiuhuLines;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;
import net.xiaoyu.addon.role.state.JiuhuRoleData;
/**
 * 五子棋的放置/收回（设计 §7.2）。
 *
 * <p>棋牌是**技能不是物品**：酒狐按 G 对着空地放，再按 G 同维度不限距离收回。
 * 两个动作共用 10 秒冷却；赢过一局后另外有 3 分钟「不能开新局」的冷却 ——
 * 后者存在 {@link JiuhuRoleData#getWinCooldownUntil()}，因为中途退出（中断）不该进冷却。
 */
public final class JiuhuGomoku {

    /** 放置/收回共用冷却：10 秒（20 tick/秒）。 */
    public static final long PLACE_COOLDOWN_TICKS = 200L;
    /** 胜利后的开新局冷却：3 分钟。 */
    public static final long WIN_COOLDOWN_TICKS = 3L * 60L * 20L;
    /** 放置距离（格）。 */
    public static final double PLACE_RANGE = 5.0D;
    /** 棋牌要到 3 级好感才解锁（小鱼 m03099）。 */
    public static final int REQUIRE_FAVORABILITY = 3;

    /** 已放置棋盘的维度/坐标索引，便于断线或清场时即使酒狐离线也能拆除。 */
    private static final Map<UUID, GlobalPos> ACTIVE_BOARDS = new ConcurrentHashMap<>();

    private JiuhuGomoku() {
    }

    /** G 技能入口：有棋盘就收回，没有就放置。 */
    public static boolean toggle(ServerPlayer fox) {
        if (fox == null || !PlayerParticipation.isActive(fox) || MatchRestStateApi.isResting(fox)
                || !JiuhuRoles.isJiuhu(fox)) {
            return false;
        }
        JiuhuRoleData data = JiuhuRoles.data(fox);
        if (data == null) {
            return false;
        }
        if (data.isBoardPlaced()) {
            return retrieve(fox, data);
        }
        return place(fox, data);
    }

    private static boolean retrieve(ServerPlayer fox, JiuhuRoleData data) {
        long now = fox.level().getGameTime();
        if (now < data.getBoardCooldownUntil()) {
            fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_cd",
                    secondsLeft(data.getBoardCooldownUntil() - now)).withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        ServerLevel level = resolve(fox.getServer(), data.getBoardDim());
        if (level != null) {
            BlockPos pos = new BlockPos(data.getBoardX(), data.getBoardY(), data.getBoardZ());
            if (level.getBlockEntity(pos) instanceof JiuhuGomokuBlockEntity board) {
                // abort 会自己清 data.board 并把方块删掉（对局中断、不进冷却）
                board.abort();
            }
        }
        data.clearBoard();
        data.setBoardCooldownUntil(now + PLACE_COOLDOWN_TICKS);
        data.sync();
        return true;
    }

    private static boolean place(ServerPlayer fox, JiuhuRoleData data) {
        long now = fox.level().getGameTime();
        if (!data.hasMaster()) {
            fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_no_master")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        // 棋牌是 3 级好感才拿到的（小鱼 m03099）：好感不够连棋盘都放不出来。
        if (data.getFavorability() < REQUIRE_FAVORABILITY) {
            fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_locked",
                    Component.literal(String.valueOf(REQUIRE_FAVORABILITY))).withStyle(ChatFormatting.GRAY),
                    true);
            return false;
        }
        if (now < data.getWinCooldownUntil()) {
            fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_win_cd",
                    secondsLeft(data.getWinCooldownUntil() - now)).withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        if (now < data.getBoardCooldownUntil()) {
            fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_cd",
                    secondsLeft(data.getBoardCooldownUntil() - now)).withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        if (!(fox.level() instanceof ServerLevel level) || !GameUtils.isGameRunning(level)
                || AddonRoundCleanup.roundId(level) == null) {
            return false;
        }

        HitResult picked = fox.pick(PLACE_RANGE, 1.0F, false);
        if (!(picked instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) {
            fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_no_ground")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }

        BlockPos target = hit.getBlockPos().relative(hit.getDirection());
        if (!level.getBlockState(target).canBeReplaced() || !level.getBlockState(target.below()).isSolid()) {
            fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_no_ground")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        // 3×3 占位检查：桌面会铺满周围一圈，别把方块塞进墙里
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (!level.getBlockState(target.offset(dx, 0, dz)).canBeReplaced()) {
                    fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_blocked")
                            .withStyle(ChatFormatting.GRAY), true);
                    return false;
                }
            }
        }

        // 九格全铺：中心放方块实体，外圈八格只是「可点击的桌面」（2026-12-06 改成真 3×3）
        boolean placed = true;
        for (int dx = -1; dx <= 1 && placed; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                BlockPos part = target.offset(dx, 0, dz);
                BlockState state = AddonBlocks.JIUHU_GOMOKU.defaultBlockState()
                        .setValue(JiuhuGomokuBlock.PART, JiuhuGomokuBlock.partOf(dx, dz));
                if (!level.setBlockAndUpdate(part, state)) {
                    placed = false;
                    break;
                }
            }
        }
        if (!placed || !(level.getBlockEntity(target) instanceof JiuhuGomokuBlockEntity board)) {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos part = target.offset(dx, 0, dz);
                    if (level.getBlockState(part).is(AddonBlocks.JIUHU_GOMOKU)) {
                        level.removeBlock(part, false);
                    }
                }
            }
            fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_blocked")
                    .withStyle(ChatFormatting.GRAY), true);
            return false;
        }
        board.start(fox.getUUID(), data.getMaster());
        ACTIVE_BOARDS.put(fox.getUUID(), GlobalPos.of(level.dimension(), target.immutable()));
        data.setBoard(level.dimension().location().toString(),
                target.getX(), target.getY(), target.getZ());
        data.setBoardCooldownUntil(now + PLACE_COOLDOWN_TICKS);
        data.sync();
        JiuhuLines.speak(fox, "gomoku_start");
        return true;
    }

    /** 棋盘被销毁/收回时移除追踪表条目。 */
    public static void untrackBoard(UUID foxId, ResourceKey<Level> dimension, BlockPos pos) {
        if (foxId == null || dimension == null || pos == null) {
            return;
        }
        ACTIVE_BOARDS.computeIfPresent(foxId, (id, existing) ->
                existing.dimension().equals(dimension) && existing.pos().equals(pos) ? null : existing);
    }

    /** 对局结束/离席清扫：把某个酒狐的棋盘拆掉（不写冷却）。 */
    public static void clearBoard(ServerPlayer fox) {
        if (fox == null) {
            return;
        }
        GlobalPos tracked = ACTIVE_BOARDS.remove(fox.getUUID());
        if (tracked != null && fox.getServer() != null) {
            ServerLevel trackedLevel = fox.getServer().getLevel(tracked.dimension());
            if (trackedLevel != null && trackedLevel.getBlockEntity(tracked.pos()) instanceof JiuhuGomokuBlockEntity board) {
                board.abort();
            }
        }
        JiuhuRoleData data = JiuhuRoles.data(fox);
        if (data == null || !data.isBoardPlaced()) {
            return;
        }
        ServerLevel level = resolve(fox.getServer(), data.getBoardDim());
        if (level != null) {
            BlockPos pos = new BlockPos(data.getBoardX(), data.getBoardY(), data.getBoardZ());
            if (level.getBlockEntity(pos) instanceof JiuhuGomokuBlockEntity board) {
                board.abort();
            }
        }
        data.clearBoard();
        data.sync();
    }

    /** 回合结束：清除追踪表中的全部棋盘（含离线酒狐）与所有在线酒狐棋盘。 */
    public static void clearAll(MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (Map.Entry<UUID, GlobalPos> entry : java.util.List.copyOf(ACTIVE_BOARDS.entrySet())) {
            ACTIVE_BOARDS.remove(entry.getKey());
            GlobalPos gp = entry.getValue();
            ServerLevel level = server.getLevel(gp.dimension());
            if (level != null && level.getBlockEntity(gp.pos()) instanceof JiuhuGomokuBlockEntity board) {
                board.abort();
            }
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            clearBoard(player);
        }
        ACTIVE_BOARDS.clear();
    }

    private static ServerLevel resolve(MinecraftServer server, String dimensionId) {
        if (server == null || dimensionId == null || dimensionId.isEmpty()) {
            return null;
        }
        ResourceLocation parsed = ResourceLocation.tryParse(dimensionId);
        if (parsed == null) {
            return null;
        }
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, parsed);
        return server.getLevel(key);
    }

    private static int secondsLeft(long ticks) {
        return (int) Math.max(1L, (ticks + 19L) / 20L);
    }
}
