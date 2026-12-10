package net.xiaoyu.addon.role.state;

import io.wifi.starrailexpress.api.data.RoleDataContext;
import io.wifi.starrailexpress.api.impl.SimpleRoleData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

import net.xiaoyu.addon.role.action.JiuhuVoice;
/**
 * 酒狐（{@code xiaoyu:jiuhu}）的角色数据 —— 设计见 {@code docs/jiuhu-design.md} §3。
 *
 * <h2>为什么状态挂在玩家身上</h2>
 * 用户定案（m00798 F1）：一局里可以同时存在**多个**酒狐（吃蛋糕变成的也是独立个体），
 * 每个酒狐各有各的主人、好感、墓碑。所以主人/好感不能放在"角色单例"上，只能随玩家走 ——
 * 这也是 {@link SimpleRoleData} 的设计用途（每人一份 NBT，服务端权威、按需同步）。
 *
 * <p>所有字段**只在服务端写**；客户端读同步过来的副本用来画面板与 HUD。
 */
public class JiuhuRoleData extends SimpleRoleData {

    /** 好感度上限（Lv5 = 主人喂满 5 次）。 */
    public static final int MAX_FAVORABILITY = 5;

    /** 主人（{@code null} = 还没选）。 */
    private UUID master;
    /** 好感度 0..5。0 = 被喂过、但还没选主人。 */
    private int favorability;
    /**
     * 喂过我的人（E 面板的候选列表）。
     *
     * <p>用 {@link LinkedHashSet} 是为了「先喂的排前面」——面板顺序稳定，不会每次打开乱跳。
     */
    private final Set<UUID> fedBy = new LinkedHashSet<>();
    /** Lv5 的蛋糕是否已经发过（防重复发放）。 */
    private boolean cakeGranted;
    /**
     * 变声等级：0 = 关，1..5 = 氦气效果的 amplifier+1（倍率 1.3 + (level-1)*0.25）。
     *
     * <p>为什么放在玩家数据里而不是全局静态：一局可以有多个酒狐，各自的变声档位互不影响。
     */
    private int voiceLevel = 2;
    /**
     * 是否已经拿到变声器（设计：酒狐赢棋才解锁）。
     *
     * <p>没解锁时连默认档位也不挂效果——不然「赢了才有」就没意义了。
     */
    private boolean voiceUnlocked;
    /** 我的墓碑实体 UUID（{@code null} = 没有墓碑）。 */
    private UUID tombstone;
    /**
     * 本局是否已经被主人复活过（2026-12-10 用户定案：一局只能被复活一次）。
     *
     * <p>为什么记在角色数据里而不是墓碑实体上：墓碑在复活成功时就被 {@code discard}，
     * 第二次死亡要重新生成墓碑，需要一个活到对局结束的标记来判断「还能不能给墓碑」。
     * 换主人**不重置**——同一只酒狐一局只给一次机会，否则「换主人 = 白嫖第二次」。
     */
    private boolean revived;
    /**
     * 开局初始化（清背包/清金币/播登场台词）是否已经做过。
     *
     * <p>为什么要有这个标记：`ModdedRoleAssigned` 在某些管线里会对同一个玩家触发多次
     * （换职业、重开一局），没有幂等标记就会把玩家包里的东西反复清掉。
     */
    private boolean initialized;
    /** 上一条台词 id（同场景随机时避免连续重复，见设计 §9.2）。 */
    private String lastLineKey = "";

    // ---------- 五子棋（§7） ----------
    /** 我放下的棋盘在哪个维度（空串 = 没放）。 */
    private String boardDim = "";
    private int boardX;
    private int boardY;
    private int boardZ;
    /** 放置/收回共用的 10 秒冷却（存 gameTime 到期时刻）。 */
    private long boardCdUntil;
    /** 胜利后的 3 分钟冷却（存 gameTime 到期时刻）。 */
    private long winCdUntil;

    public JiuhuRoleData(RoleDataContext context) {
        super(context);
    }

    // ---------- 主人 ----------

    public UUID getMaster() {
        return master;
    }

    public void setMaster(UUID master) {
        this.master = master;
    }

    public boolean hasMaster() {
        return master != null;
    }

    // ---------- 好感度 ----------

    public int getFavorability() {
        return favorability;
    }

    public void setFavorability(int value) {
        this.favorability = Math.max(0, Math.min(MAX_FAVORABILITY, value));
    }

    /** 好感 +1（封顶 5），返回是否真的升了。 */
    public boolean addFavorability() {
        if (favorability >= MAX_FAVORABILITY) {
            return false;
        }
        favorability++;
        return true;
    }

    /** 好感 −1，**最低 Lv1**（主人喂错不会把主人掉没，见设计 §4.3）。 */
    public boolean reduceFavorability() {
        if (favorability <= 1) {
            return false;
        }
        favorability--;
        return true;
    }

    // ---------- 喂食者 ----------

    public Set<UUID> getFedBy() {
        return fedBy;
    }

    /** 记一个喂食者；返回是否是**新**的（用于"第一次被喂"的提示）。 */
    public boolean addFedBy(UUID feeder) {
        return fedBy.add(feeder);
    }

    public boolean isFedBy(UUID feeder) {
        return fedBy.contains(feeder);
    }

    // ---------- 杂项 ----------

    public boolean isCakeGranted() {
        return cakeGranted;
    }

    public void setCakeGranted(boolean value) {
        this.cakeGranted = value;
    }

    public int getVoiceLevel() {
        return voiceLevel;
    }

    /** 0 = 关；1..5 = 档位。越界自动夹紧，免得命令把效果引到 5 级以上。 */
    public boolean isVoiceUnlocked() {
        return voiceUnlocked;
    }

    public void setVoiceUnlocked(boolean value) {
        this.voiceUnlocked = value;
    }

    public void setVoiceLevel(int value) {
        this.voiceLevel = Math.max(0, Math.min(JiuhuVoice.MAX_LEVEL, value));
    }

    public UUID getTombstone() {
        return tombstone;
    }

    public void setTombstone(UUID value) {
        this.tombstone = value;
    }

    /** 本局是否已经被复活过（一局一次，见字段注释）。 */
    public boolean isRevived() {
        return revived;
    }

    public void setRevived(boolean value) {
        this.revived = value;
    }

    public boolean isInitialized() {
        return initialized;
    }

    public void setInitialized(boolean value) {
        this.initialized = value;
    }

    public String getLastLineKey() {
        return lastLineKey;
    }

    public void setLastLineKey(String value) {
        this.lastLineKey = value == null ? "" : value;
    }

    /** 对局结束/换职业时的清扫。 */
    public void resetForNewRound() {
        master = null;
        favorability = 0;
        fedBy.clear();
        cakeGranted = false;
        voiceLevel = 2;
        voiceUnlocked = false;
        tombstone = null;
        initialized = false;
        lastLineKey = "";
        revived = false;
        clearBoard();
        boardCdUntil = 0L;
        winCdUntil = 0L;
    }

    // ---------- 五子棋 ----------

    public boolean isBoardPlaced() {
        return boardDim != null && !boardDim.isEmpty();
    }

    public String getBoardDim() {
        return boardDim;
    }

    public int getBoardX() {
        return boardX;
    }

    public int getBoardY() {
        return boardY;
    }

    public int getBoardZ() {
        return boardZ;
    }

    public void setBoard(String dimensionId, int x, int y, int z) {
        this.boardDim = dimensionId == null ? "" : dimensionId;
        this.boardX = x;
        this.boardY = y;
        this.boardZ = z;
    }

    public void clearBoard() {
        this.boardDim = "";
        this.boardX = 0;
        this.boardY = 0;
        this.boardZ = 0;
    }

    public long getBoardCooldownUntil() {
        return boardCdUntil;
    }

    public void setBoardCooldownUntil(long value) {
        this.boardCdUntil = value;
    }

    public long getWinCooldownUntil() {
        return winCdUntil;
    }

    public void setWinCooldownUntil(long value) {
        this.winCdUntil = value;
    }

    // ---------- 同步 ----------

    @Override
    public void writeToSyncNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        if (master != null) {
            tag.putUUID("JhMaster", master);
        }
        tag.putInt("JhFavor", favorability);
        tag.putBoolean("JhCake", cakeGranted);
        tag.putInt("JhVoice", voiceLevel);
        tag.putBoolean("JhVoiceOn", voiceUnlocked);
        tag.putBoolean("JhInit", initialized);
        tag.putString("JhLast", lastLineKey);
        if (tombstone != null) {
            tag.putUUID("JhTomb", tombstone);
        }
        tag.putBoolean("JhRevived", revived);
        ListTag fed = new ListTag();
        for (UUID id : fedBy) {
            fed.add(NbtUtils.createUUID(id));
        }
        tag.put("JhFed", fed);
        if (isBoardPlaced()) {
            tag.putString("JhBoardDim", boardDim);
            tag.putInt("JhBoardX", boardX);
            tag.putInt("JhBoardY", boardY);
            tag.putInt("JhBoardZ", boardZ);
        }
        tag.putLong("JhBoardCd", boardCdUntil);
        tag.putLong("JhWinCd", winCdUntil);
    }

    @Override
    public void readFromSyncNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        this.master = tag.contains("JhMaster") ? tag.getUUID("JhMaster") : null;
        this.favorability = tag.getInt("JhFavor");
        this.cakeGranted = tag.getBoolean("JhCake");
        this.voiceLevel = tag.contains("JhVoice") ? tag.getInt("JhVoice") : 2;
        this.voiceUnlocked = tag.getBoolean("JhVoiceOn");
        this.initialized = tag.getBoolean("JhInit");
        this.lastLineKey = tag.getString("JhLast");
        this.tombstone = tag.contains("JhTomb") ? tag.getUUID("JhTomb") : null;
        this.revived = tag.getBoolean("JhRevived");
        this.fedBy.clear();
        ListTag fed = tag.getList("JhFed", Tag.TAG_INT_ARRAY);
        for (int i = 0; i < fed.size(); i++) {
            try {
                this.fedBy.add(NbtUtils.loadUUID(fed.get(i)));
            } catch (RuntimeException ignored) {
                // 单个损坏的 UUID 不该让整份数据读不出来
            }
        }
        if (tag.contains("JhBoardDim")) {
            setBoard(tag.getString("JhBoardDim"),
                    tag.getInt("JhBoardX"), tag.getInt("JhBoardY"), tag.getInt("JhBoardZ"));
        } else {
            clearBoard();
        }
        this.boardCdUntil = tag.getLong("JhBoardCd");
        this.winCdUntil = tag.getLong("JhWinCd");
    }
}
