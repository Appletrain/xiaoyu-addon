package net.xiaoyu.addon.role.state;

import io.wifi.starrailexpress.api.data.RoleData;
import io.wifi.starrailexpress.api.data.RoleDataContext;
import io.wifi.starrailexpress.api.impl.SimpleRoleData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

import net.xiaoyu.addon.role.behavior.FalseRealmManager;
/**
 * 高小弟的角色数据。
 *
 * <p>只存两样**给客户端看**的东西（真正的回溯快照在服务端 {@link FalseRealmManager} 的静态表里，
 * 带 NBT 的玩家快照绝对不能塞进同步包）：
 * <ol>
 * <li>{@code windowTicks} —— 假世真界观测窗剩余 tick（HUD 倒计时用）；</li>
 * <li>{@code cooldownUntil} —— 触发回溯后的额外冷却截止时间（服务端绝对 gameTime）。</li>
 * </ol>
 *
 * <p>技能本身的「未触发 60 秒」冷却由 {@code RoleSkill.Builder.cooldownSeconds} 管；
 * 触发后原本还有一道 450 秒的额外锁，2026-11-02 按用户实测反馈关掉（见
 * {@link #COOLDOWN_AFTER_TRIGGER_SECONDS}）。
 */
public class GaoxiaodiRoleData extends SimpleRoleData {

    /** 假世真界观测窗长度（tick）= 30 秒 */
    public static final int FALSE_REALM_WINDOW_TICKS = 20 * 30;

    /**
     * 触发回溯后的额外冷却（秒）。
     *
     * <p>2026-11-02 晚些时候按用户要求恢复成 <b>450</b>：触发过一次真回溯之后，这道锁同时写进
     * 官方冷却表（`SREAbilityPlayerComponent#setSkillCooldown`），所以技能栏的读条会和它一起动，
     * 不再需要本工程自己画冷却条。没触发的那次仍然只吃 {@code cooldownSeconds(60)}。
     */
    public static final int COOLDOWN_AFTER_TRIGGER_SECONDS = 450;

    /** 已被复制过的玩家（万法符：同一个玩家只能被复制一次）。 */
    private final Set<UUID> copiedTargets = new HashSet<>();

    private int windowTicks = 0;
    private long cooldownUntil = 0L;

    public GaoxiaodiRoleData(RoleDataContext context) {
        super(context);
    }

    public int getWindowTicks() {
        return windowTicks;
    }

    public boolean isWindowActive() {
        return windowTicks > 0;
    }

    public void setWindowTicks(int ticks) {
        this.windowTicks = Math.max(0, ticks);
    }

    public void clearWindow() {
        this.windowTicks = 0;
    }

    public long getCooldownUntil() {
        return cooldownUntil;
    }

    public void setCooldownUntil(long gameTime) {
        this.cooldownUntil = gameTime;
    }

    public boolean isOnTriggerCooldown(long now) {
        return now < cooldownUntil;
    }

    /** 便捷取法：不是高小弟时返回 null（调用方一律判空）。 */
    public static GaoxiaodiRoleData get(ServerPlayer player) {
        return RoleData.getNullable(GaoxiaodiRoleData.class, player);
    }

    public boolean hasCopied(UUID target) {
        return copiedTargets.contains(target);
    }

    /** 记录「复制过这个人」；只有真的新增才同步（复制本身是低频事件）。 */
    public void markCopied(UUID target) {
        if (copiedTargets.add(target)) {
            sync();
        }
    }

    @Override
    public void writeToSyncNbt(CompoundTag nbt, HolderLookup.Provider registryLookup) {
        nbt.putInt("FalseRealmWindow", windowTicks);
        nbt.putLong("FalseRealmCooldownUntil", cooldownUntil);
        long[] copied = new long[copiedTargets.size() * 2];
        int i = 0;
        for (UUID id : copiedTargets) {
            copied[i++] = id.getMostSignificantBits();
            copied[i++] = id.getLeastSignificantBits();
        }
        nbt.putLongArray("CopiedTargets", copied);
    }

    @Override
    public void readFromSyncNbt(CompoundTag nbt, HolderLookup.Provider registryLookup) {
        this.windowTicks = nbt.getInt("FalseRealmWindow");
        this.cooldownUntil = nbt.getLong("FalseRealmCooldownUntil");
        copiedTargets.clear();
        long[] copied = nbt.getLongArray("CopiedTargets");
        for (int i = 0; i + 1 < copied.length; i += 2) {
            copiedTargets.add(new UUID(copied[i], copied[i + 1]));
        }
    }
}
