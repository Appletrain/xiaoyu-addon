package net.xiaoyu.addon.role.state;

import io.wifi.starrailexpress.api.data.RoleDataContext;
import io.wifi.starrailexpress.api.impl.SimpleRoleData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

import net.xiaoyu.addon.role.action.AddonSkills;
import net.xiaoyu.addon.role.catalog.AddonRoles;
/**
 * 长虹仙的角色数据（RoleData）。
 *
 * 记录四件事：
 * 1. 【日月转轮】已释放次数 —— 累计达到 {@link #AWAKEN_REQUIRED_CASTS} 次后本局解锁觉醒技【长虹贯日】；
 * 2. 觉醒技【长虹贯日】的生效剩余时间（10 秒）—— 客户端 instinct（绿色透视框）依据它判断是否上框；
 * 3. 是否已经处理过「黑灯期间阵亡 → 全体破暗之光」（清除失明/黑暗各一次 + 夜视 5 秒；确保只触发一次）；
 * 4. 【日月转轮】的**跟随光环**剩余时间（10 秒）—— 光环内每 tick 给身边 5 格内的玩家续 5 秒发光。
 *
 * 源 Mod 规范：切换职业会 new 新实例，所以不需要写 init/clear；
 * 只实现 writeToSyncNbt / readFromSyncNbt；重要变更才 sync()，不要每 tick 同步
 * （觉醒倒计时按每 10 tick 或结束时同步一次，见 AddonRoles#tickChanghongXian）。
 *
 * ⚠️ 本数据会被自动同步到客户端（SRERoleDataPlayerComponent 实现 ClientTickingComponent），
 * 这是「客户端能看到觉醒状态并给 20 格内玩家描绿框」的前提。
 */
public class ChanghongXianRoleData extends SimpleRoleData {

    /** 解锁觉醒技【长虹贯日】所需的【日月转轮】释放次数 */
    public static final int AWAKEN_REQUIRED_CASTS = 3;

    /** 【长虹贯日】状态持续时间（tick）= 10 秒 */
    public static final int AWAKEN_DURATION_TICKS = 20 * 10;

    /** 觉醒时额外获得的加速 III 时长（tick）= 3 秒 */
    public static final int AWAKEN_SPEED_TICKS = 20 * 3;

    /** 觉醒时「全员无差别透视」的半径（格） */
    public static final double AWAKEN_INSTINCT_RADIUS = 20.0D;

    /**
     * 【日月转轮】释放后的「黑灯阵亡」触发窗口（tick）= 20 秒。
     * 用户定义的两个条件之一：按下技能键（G）之后的 20 秒内阵亡，且事发时处于关灯（黑灯）状态，
     * 才给全体玩家「破暗之光」（清除失明/黑暗各一次 + 夜视 5 秒）。本字段用于**客户端 HUD**（旋转时钟）与窗口状态查询；
     * 服务端的死亡判定另用绝对时间戳 {@code AddonRoles.isWithinMoonSunWindow}（不依赖本字段存活）。
     */
    public static final int MOON_SUN_WINDOW_TICKS = 20 * 20;

    private int moonSunCasts = 0;
    private int awakenTicks = 0;
    private int moonSunWindowTicks = 0;
    private int glowAuraTicks = 0;
    private boolean blackoutDeathHandled = false;

    public ChanghongXianRoleData(RoleDataContext context) {
        super(context);
    }

    /** 已释放【日月转轮】的次数 */
    public int getMoonSunCasts() {
        return moonSunCasts;
    }

    /** 本局是否已解锁觉醒技【长虹贯日】 */
    public boolean isAwakenUnlocked() {
        return moonSunCasts >= AWAKEN_REQUIRED_CASTS;
    }

    /** 还差几次能解锁（已解锁返回 0） */
    public int getRemainingCastsToAwaken() {
        return Math.max(0, AWAKEN_REQUIRED_CASTS - moonSunCasts);
    }

    /** 释放一次【日月转轮】，返回累计次数 */
    public int addMoonSunCast() {
        this.moonSunCasts++;
        return this.moonSunCasts;
    }

    // ---------- 觉醒技【长虹贯日】状态 ----------

    /** 觉醒剩余 tick（0 = 未生效） */
    public int getAwakenTicks() {
        return awakenTicks;
    }

    /** 觉醒状态是否生效中（客户端就是靠这个判断要不要描绿框） */
    public boolean isAwakenActive() {
        return awakenTicks > 0;
    }

    /** 开始觉醒（10 秒） */
    public void startAwaken() {
        this.awakenTicks = AWAKEN_DURATION_TICKS;
    }

    /** 强制结束觉醒（对局结束时调用，避免残留） */
    public void clearAwaken() {
        this.awakenTicks = 0;
    }

    /**
     * 每 tick 递减一次。
     *
     * @return 递减后是否仍在觉醒中
     */
    public boolean tickAwaken() {
        if (awakenTicks > 0) {
            awakenTicks--;
        }
        return awakenTicks > 0;
    }

    // ---------- 黑灯阵亡 ----------

    /** 「黑灯阵亡 → 全体夜视」是否已触发过 */
    public boolean isBlackoutDeathHandled() {
        return blackoutDeathHandled;
    }

    public void markBlackoutDeathHandled() {
        this.blackoutDeathHandled = true;
    }

    // ---------- 【日月转轮】释放后的 20 秒窗口（黑灯阵亡判定的条件一 / HUD 时钟） ----------

    /** 20 秒窗口是否生效中（客户端据此绘制旋转时钟） */
    public boolean isMoonSunWindowActive() {
        return moonSunWindowTicks > 0;
    }

    /** 剩余窗口 tick（客户端平滑动画/调试用） */
    public int getMoonSunWindowTicks() {
        return moonSunWindowTicks;
    }

    /** 释放【日月转轮】时开启窗口 */
    public void startMoonSunWindow() {
        this.moonSunWindowTicks = MOON_SUN_WINDOW_TICKS;
    }

    /**
     * 每 tick 递减。
     *
     * @return 递减后是否仍在窗口内
     */
    public boolean tickMoonSunWindow() {
        if (moonSunWindowTicks > 0) {
            moonSunWindowTicks--;
        }
        return moonSunWindowTicks > 0;
    }

    /** 强制关闭窗口（对局结束时清理） */
    public void clearMoonSunWindow() {
        this.moonSunWindowTicks = 0;
    }

    // ---------- 【日月转轮】跟随光环（用户 2026-09-15：一次性发光改为持续性光环） ----------

    /** 跟随光环是否生效中 */
    public boolean isGlowAuraActive() {
        return glowAuraTicks > 0;
    }

    /** 光环剩余 tick */
    public int getGlowAuraTicks() {
        return glowAuraTicks;
    }

    /**
     * 开启跟随光环。时长由调用方传入（{@code AddonSkills.GLOW_AURA_TICKS}）——
     * 本类不反向依赖技能类，与 {@link #startAwaken()} 用本类常量不同，这里显式传值。
     */
    public void startGlowAura(int ticks) {
        this.glowAuraTicks = ticks;
    }

    /**
     * 每 tick 递减一次。
     *
     * @return 递减后是否仍在光环内
     */
    public boolean tickGlowAura() {
        if (glowAuraTicks > 0) {
            glowAuraTicks--;
        }
        return glowAuraTicks > 0;
    }

    /** 强制关闭光环（对局结束清理） */
    public void clearGlowAura() {
        this.glowAuraTicks = 0;
    }

    @Override
    public void writeToSyncNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        tag.putInt("MoonSunCasts", moonSunCasts);
        tag.putInt("AwakenTicks", awakenTicks);
        tag.putInt("MoonSunWindowTicks", moonSunWindowTicks);
        tag.putInt("GlowAuraTicks", glowAuraTicks);
        tag.putBoolean("BlackoutDeathHandled", blackoutDeathHandled);
    }

    @Override
    public void readFromSyncNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        this.moonSunCasts = tag.getInt("MoonSunCasts");
        this.awakenTicks = tag.getInt("AwakenTicks");
        this.moonSunWindowTicks = tag.getInt("MoonSunWindowTicks");
        this.glowAuraTicks = tag.getInt("GlowAuraTicks");
        this.blackoutDeathHandled = tag.getBoolean("BlackoutDeathHandled");
    }
}
