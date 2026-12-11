package net.xiaoyu.addon.role.catalog;

import com.habitrain.core.api.role.v2.RoleExtensionRegistrar;
import com.habitrain.core.api.role.v2.RoleKey;
import com.habitrain.core.api.role.v2.definition.RoleCompatibilityProfile;
import com.habitrain.core.api.role.v2.definition.RoleDefinition;
import com.habitrain.core.api.role.v2.definition.RoleFactionProfile;
import com.habitrain.core.api.role.v2.definition.RolePresentation;
import com.habitrain.core.api.role.v2.definition.RoleSpawnProfile;
import com.habitrain.core.api.role.v2.definition.RoleVisibilityProfile;
import io.wifi.starrailexpress.api.EggRole;
import io.wifi.starrailexpress.api.SRERole;
import net.xiaoyu.addon.XiaoyuAddon;
import org.agmas.harpymodloader.Harpymodloader;

import net.xiaoyu.addon.role.action.HuangThrallSkills;
import net.xiaoyu.addon.role.behavior.InheritedSkills;
import net.xiaoyu.addon.role.behavior.WanyeBloodMechanic;
import net.xiaoyu.addon.role.state.HuangRoleData;
import net.xiaoyu.addon.role.state.HuangThrallRoleData;
/**
 * 荒 —— 杀手阵营 / **主职业**（2026-10-31 用户定案：「荒为主，带高小弟」）。
 *
 * <h2>生成</h2>
 * 官方彩蛋角色（{@link EggRole}），参数与阿蒙完全一致：每局 max 1 / 需 10 人 / 概率 2500。
 * 净概率 ≈ 彩蛋门 15% × 25% ≈ 3.75%（12 人以上）。
 * 刷出荒时**必定**通过 {@code Harpymodloader.addOccupationRole(HUANG, GAOXIAODI)}
 * 带出一个高小弟（见 {@link #bindCompanion()}）。
 *
 * <h2>玩法</h2>
 * <ul>
 * <li>正常杀手商店、自带刀。</li>
 * <li><b>万业真血</b>（一局两次，每次右键一具尸体）：把平民阵营的尸体拉起、变成杀手中立，
 *     给一把刀 + 他原职业商店的每样物品各一份，**继承**原职业的一项能力（门禁式，
 *     见 {@link InheritedSkills} 与 {@link HuangThrallSkills}），并全场通报姓名与职业。</li>
 * </ul>
 *
 * <p>详细设计见 {@code docs/gao-xiaodi-huang-design.md}。
 */
public final class HuangRoles {

    /** 角色 id：xiaoyu:huang */
    public static final net.minecraft.resources.ResourceLocation HUANG_ID =
            XiaoyuAddon.id("huang");

    /** 公告颜色：殷红。 */
    private static final int ROLE_COLOR = 0x8E1B1B;

    /** 与阿蒙一致的刷新概率（万分比）。 */
    public static final int SPAWN_CHANCE_PER_TEN_THOUSAND = 2500;

    /** 与阿蒙一致的人数门槛。 */
    public static final int NEED_PLAYER_COUNT = 10;

    /** 倒戈者的「每局上限」：给它 2（万业真血最多拉 2 人），但概率 0 + 不可随机选中，实际只能靠换职业产生。 */
    private static final int THRALL_MAX = WanyeBloodMechanic.MAX_BLOOD_TARGETS;

    /** 角色实例。 */
    public static SRERole HUANG;

    /**
     * 「倒戈者」角色 id —— 万业真血把好人变成**杀手中立**时的载体。
     *
     * <p>为什么要一个独立角色：阵营写在 {@link SRERole} 对象上
     * （{@code SREGameWorldComponent#isNeutralForKiller} 只读 {@code role.isNeutralForKiller()}），
     * 不改角色就没法让玩家变成杀手中立。它**永不随机生成**（概率 0 / 上限 0 / 不可被随机选中）。
     */
    public static final net.minecraft.resources.ResourceLocation THRALL_ID =
            XiaoyuAddon.id("huang_thrall");

    /** 倒戈者角色实例（万业真血换职业用）。 */
    public static SRERole THRALL;

    /** 绑定是否已挂上（幂等，避免注册被回调两次时重复 add）。 */
    private static boolean companionBound;

    private HuangRoles() {
    }

    public static RoleKey key() {
        return RoleKey.of(HUANG_ID);
    }

    /** 由 {@link AddonRoles#registerViaHabitrain} 调用（纯声明阶段：只暂存荒与倒戈者定义）。 */
    public static SRERole register(RoleExtensionRegistrar registrar) {
        SRERole staged = registrar.add(definition());
        SRERole stagedThrall = registrar.add(thrallDefinition());
        XiaoyuAddon.LOGGER.info("[xiaoyu] 荒与倒戈者声明已提交（待 Core 事务提交）: {} + {}",
                staged == null ? HUANG_ID : staged.identifier(),
                stagedThrall == null ? THRALL_ID : stagedThrall.identifier());
        return staged;
    }

    /**
     * 倒戈者（万业真血产物）—— 杀手中立、可用刀、**永不随机生成**。
     *
     * <p>{@code neutralForKiller()} + {@code killer()} 的组合 = 官方「杀手中立」语义：
     * 杀手不把他当队友、好人也不把他当好人的那种独立阵营。
     */
    private static RoleDefinition thrallDefinition() {
        return RoleDefinition.builder(THRALL_ID)
                .presentation(RolePresentation.builder()
                        .color(ROLE_COLOR)
                        .moodType(SRERole.MoodType.FAKE)
                        .nameKey("announcement.star.role.huang_thrall")
                        .descriptionKey("info.screen.roleid.huang_thrall")
                        .simpleDescriptionKey("info.screen.roleid.huang_thrall.simple")
                        .objectivesKey("announcement.star.goals.huang_thrall")
                        .build())
                .faction(RoleFactionProfile.builder()
                        // 2026-11-01 第四轮：这个角色现在只当「对局回放的阵营标记」用
                        // （见 WanyeBloodMechanic 把倒戈者的 playerRoles 改成这个 id）。
                        // 回放分组判据是 isInnocent → 好人、canUseKiller → 杀手、其余 → 中立，
                        // 所以这里必须**不**带 killer()，否则他会被分进杀手栏。
                        .neutral()
                        .neutralForKiller()
                        .build())
                .spawn(RoleSpawnProfile.builder()
                        .defaultMax(THRALL_MAX)
                        .enableChance(0)
                        .needPlayerCount(NEED_PLAYER_COUNT)
                        .maxPlayerCount(-1)
                        .build())
                .compatibility(RoleCompatibilityProfile.builder()
                        .canSeeCoin()
                        .canBeRandomed(false)
                        .hiddenForRotation(true)
                        .canBeSelfSelected(false)
                        .build())
                // 继承之力：万业真血拉起他时按原职业「解锁」一项技能（门禁在 InheritedSkills）
                .skills(HuangThrallSkills.skillSpecs()
                        .toArray(new com.habitrain.core.api.role.v2.skill.RoleSkillSpec[0]))
                .maxSprintTime(Integer.MAX_VALUE)
                .canSeeTime(true)
                .roleFactory(HuangRoles::buildThrall)
                .build();
    }

    /**
     * 挂上「荒 → 高小弟」的绑定生成关系。
     *
     * <p>官方写法：{@code Harpymodloader.addOccupationRole(main, companion)} →
     * {@code mainRole.addOccupationRoleOnce(companion)}（医生→毒师同款，InitModRolesMax.java:264）。
     * 分配时 {@code expandWithCompanionRoles} 会挑一个同阵营的既有角色踢掉、换成同伴，
     * 因此**总人数不变**；腾不出位置时该局只出荒（官方同样的降级行为）。
     *
     * <p>⚠️ 必须两个角色都注册完才能调；重复调用被 {@link SRERole#addOccupationRoleOnce} 自身去重。
     */
    public static void bindCompanion() {
        if (companionBound || HUANG == null || GaoxiaodiRoles.GAOXIAODI == null) {
            return;
        }
        Harpymodloader.addOccupationRole(HUANG, GaoxiaodiRoles.GAOXIAODI);
        companionBound = true;
        XiaoyuAddon.LOGGER.info("[xiaoyu] 绑定生成已注册: 荒 {} -> 高小弟 {}",
                HUANG.identifier(), GaoxiaodiRoles.GAOXIAODI.identifier());
    }

    public static RoleDefinition definition() {
        return RoleDefinition.builder(HUANG_ID)
                .presentation(RolePresentation.builder()
                        .color(ROLE_COLOR)
                        .moodType(SRERole.MoodType.FAKE)
                        .nameKey("announcement.star.role.huang")
                        .descriptionKey("info.screen.roleid.huang")
                        .simpleDescriptionKey("info.screen.roleid.huang.simple")
                        .objectivesKey("announcement.star.goals.huang")
                        .build())
                .faction(RoleFactionProfile.builder()
                        .killer()
                        .notNeutral()
                        .build())
                .spawn(RoleSpawnProfile.builder()
                        .defaultMax(1)
                        .enableChance(SPAWN_CHANCE_PER_TEN_THOUSAND)
                        .needPlayerCount(NEED_PLAYER_COUNT)
                        .maxPlayerCount(-1)
                        .build())
                .compatibility(RoleCompatibilityProfile.builder()
                        .canSeeCoin()
                        .canBeRandomed(false)
                        .build())
                .visibility(RoleVisibilityProfile.builder()
                        .canUseInstinct()
                        .instinctNightVision()
                        .canSeeTeammateKiller()
                        .build())
                .maxSprintTime(Integer.MAX_VALUE)      // 杀手：无体力条
                .canSeeTime(true)
                .skills(WanyeBloodMechanic.skillSpecs().toArray(new com.habitrain.core.api.role.v2.skill.RoleSkillSpec[0]))
                .roleFactory(HuangRoles::buildRole)
                .build();
    }

    /** 倒戈者的工厂：完整配置的 {@code NormalRole}（不吃彩蛋门、不进随机池）。 */
    private static SRERole buildThrall(RoleDefinition definition) {
        if (THRALL != null) {
            return THRALL;
        }
        return new io.wifi.starrailexpress.api.NormalRole(
                THRALL_ID,
                ROLE_COLOR,
                false,                             // isInnocent —— 不是好人
                false,                             // canUseKiller —— 回放按这个分「中立」栏，不能是 true
                SRERole.MoodType.FAKE,
                Integer.MAX_VALUE,
                false
        )
                .setNeutrals(true)
                .setNeutralForKiller(true)
                .setCanSeeCoin(true)
                .setCanSeeTime(true)
                .setCanUseInstinctAndNightVision(true)
                .setCanBeRandomedByOtherRoles(false)
                .setDefaultEnableChance(0)
                .setDefaultMax(THRALL_MAX)
                // 继承来的职业 id（见 HuangThrallRoleData / HuangThrallSkills）
                .setRoleData(HuangThrallRoleData::new);
    }

    private static SRERole buildRole(RoleDefinition definition) {
        if (HUANG != null) {
            return HUANG;
        }
        // 彩蛋角色（与阿蒙同一类），参数对齐阿蒙：max 1 / 需 10 人 / chance 2500。
        // 默认物品走官方杀手默认（自带一把刀），商店不重写 = 官方杀手商店。
        return new EggRole(
                HUANG_ID,
                ROLE_COLOR,
                false,                             // isInnocent —— 杀手阵营
                true,                              // canUseKiller —— 自带刀 + 杀手能力
                SRERole.MoodType.FAKE,
                Integer.MAX_VALUE,
                true                               // canSeeTime
        )
                // 2026-12-03：这里原本还有一行 .setNeutralForKiller(false)，已删除。
                // SRERole#setNeutralForKiller 会无条件把 isNeutrals 置 true，连 false 也置 true，
                // 于是荒会变成「杀手阵营 + 中立标记」：isKiller() 变 false、拿不到击杀金币、
                // 结算进中立栏。阵营已由上面的 killer().notNeutral() 声明，这里不需要它兜底。
                .setNeutrals(false)
                .setCanSeeCoin(true)
                .setCanSeeTime(true)
                .setCanUseInstinctAndNightVision(true)
                .setCanBeRandomedByOtherRoles(false)
                .setDefaultEnableChance(SPAWN_CHANCE_PER_TEN_THOUSAND)
                .setDefaultEnableNeededPlayerCount(NEED_PLAYER_COUNT)
                .setDefaultMax(1)
                .setRoleData(HuangRoleData::new);      // 万业真血：一局最多拉起 2 人的计数
    }
}
