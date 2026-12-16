package net.xiaoyu.addon.role.state;

import io.wifi.starrailexpress.api.data.RoleDataContext;
import io.wifi.starrailexpress.api.impl.SimpleRoleData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

import java.util.UUID;

/**
 * 游魂（{@code xiaoyu:youhun}）的角色数据 —— 2026-10-21 用户定案：
 * **把游魂做成一个真实角色**，太渊满足条件时通过 {@code game.setRoles(...)} 切过来。
 *
 * <h2>状态机</h2>
 * <pre>
 * WRAITH(25s) ──到期──&gt; 阵亡
 *    │ 右键活人 / 尸体
 *    v
 * HOLD(30s) ──对视 10s / 蹲守 10s / 宿主消失──&gt; 阵亡
 *    └── 30s 无打断 ──&gt; 夺舍成功（变原版杀手）
 * </pre>
 *
 * <p>游魂**不可随机生成**（刷新数 0、不可被随机抽到），只能由太渊转化而来。
 */
public class YouhunRoleData extends SimpleRoleData {

    /** 状态。 */
    public enum State {
        /** 刚变成游魂：25 秒倒计时，期间可右键附身。 */
        WRAITH,
        /** 附身中（活人 30 秒 / 尸体 30 秒，可被打断）。 */
        HOLD
    }

    /**
     * 游魂存在时间 = **25 秒**。
     *
     * <p>2026-10-24 用户改定：15 秒太短（附身被驱散后几乎没时间找下一个宿主），
     * 延长到 25 秒。附身期间仍然冻结倒计时，换目标不会白送时间。
     */
    public static final int WRAITH_TICKS = 25 * 20;

    /** 附身持续时间 = 30 秒。 */
    public static final int HOLD_TICKS = 30 * 20;

    /** 对视打断所需 = 10 秒。 */
    public static final int EYE_CONTACT_TICKS = 10 * 20;

    /** 尸体蹲守打断所需 = 10 秒。 */
    public static final int CROUCH_WATCH_TICKS = 10 * 20;

    /** 对视距离（格）。 */
    public static final double EYE_RADIUS = TaiyuanRoleData.EYE_RADIUS;

    /** 对视点积阈值。 */
    public static final double EYE_DOT = TaiyuanRoleData.EYE_DOT;

    /** 蹲守距离（格）。 */
    public static final double CROUCH_RADIUS = TaiyuanRoleData.CROUCH_RADIUS;

    private State state = State.WRAITH;
    /** 剩余的「游魂存活时间」（25 秒）。**附身期间冻结**，宿主阵亡后继续读。 */
    private int ticks = WRAITH_TICKS;
    /** 剩余的「附身时间」（30 秒）。 */
    private int holdTicks;
    private UUID host;
    private boolean hostCorpse;
    private int eyeTicks;
    private int crouchTicks;
    /** 造成游魂的那次**巫毒伤害来源**（25 秒到期时用它作为击杀者）。 */
    private UUID voodooSource;

    public YouhunRoleData(RoleDataContext context) {
        super(context);
    }

    public State getState() {
        return state;
    }

    /**
     * 切换状态。
     *
     * @param ticks HOLD 时是"附身剩余 30 秒"；WRAITH 时是"存活剩余 25 秒"
     */
    public void setState(State next, int ticks) {
        this.state = next == null ? State.WRAITH : next;
        if (this.state == State.HOLD) {
            this.holdTicks = ticks;
        } else {
            this.ticks = ticks;
        }
        if (this.state != State.HOLD) {
            this.host = null;
            this.hostCorpse = false;
            this.eyeTicks = 0;
            this.crouchTicks = 0;
        }
    }

    /** 附身剩余时间（仅 HOLD 有意义）。 */
    public int getHoldTicks() {
        return holdTicks;
    }

    public void setHoldTicks(int value) {
        this.holdTicks = value;
    }

    public int getTicks() {
        return ticks;
    }

    public void setTicks(int ticks) {
        this.ticks = ticks;
    }

    public UUID getHost() {
        return host;
    }

    public boolean isHostCorpse() {
        return hostCorpse;
    }

    public void setHost(UUID host, boolean corpse) {
        this.host = host;
        this.hostCorpse = corpse;
    }

    public int getEyeTicks() {
        return eyeTicks;
    }

    public void setEyeTicks(int value) {
        this.eyeTicks = value;
    }

    /** 致死来源（巫毒）。 */
    public UUID getVoodooSource() {
        return voodooSource;
    }

    public void setVoodooSource(UUID id) {
        this.voodooSource = id;
    }

    public int getCrouchTicks() {
        return crouchTicks;
    }

    public void setCrouchTicks(int value) {
        this.crouchTicks = value;
    }

    /**
     * 每 tick 推进；返回是否有变化（决定是否 sync）。
     *
     * <p>⚠️ 用户 2026-10-21 定案：**附身期间"25 秒死亡"暂停**，
     * 所以 HOLD 状态只推 `holdTicks`，`ticks`（存活时间）**冻结**。
     */
    public boolean tick() {
        if (state == State.HOLD) {
            if (holdTicks > 0) {
                holdTicks--;
                return true;
            }
            return false;
        }
        if (ticks > 0) {
            ticks--;
            return true;
        }
        return false;
    }

    // ---------- 同步 ----------

    @Override
    public void writeToSyncNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        tag.putString("YhState", state.name());
        tag.putInt("YhTicks", ticks);
        tag.putInt("YhHold", holdTicks);
        tag.putBoolean("YhCorpse", hostCorpse);
        tag.putInt("YhEye", eyeTicks);
        tag.putInt("YhCrouch", crouchTicks);
        if (host != null) {
            tag.putUUID("YhHost", host);
        }
        if (voodooSource != null) {
            tag.putUUID("YhSrc", voodooSource);
        }
    }

    @Override
    public void readFromSyncNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        try {
            this.state = State.valueOf(tag.getString("YhState"));
        } catch (IllegalArgumentException e) {
            this.state = State.WRAITH;
        }
        this.ticks = tag.getInt("YhTicks");
        this.holdTicks = tag.getInt("YhHold");
        this.hostCorpse = tag.getBoolean("YhCorpse");
        this.eyeTicks = tag.getInt("YhEye");
        this.crouchTicks = tag.getInt("YhCrouch");
        this.host = tag.contains("YhHost") ? tag.getUUID("YhHost") : null;
        this.voodooSource = tag.contains("YhSrc") ? tag.getUUID("YhSrc") : null;
    }
}
