package net.xiaoyu.addon.role.state;

import io.wifi.starrailexpress.api.data.RoleDataContext;
import io.wifi.starrailexpress.api.impl.SimpleRoleData;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;

/**
 * 妖姬的角色数据（SRE {@code RoleData}）。
 *
 * <p>⚠️ 这份数据是**妖姬自己的**状态（黑雾、CD）。被妖姬变形的**受害者**身上那份动物状态
 * 不在这里 —— 受害者不是妖姬，拿不到本类的实例。那部分状态走
 * {@link YaqiAnimalState}（按 UUID 存的全局服务端表），见该类注释。
 *
 * <p>字段：
 * <ul>
 * <li>{@code mistTicks} —— 黑雾剩余时间（10 秒）。&gt;0 表示正在黑雾中。</li>
 * <li>{@code transformCooldownTicks} —— 能力①（变形）剩余冷却（75 秒）。</li>
 * </ul>
 *
 * <p>⚠️ **黑雾的冷却不在这里** —— 它由 SRE 的统一技能系统管
 * （{@code RoleSkill.Builder.cooldownSeconds(MIST_COOLDOWN_SECONDS)}），
 * 因为技能 HUD 的"就绪/冷却"状态读的是 {@code SREAbilityPlayerComponent}。
 * 曾经在这里另存一份，结果两套计时打架：技能那边 1 秒就绪、这里还有 100 秒，
 * 于是 HUD 一直显示"就绪"（2026-10-16 修）。
 * 变形是"开背包点头像"触发的、不是按键技能，所以它的冷却只能留在这里。
 */
public class YaqiRoleData extends SimpleRoleData {

    /** 变形持续时间（tick）= 20 秒。 */
    public static final int ANIMAL_DURATION_TICKS = 20 * 20;

    /** 黑雾持续时间（tick）= 10 秒。 */
    public static final int MIST_DURATION_TICKS = 10 * 20;

    /** 能力①（变形）冷却（tick）= 75 秒。 */
    public static final int TRANSFORM_COOLDOWN_TICKS = 75 * 20;

    /** 能力②（黑雾）冷却（tick）= 100 秒。 */
    public static final int MIST_COOLDOWN_TICKS = 100 * 20;

    /**
     * 黑雾期间的免伤判定半径（格）—— 用户定案：**攻击者的位置**在 3 格内。
     */
    public static final double MIST_IMMUNITY_RADIUS = 3.0D;

    /** 妖姬领域的作用半径（格）。 */
    public static final double DOMAIN_RADIUS = 18.0D;

    /** 妖姬领域持续时间（tick）= 20 秒。 */
    public static final int DOMAIN_DURATION_TICKS = 20 * 20;

    private int mistTicks = 0;
    private int transformCooldownTicks = 0;

    public YaqiRoleData(RoleDataContext context) {
        super(context);
    }

    // ---------- 每个 tick 递减（由角色 tick 钩子驱动） ----------

    /**
     * 递减所有计时器。
     *
     * @return 是否有任何值发生变化（用于决定要不要 sync，避免每 tick 刷包）
     */
    public boolean tick() {
        boolean changed = false;
        if (mistTicks > 0) {
            mistTicks--;
            changed = true;
        }
        if (transformCooldownTicks > 0) {
            transformCooldownTicks--;
            changed = true;
        }
        return changed;
    }

    // ---------- 能力② 黑雾 ----------

    public boolean isMistActive() {
        return mistTicks > 0;
    }

    public int getMistTicks() {
        return mistTicks;
    }

    /** 开始黑雾（10 秒）。**冷却不在这里** —— 见下方 {@link #MIST_COOLDOWN_TICKS} 注释。 */
    public void startMist() {
        this.mistTicks = MIST_DURATION_TICKS;
    }

    /** 强制结束黑雾（阵亡 / 对局结束时清理）。 */
    public void clearMist() {
        this.mistTicks = 0;
    }

    // ---------- 能力① 变形 ----------

    public int getTransformCooldownTicks() {
        return transformCooldownTicks;
    }

    public boolean isTransformReady() {
        return transformCooldownTicks <= 0;
    }

    /** 成功变形一名玩家后进入冷却（75 秒）。 */
    public void startTransformCooldown() {
        this.transformCooldownTicks = TRANSFORM_COOLDOWN_TICKS;
    }

    // ---------- 同步 ----------

    @Override
    public void writeToSyncNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        tag.putInt("MistTicks", mistTicks);
        tag.putInt("TransformCd", transformCooldownTicks);
    }

    @Override
    public void readFromSyncNbt(CompoundTag tag, HolderLookup.Provider registryLookup) {
        this.mistTicks = tag.getInt("MistTicks");
        this.transformCooldownTicks = tag.getInt("TransformCd");
    }
}
