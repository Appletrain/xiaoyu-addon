package net.xiaoyu.addon.role.state;

import io.wifi.starrailexpress.api.data.RoleDataContext;
import io.wifi.starrailexpress.api.impl.SimpleRoleData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 太渊上卿的角色数据（SRE {@code RoleData}）。
 *
 * <p>所有状态都放在这里（而不是 CCA）：{@code writeToSyncNbt / readFromSyncNbt}
 * 会把它同步给**本人**，客户端因此能画能量条、紫色标记、头像选择器。
 *
 * <h2>状态机</h2>
 * <pre>
 * NORMAL ──附身──&gt; POSSESSING ──脱离──&gt; REALM(25s) ──&gt; REALM_LOCK(25s) ──&gt; NORMAL
 *   │                    │
 *   │受致死伤害           │宿主受击（替抗）
 *   ↓                    ↓
 * GHOST(15s) &lt;───────────┘
 *   │右键活人/尸体
 *   ↓
 * GHOST_HOLD(30s) ──被打断/对视/蹲守──&gt; 真死亡（不再拦截）
 *                 └─30s 无人打断──&gt; USURPED（职业改为原版 killer）
 * </pre>
 */
public class TaiyuanRoleData extends SimpleRoleData {

    /** 状态。 */
    public enum State {
        /** 正常（可标记、可附身、可放大招）。 */
        NORMAL,
        /** 附身中（旁观宿主视角、不能动、替宿主抗伤害）。 */
        POSSESSING,
        /** 游魂（隐身、可被击中、15 秒）。 */
        GHOST,
        /** 游魂附身中（30 秒，对视/蹲守可打断）。 */
        GHOST_HOLD,
        /** 里世界（25 秒，隐身、不可被攻击）。 */
        REALM,
        /** 里世界后遗（25 秒，禁用刀/枪/技能）。 */
        REALM_LOCK
    }

    /** 标记上限 = 3。 */
    public static final int MARK_LIMIT = 3;

    /** 标记判定的**最小**距离（格）—— 实际射线长度取 {@code max(这个值, 实体交互距离)}。
     *
     * 2026-10-25 二次修改：标记改成「准星对准谁就标谁」（照监察员的手感），
     * 不再做 2 格球体扫描，也不会再出现「必须站同一水平高度」的问题。 */
    public static final double MARK_RANGE = 2.0D;

    /** 切换附身目标的冷却（tick）= 15 秒。 */
    public static final int SWITCH_COOLDOWN_TICKS = 15 * 20;

    /** 游魂持续（tick）= 15 秒。 */
    public static final int GHOST_TICKS = 15 * 20;

    /** 游魂附身持续（tick）= 30 秒。 */
    public static final int GHOST_HOLD_TICKS = 30 * 20;

    /** 里世界持续（tick）= **15 秒**（2026-10-20 用户由 25 秒改短）。 */
    public static final int REALM_TICKS = 15 * 20;

    /** 里世界后遗持续（tick）= 25 秒。 */
    public static final int REALM_LOCK_TICKS = 25 * 20;

    /** 对视所需（tick）= 10 秒。 */
    public static final int EYE_CONTACT_TICKS = 10 * 20;

    /** 尸体蹲守所需（tick）= 10 秒。 */
    public static final int CROUCH_WATCH_TICKS = 10 * 20;

    /** 大招（疯魔）所需能量。 */
    public static final int ULT_COST = 300;

    /** 附身平民/警长时每秒获得的能量。 */
    public static final int ENERGY_PER_SECOND = 1;

    /** 非附身状态用刀击杀平民/警长/中立获得的能量（2026-10-20 用户由 30 改 **50**）。 */
    public static final int ENERGY_PER_KNIFE_KILL = 50;

    /** 对视判定半径（格）—— 照抄源 Mod {@code look_my_eyes} 任务的 3.0。 */
    public static final double EYE_RADIUS = 3.0D;

    /** 对视判定的视线点积阈值 —— 照抄 {@code look_my_eyes} 的 0.8（约 37° 锥）。 */
    public static final double EYE_DOT = 0.8D;

    /**
     * 尸体蹲守判定半径（格）。
     *
     * <p>2026-10-24 用户改定：解除尸体附身的蹲守范围从 5×5 缩到 **3×3**（原 5.0D）。
     * 近战刀是 3 格，蹲在 5 格外根本来不及跑过去——缩到 3 格才和「对视 3 格」同一档。
     */
    public static final double CROUCH_RADIUS = 3.0D;

    /**
     * 被标记者在 instinct 里的颜色（**深绿**）。
     *
     * <p>2026-10-24 用户改定：原先的紫色太像源 Mod「被通缉/被标记」的配色，
     * 先在当天改成蓝色，随后又定为深绿（0xFF2E7D32，Material Green 800）——
     * 深绿在灰白滤镜、夜晚、里世界的橙色火光下都还能看清，且不与紫色标记混淆。
     */
    public static final int MARK_COLOR = 0xFF2E7D32;

    private final List<UUID> marks = new ArrayList<>();
    private State state = State.NORMAL;
    private int stateTicks = 0;
    private UUID possessTarget;
    private UUID ghostHost;
    private boolean ghostHostCorpse;
    private int switchCooldownTicks = 0;
    /** 疯魔结束后**禁止附身**的冷却（tick）。 */
    private int possessCooldownTicks = 0;
    /** 里世界结束后**技能冷却**（tick）。 */
    private int skillCooldownTicks = 0;
    private int energy = 0;
    private int eyeTicks = 0;
    private int crouchTicks = 0;

    public TaiyuanRoleData(RoleDataContext context) {
        super(context);
    }

    // ---------- 标记 ----------

    public List<UUID> getMarks() {
        return marks;
    }

    public boolean isMarked(UUID id) {
        return id != null && marks.contains(id);
    }

    /** 标记某人；已满 / 已标记 / 自己 都返回 false。 */
    public boolean addMark(UUID id) {
        if (id == null || marks.size() >= MARK_LIMIT || marks.contains(id)) {
            return false;
        }
        marks.add(id);
        return true;
    }

    public void removeMark(UUID id) {
        marks.remove(id);
    }

    // ---------- 状态 ----------

    public State getState() {
        return state;
    }

    public void setState(State next, int ticks) {
        this.state = next == null ? State.NORMAL : next;
        this.stateTicks = ticks;
        if (this.state != State.GHOST_HOLD) {
            this.eyeTicks = 0;
            this.crouchTicks = 0;
            this.ghostHost = null;
            this.ghostHostCorpse = false;
        }
    }

    public int getStateTicks() {
        return stateTicks;
    }

    public void setStateTicks(int ticks) {
        this.stateTicks = ticks;
    }

    public UUID getPossessTarget() {
        return possessTarget;
    }

    public void setPossessTarget(UUID id) {
        this.possessTarget = id;
    }

    public UUID getGhostHost() {
        return ghostHost;
    }

    public void setGhostHost(UUID id, boolean corpse) {
        this.ghostHost = id;
        this.ghostHostCorpse = corpse;
        this.eyeTicks = 0;
        this.crouchTicks = 0;
    }

    public boolean isGhostHostCorpse() {
        return ghostHostCorpse;
    }

    public int getEyeTicks() {
        return eyeTicks;
    }

    public void setEyeTicks(int v) {
        this.eyeTicks = v;
    }

    public int getCrouchTicks() {
        return crouchTicks;
    }

    public void setCrouchTicks(int v) {
        this.crouchTicks = v;
    }

    // ---------- 冷却 / 能量 ----------

    /** 技能冷却剩余（里世界结束后技能进 CD）。 */
    public int getSkillCooldownTicks() {
        return skillCooldownTicks;
    }

    public void setSkillCooldownTicks(int ticks) {
        this.skillCooldownTicks = Math.max(0, ticks);
    }

    /** 附身冷却剩余（疯魔结束后 10 秒内不能附身）。 */
    public int getPossessCooldownTicks() {
        return possessCooldownTicks;
    }

    public void setPossessCooldownTicks(int ticks) {
        this.possessCooldownTicks = Math.max(0, ticks);
    }

    public int getSwitchCooldownTicks() {
        return switchCooldownTicks;
    }

    public void startSwitchCooldown() {
        this.switchCooldownTicks = SWITCH_COOLDOWN_TICKS;
    }

    public boolean isSwitchReady() {
        return switchCooldownTicks <= 0;
    }

    public int getEnergy() {
        return energy;
    }

    public void setEnergy(int v) {
        this.energy = Math.max(0, v);
    }

    public void addEnergy(int v) {
        this.energy = Math.max(0, Math.min(ULT_COST, this.energy + v));
    }

    public boolean canUseUltimate() {
        return energy >= ULT_COST;
    }

    public void consumeUltimate() {
        this.energy = Math.max(0, this.energy - ULT_COST);
    }

    // ---------- tick ----------

    /**
     * 每 tick 推进计时器。
     *
     * @return 是否有数值变化（决定要不要 sync，避免每 tick 刷包）
     */
    public boolean tick() {
        boolean changed = false;
        if (stateTicks > 0) {
            stateTicks--;
            changed = true;
        }
        if (switchCooldownTicks > 0) {
            switchCooldownTicks--;
            changed = true;
        }
        if (possessCooldownTicks > 0) {
            possessCooldownTicks--;
            changed = true;
        }
        if (skillCooldownTicks > 0) {
            skillCooldownTicks--;
            changed = true;
        }
        return changed;
    }

    // ---------- 同步 ----------

    @Override
    public void writeToSyncNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        tag.putString("TyState", state.name());
        tag.putInt("TyTicks", stateTicks);
        tag.putInt("TySwitchCd", switchCooldownTicks);
        tag.putInt("TyPossessCd", possessCooldownTicks);
        tag.putInt("TySkillCd", skillCooldownTicks);
        tag.putInt("TyEnergy", energy);
        tag.putInt("TyEye", eyeTicks);
        tag.putInt("TyCrouch", crouchTicks);
        tag.putBoolean("TyCorpse", ghostHostCorpse);
        if (possessTarget != null) {
            tag.putUUID("TyTarget", possessTarget);
        }
        if (ghostHost != null) {
            tag.putUUID("TyHost", ghostHost);
        }
        ListTag list = new ListTag();
        for (UUID id : marks) {
            list.add(StringTag.valueOf(id.toString()));
        }
        tag.put("TyMarks", list);
    }

    @Override
    public void readFromSyncNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        try {
            this.state = State.valueOf(tag.getString("TyState"));
        } catch (IllegalArgumentException e) {
            this.state = State.NORMAL;
        }
        this.stateTicks = tag.getInt("TyTicks");
        this.switchCooldownTicks = tag.getInt("TySwitchCd");
        this.possessCooldownTicks = tag.getInt("TyPossessCd");
        this.skillCooldownTicks = tag.getInt("TySkillCd");
        this.energy = tag.getInt("TyEnergy");
        this.eyeTicks = tag.getInt("TyEye");
        this.crouchTicks = tag.getInt("TyCrouch");
        this.ghostHostCorpse = tag.getBoolean("TyCorpse");
        this.possessTarget = tag.contains("TyTarget") ? tag.getUUID("TyTarget") : null;
        this.ghostHost = tag.contains("TyHost") ? tag.getUUID("TyHost") : null;

        this.marks.clear();
        if (tag.contains("TyMarks", Tag.TAG_LIST)) {
            ListTag list = tag.getList("TyMarks", Tag.TAG_STRING);
            for (int i = 0; i < list.size(); i++) {
                try {
                    this.marks.add(UUID.fromString(list.getString(i)));
                } catch (IllegalArgumentException ignored) {
                    // 坏数据忽略，不能让客户端崩溃
                }
            }
        }
    }
}
