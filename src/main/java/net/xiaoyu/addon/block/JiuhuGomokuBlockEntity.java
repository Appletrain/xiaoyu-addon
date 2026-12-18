package net.xiaoyu.addon.block;

import io.wifi.starrailexpress.contract.economy.EconomyEvents.LedgerCategory;

import com.habitrain.core.api.MatchRestStateApi;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import net.xiaoyu.addon.role.action.JiuhuGomoku;
import net.xiaoyu.addon.role.behavior.JiuhuLines;
import net.xiaoyu.addon.role.behavior.JiuhuMechanics;
import net.xiaoyu.addon.role.state.JiuhuRoleData;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;

import java.util.Arrays;
import java.util.UUID;

/**
 * 五子棋棋盘（设计 §7）。
 *
 * <h2>为什么一个方块存 15×15</h2>
 * 用户定案「单方块 + 3×3 渲染」：方块本身只占 1 格，视觉上的 3×3 桌面全部交给
 * {@code JiuhuGomokuRenderer} 画。这样放置/收回只是 {@code setBlockState}，
 * 不用管多方块的对齐与拆一半的问题。
 *
 * <p>对局状态全在方块实体里（不写进玩家数据），因为棋盘只可能存在一张：
 * 收回/被打掉 = 整局作废，符合设计 §7.4 的 7 条中断。
 */
public class JiuhuGomokuBlockEntity extends BlockEntity {

    /** 棋盘边长（15 路）。 */
    public static final int SIZE = 15;
    /** 0 = 空 / 1 = 黑（酒狐）/ 2 = 白（主人）。 */
    private final byte[] cells = new byte[SIZE * SIZE];
    /** 该谁下：1 黑 2 白。 */
    private int turn = 1;
    private UUID foxId;
    private UUID masterId;
    private UUID roundId;
    /** 0 = 进行中 / 1 = 酒狐胜 / 2 = 主人胜 / 3 = 平局。 */
    private int result;
    /** 自己拆方块时置位，避免 onRemove 再走一遍「中断」逻辑。 */
    private boolean selfRemoving;
    private int tickCounter;
    /** 结算后经过的 tick：满 {@link #AUTO_RETRIEVE_TICKS} 自动收回（用户 m02102 定）。 */
    private int resultTicks;

    /** 结算后 5 秒（100 tick）没人收回就自动收回。 */
    public static final int AUTO_RETRIEVE_TICKS = 100;

    public JiuhuGomokuBlockEntity(BlockPos pos, BlockState state) {
        super(AddonBlocks.JIUHU_GOMOKU_BE, pos, state);
    }

    // ---------- 开局 ----------

    public void start(UUID fox, UUID master) {
        Arrays.fill(cells, (byte) 0);
        turn = 1;
        foxId = fox;
        masterId = master;
        roundId = (level instanceof ServerLevel sl) ? AddonRoundCleanup.roundId(sl) : null;
        result = 0;
        resultTicks = 0;
        setChanged();
        sync();
    }

    public byte[] getCells() {
        return cells;
    }

    public int getTurn() {
        return turn;
    }

    public int getResult() {
        return result;
    }

    public UUID getFoxId() {
        return foxId;
    }

    public UUID getMasterId() {
        return masterId;
    }

    // ---------- 交互 ----------

    public InteractionResult onRightClick(Player player, BlockHitResult hit) {
        if (!(player instanceof ServerPlayer sp) || !(level instanceof ServerLevel serverLevel)) {
            return InteractionResult.PASS;
        }
        if (result != 0) {
            sp.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_over")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.SUCCESS;
        }
        if (foxId == null || masterId == null) {
            return InteractionResult.PASS;
        }
        ServerPlayer fox = serverLevel.getServer().getPlayerList().getPlayer(foxId);
        ServerPlayer master = serverLevel.getServer().getPlayerList().getPlayer(masterId);
        if (!isActiveParticipantPair(serverLevel, fox, master)) {
            abort();
            return InteractionResult.FAIL;
        }
        boolean isFox = sp.getUUID().equals(foxId);
        boolean isMaster = sp.getUUID().equals(masterId);
        if (!isFox && !isMaster) {
            sp.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_not_yours")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.SUCCESS;
        }
        if (!PlayerParticipation.isActive(sp) || MatchRestStateApi.isResting(sp)) {
            return InteractionResult.FAIL;
        }
        int want = isFox ? 1 : 2;
        if (want != turn) {
            sp.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_not_turn")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.SUCCESS;
        }

        // 命中点 → 格子：桌面从 (x-1, z-1) 到 (x+2, z+2)，内缩 0.15，每格 2.7/14。
        double lx = hit.getLocation().x - (worldPosition.getX() - 1);
        double lz = hit.getLocation().z - (worldPosition.getZ() - 1);
        if (lx < 0.05 || lx > 2.95 || lz < 0.05 || lz > 2.95) {
            return InteractionResult.PASS;
        }
        double step = 2.7 / (SIZE - 1);
        int col = (int) Math.round((lx - 0.15) / step);
        int row = (int) Math.round((lz - 0.15) / step);
        col = Math.max(0, Math.min(SIZE - 1, col));
        row = Math.max(0, Math.min(SIZE - 1, row));

        int index = row * SIZE + col;
        if (cells[index] != 0) {
            sp.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_taken")
                    .withStyle(ChatFormatting.GRAY), true);
            return InteractionResult.SUCCESS;
        }

        cells[index] = (byte) want;
        setChanged();

        if (hasFive(col, row, want)) {
            finish(want == 1 ? 1 : 2, serverLevel);
        } else if (isFull()) {
            finish(3, serverLevel);
        } else {
            turn = 3 - turn;
            sync();
        }
        return InteractionResult.SUCCESS;
    }

    /** 五连判定：从落子点向四个方向数。 */
    private boolean hasFive(int col, int row, int color) {
        int[][] dirs = {{1, 0}, {0, 1}, {1, 1}, {1, -1}};
        for (int[] d : dirs) {
            int count = 1;
            for (int sign = 1; sign >= -1; sign -= 2) {
                int c = col + d[0] * sign;
                int r = row + d[1] * sign;
                while (c >= 0 && c < SIZE && r >= 0 && r < SIZE && cells[r * SIZE + c] == color) {
                    count++;
                    c += d[0] * sign;
                    r += d[1] * sign;
                }
            }
            if (count >= 5) {
                return true;
            }
        }
        return false;
    }

    private boolean isFull() {
        for (byte cell : cells) {
            if (cell == 0) {
                return false;
            }
        }
        return true;
    }

    /** 结算：校验局号与双方当前存活/主仆身份后发奖励、播台词、记冷却。 */
    private void finish(int who, ServerLevel serverLevel) {
        ServerPlayer fox = foxId == null ? null : serverLevel.getServer().getPlayerList().getPlayer(foxId);
        ServerPlayer master = masterId == null ? null : serverLevel.getServer().getPlayerList().getPlayer(masterId);
        if (!isActiveParticipantPair(serverLevel, fox, master)) {
            abort();
            return;
        }
        result = who;
        resultTicks = 0;
        sync();

        JiuhuRoleData data = JiuhuRoles.data(fox);

        if (who == 2 && master != null) {
            // 主人赢：100 金币 + 酒狐好感 +1（设计 §7.3）
            SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(master);
            if (shop != null) {
                shop.award(100, LedgerCategory.MODIFIER_EFFECT);
                shop.sync();
            }
            master.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_master_win")
                    .withStyle(ChatFormatting.GOLD), true);
            if (fox != null && data != null && data.hasMaster()) {
                if (data.addFavorability()) {
                    data.sync();
                    if (data.getFavorability() >= JiuhuRoleData.MAX_FAVORABILITY) {
                        JiuhuLines.speak(fox, "max_level");
                        JiuhuMechanics.giveCake(fox, data);
                    }
                }
            }
        } else if (who == 1 && fox != null) {
            // 酒狐赢：拿到变声器（小鱼 m03099：和主人赢的狐耳狐尾是同一个奖励位）
            fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.gomoku_fox_win")
                    .withStyle(ChatFormatting.AQUA), true);
            if (data != null) {
                boolean firstTime = !data.isVoiceUnlocked();
                data.setVoiceUnlocked(true);
                data.sync();
                if (firstTime) {
                    fox.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.voice_unlocked")
                            .withStyle(ChatFormatting.AQUA), true);
                }
            }
        }

        if (data != null) {
            // 胜利后 3 分钟内不能开新局（中途退出不进冷却）
            data.setWinCooldownUntil(serverLevel.getGameTime() + 3L * 60L * 20L);
            data.sync();
        }
        if (fox != null) {
            JiuhuLines.speak(fox, who == 1 ? "gomoku_win" : "gomoku_lose");
        }
    }

    // ---------- tick：中断条件 ----------

    public void serverTick() {
        if (level == null || level.isClientSide || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        UUID liveRound = AddonRoundCleanup.roundId(serverLevel);
        if (liveRound == null || !liveRound.equals(roundId)) {
            removeBoard();
            return;
        }
        // 已结算：只数 5 秒，然后自动收回（用户 m02102）
        if (result != 0) {
            if (++resultTicks >= AUTO_RETRIEVE_TICKS) {
                removeBoard();
            }
            return;
        }
        if (++tickCounter % 20 != 0) {
            return;
        }
        if (foxId == null || masterId == null) {
            abort();
            return;
        }
        ServerPlayer fox = serverLevel.getServer().getPlayerList().getPlayer(foxId);
        ServerPlayer master = serverLevel.getServer().getPlayerList().getPlayer(masterId);
        if (!isActiveParticipantPair(serverLevel, fox, master)) {
            abort();
            return;
        }
        double centerX = worldPosition.getX() + 0.5;
        double centerY = worldPosition.getY() + 0.5;
        double centerZ = worldPosition.getZ() + 0.5;
        if (!isStillHere(fox, centerX, centerY, centerZ) || !isStillHere(master, centerX, centerY, centerZ)) {
            abort();
        }
    }

    private boolean isActiveParticipantPair(ServerLevel serverLevel, ServerPlayer fox, ServerPlayer master) {
        UUID liveRound = AddonRoundCleanup.roundId(serverLevel);
        if (liveRound == null || !liveRound.equals(roundId)) {
            return false;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(serverLevel);
        if (game == null || !game.isRunning()) {
            return false;
        }
        if (fox == null || master == null
                || fox.level() != serverLevel || master.level() != serverLevel
                || !PlayerParticipation.isActive(fox) || !PlayerParticipation.isActive(master)
                || MatchRestStateApi.isResting(fox) || MatchRestStateApi.isResting(master)
                || !JiuhuRoles.isJiuhu(game, fox)) {
            return false;
        }
        JiuhuRoleData data = JiuhuRoles.data(fox);
        return data != null && masterId != null && masterId.equals(data.getMaster());
    }

    private boolean isStillHere(ServerPlayer player, double x, double y, double z) {
        if (player == null || player.isSpectator() || MatchRestStateApi.isResting(player)
                || !(player.level() instanceof ServerLevel)) {
            return false;
        }
        if (player.level() != level) {
            return false;
        }
        return player.distanceToSqr(x, y, z) <= 25.0;
    }

    /** 中断：对局作废、不进冷却、方块消失。 */
    public void abort() {
        removeBoard();
    }

    /** 真正把方块拿掉（中断、结算后超时都走这里）。九格一起拆。 */
    private void removeBoard() {
        if (level == null || level.isClientSide || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        clearOwnerBoard(serverLevel);
        removeAllParts();
    }

    /** 方块被外部破坏（爆炸/活塞/人拆）：按中断处理，并把剩下八格一起拿掉。 */
    public void onBoardRemoved() {
        if (selfRemoving || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        clearOwnerBoard(serverLevel);
        removeAllParts();
    }

    /** 拆掉以本实体为中心的一圈九格（中心也是其中一格）。 */
    private void removeAllParts() {
        if (level == null || level.isClientSide) {
            return;
        }
        selfRemoving = true;
        try {
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    BlockPos part = worldPosition.offset(dx, 0, dz);
                    if (level.getBlockState(part).is(AddonBlocks.JIUHU_GOMOKU)) {
                        level.removeBlock(part, false);
                    }
                }
            }
        } finally {
            selfRemoving = false;
        }
    }

    private void clearOwnerBoard(ServerLevel serverLevel) {
        JiuhuGomoku.untrackBoard(foxId, serverLevel.dimension(), worldPosition);
        ServerPlayer fox = foxId == null ? null : serverLevel.getServer().getPlayerList().getPlayer(foxId);
        if (fox != null) {
            JiuhuRoleData data = JiuhuRoles.data(fox);
            String dimId = serverLevel.dimension().location().toString();
            if (data != null && data.isBoardPlaced()
                    && dimId.equals(data.getBoardDim())
                    && data.getBoardX() == worldPosition.getX()
                    && data.getBoardY() == worldPosition.getY()
                    && data.getBoardZ() == worldPosition.getZ()) {
                data.clearBoard();
                data.sync();
            }
        }
    }

    // ---------- 同步 / NBT ----------

    private void sync() {
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), 3);
        }
    }

    @Override
    protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.saveAdditional(tag, registries);
        tag.putByteArray("Cells", cells);
        tag.putInt("Turn", turn);
        tag.putInt("Result", result);
        if (foxId != null) {
            tag.putUUID("Fox", foxId);
        }
        if (masterId != null) {
            tag.putUUID("Master", masterId);
        }
        if (roundId != null) {
            tag.putUUID("Round", roundId);
        }
    }

    @Override
    protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
        super.loadAdditional(tag, registries);
        byte[] stored = tag.getByteArray("Cells");
        if (stored.length == cells.length) {
            System.arraycopy(stored, 0, cells, 0, cells.length);
        }
        turn = tag.getInt("Turn");
        result = tag.getInt("Result");
        foxId = tag.contains("Fox") ? tag.getUUID("Fox") : null;
        masterId = tag.contains("Master") ? tag.getUUID("Master") : null;
        roundId = tag.hasUUID("Round") ? tag.getUUID("Round") : null;
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    /** 调试/清扫用：把棋盘清空成「可开新局」。 */
    public void resetBoard() {
        Arrays.fill(cells, (byte) 0);
        turn = 1;
        result = 0;
        resultTicks = 0;
        setChanged();
        sync();
    }

    /** 清扫用：判断这个棋盘是不是某个酒狐的。 */
    public boolean belongsTo(UUID uuid) {
        return uuid != null && (uuid.equals(foxId) || uuid.equals(masterId));
    }

    /** 供渲染层判断要不要画"已结束"提示（暂未使用）。 */
    public Level levelRef() {
        return level;
    }
}
