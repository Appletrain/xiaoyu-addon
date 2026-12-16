package net.xiaoyu.addon.role.catalog;

import com.habitrain.core.api.role.v2.RoleExtensionRegistrar;
import com.habitrain.core.api.role.v2.definition.RoleCompatibilityProfile;
import com.habitrain.core.api.role.v2.definition.RoleDefinition;
import com.habitrain.core.api.role.v2.definition.RoleFactionProfile;
import com.habitrain.core.api.role.v2.definition.RolePresentation;
import com.habitrain.core.api.role.v2.definition.RoleSpawnProfile;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.TMMRoles;
import io.wifi.starrailexpress.api.data.RoleData;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.XiaoyuAddon;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;

import net.xiaoyu.addon.role.action.JiuhuSkills;
import net.xiaoyu.addon.role.behavior.JiuhuMechanics;
import net.xiaoyu.addon.role.state.JiuhuRoleData;
import java.util.HashSet;
/**
 * 酒狐（{@code xiaoyu:jiuhu}）—— 平民阵营 / 被投喂后认主的女仆狐。
 *
 * <p>设计定稿见 {@code docs/jiuhu-design.md}（唯一实现依据，2026-11-29）。
 *
 * <h2>为什么是「普通平民」</h2>
 * 用户定案：平民阵营、无商店、无初始物品、不透视、不看时间、没有独立胜利。
 * 这些在 SRE 里全部由构造器参数决定（{@link #buildRole}）：
 * {@code isInnocent=true}、{@code canUseKiller=false}、{@code canSeeTime=false}，
 * 所以**不要**再叠 {@code setAllInstinctType} / {@code setCanSeeTime} 之类的额外开关。
 *
 * <h2>为什么工厂里不 setSpecialMapRole</h2>
 * 酒狐是正常刷新的角色（不是彩蛋、不是特殊地图角色）。{@code applySpecialMapRoles} 会把
 * {@code ROLE_MAX} 无条件写回 {@code maxSpawn}，一旦挂上就等于「每局必出」。
 */
public final class JiuhuRoles {

    /** 角色 id：xiaoyu:jiuhu */
    public static final ResourceLocation JIUHU_ID = XiaoyuAddon.id("jiuhu");

    /** 公告颜色：琥珀酒金（用户定案 A2）。客户端面板标题也用这个色。 */
    public static final int ROLE_COLOR = 0xE8A33D;

    /** 刷新概率（万分比）= 5000；实际由服主用刷新工具调（A3）。 */
    public static final int SPAWN_CHANCE_PER_TEN_THOUSAND = 5000;

    /** 人数门槛：≥8 人（A3）。 */
    public static final int NEED_PLAYER_COUNT = 8;

    /**
     * 酒狐的第一人称眼高（格）。
     *
     * <p>winefox 是 bedrock 模型，1 单位 = 1/16 格，整体再乘女仆的 {@code render_entity_scale = 0.65}
     * （见 {@code JiuhuFoxRenderer#MODEL_SCALE}）。头部方块 y 从 31.7 到 38.7 单位，
     * 眼睛在 36 单位附近 → 36 × 0.65 / 16 ≈ 1.46 格。
     *
     * <p>原版玩家眼高 1.62，比狐狸头顶（38.7 × 0.65 / 16 ≈ 1.57）还高，所以第一人称相机
     * 悬在头顶上方、正好看到头发（用户 2026-11-30 反馈）。
     * 调参记录（都是实机反馈）：1.46 仍看到头发 → 0.96 已看不到头发但**视角太低**（像蹲着看人）
     * → 1.2（2026-11-30 第三版，用户指定值）→ 1.4（同日第四版，用户指定「视角向上调到 1.4」）。
     */
    public static final float JIUHU_EYE_HEIGHT = 1.4F;

    /** 角色实例（注册后回填）。 */
    public static SRERole JIUHU;

    /**
     * 客户端「本层有没有酒狐」缓存。
     *
     * <p>为什么需要：{@link #isJiuhu(Player)} 被挂在 {@code Entity#getEyeHeight()} 这个全局热方法上
     * （相机、准星射线、渲染都会走），每帧可能被调用上百次。绝大多数对局里根本没有酒狐，
     * 这时连职业表都不用查——直接返回 false 就完事。
     *
     * <p>刷新由 {@code JiuhuFoxRenderSupport#tickPresence} 每 tick 做一次（扫本层玩家）。
     * 只在客户端有意义；服务端永远是默认的 false（服务端分支不看它）。
     */
    private static volatile boolean clientHasFox;

    private JiuhuRoles() {
    }

    /** 由 {@link AddonRoles#registerViaHabitrain} 调用（仅声明，不提前写入静态引用）。 */
    public static SRERole register(RoleExtensionRegistrar registrar) {
        SRERole staged = registrar.add(definition());
        XiaoyuAddon.LOGGER.info("[xiaoyu] 酒狐声明已提交（待 Core 事务提交）: {}",
                staged == null ? JIUHU_ID : staged.identifier());
        return staged;
    }

    public static RoleDefinition definition() {
        return RoleDefinition.builder(JIUHU_ID)
                .presentation(RolePresentation.builder()
                        .color(ROLE_COLOR)
                        .moodType(SRERole.MoodType.REAL)
                        .nameKey("announcement.star.role.jiuhu")
                        .descriptionKey("info.screen.roleid.jiuhu")
                        .simpleDescriptionKey("info.screen.roleid.jiuhu.simple")
                        .objectivesKey("announcement.star.goals.jiuhu")
                        .build())
                .faction(RoleFactionProfile.builder()
                        .innocent()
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
                .maxSprintTime(TMMRoles.CIVILIAN_MAX_SPRINT_TICKS)
                .canSeeTime(false)
                // 技能必须**一次全量**传入（整体替换语义）。第一期还没有技能（五子棋在第二阶段），
                // 但这一行必须留着：后续加技能时直接往数组里塞，不用改注册链。
                .skills(JiuhuSkills.specs()
                        .toArray(new com.habitrain.core.api.role.v2.skill.RoleSkillSpec[0]))
                .roleFactory(JiuhuRoles::buildRole)
                .build();
    }

    private static SRERole buildRole(RoleDefinition definition) {
        if (JIUHU != null) {
            return JIUHU;
        }
        // ⚠️ 不重写 getDefaultItems()：酒狐开局什么都不带（官方发的房间钥匙 + 信件由
        //    JiuhuMechanics#onAssigned 保留，其它物品在那里清空）。
        return new io.wifi.starrailexpress.api.NormalRole(
                JIUHU_ID,
                ROLE_COLOR,
                true,                              // isInnocent —— 平民阵营
                false,                             // canUseKiller
                SRERole.MoodType.REAL,
                TMMRoles.CIVILIAN_MAX_SPRINT_TICKS,
                false                              // canSeeTime
        )
                .setCanBeRandomedByOtherRoles(false)   // 带主仆状态，不能被别人随机复制成酒狐
                .setRoleData(JiuhuRoleData::new)
                .setDefaultEnableChance(SPAWN_CHANCE_PER_TEN_THOUSAND)
                .setDefaultEnableNeededPlayerCount(NEED_PLAYER_COUNT)
                .setDefaultMax(1);
    }

    /** 该玩家现在是不是酒狐（按 identifier 判定，兼容客户端倒戈者显示副本）。 */
    public static boolean isJiuhu(SREGameWorldComponent game, Player player) {
        if (game == null || player == null) {
            return false;
        }
        SRERole role = game.getRole(player);
        return role != null && JIUHU_ID.equals(role.identifier());
    }

    /**
     * 任意端的「是不是酒狐」（眼高 mixin 用）。
     *
     * <p>客户端没有 {@code SREGameWorldComponent} 的服务端实例，要走 {@code SREClient.gameComponent}；
     * 服务端反之。两边都判同一件事，保证相机高度与服务端射线一致。
     */
    public static boolean isJiuhu(Player player) {
        if (player == null || JIUHU == null) {
            return false;
        }
        if (player.level().isClientSide()) {
            // 早退：本层没有酒狐时不做职业表查询（见 clientHasFox 的注释）
            if (!clientHasFox) {
                return false;
            }
            return isJiuhuClient(player);
        }
        return isJiuhu(SREGameWorldComponent.KEY.get(player.level()), player);
    }

    private static volatile java.util.function.Predicate<Player> clientChecker = p -> false;

    /** 由客户端入口注入酒狐判定，避免 common 类直接引用 {@code SREClient}。 */
    public static void setClientChecker(java.util.function.Predicate<Player> checker) {
        clientChecker = checker != null ? checker : p -> false;
    }

    /**
     * 客户端判断「这个玩家是不是酒狐」，**不做本层有没有酒狐的早退**。
     */
    public static boolean isJiuhuClient(Player player) {
        return player != null && clientChecker.test(player);
    }

    /** 客户端每 tick 刷新「本层有没有酒狐」，见 {@link #clientHasFox}。 */
    public static void setClientHasFox(boolean present) {
        clientHasFox = present;
    }

    /** 普通随机分配排除酒狐；强制分配另由 JiuhuEvents 的分配回调兜底。 */
    public static void excludeFromJebModifier() {
        var jeb = pro.fazeclan.river.stupid_express.constants.SEModifiers.JEB_;
        if (JIUHU == null || jeb == null) {
            return;
        }
        HashSet<SRERole> excluded = jeb.cannotBeAppliedTo();
        if (excluded == null) {
            excluded = new HashSet<>();
        }
        if (excluded.add(JIUHU)) {
            jeb.setCannotBeAppliedTo(excluded);
        }
    }

    /** 取角色数据（没有就返回 null）。 */
    public static JiuhuRoleData data(Player player) {
        if (player == null) {
            return null;
        }
        try {
            return RoleData.getNullable(JiuhuRoleData.class, player);
        } catch (Throwable t) {
            return null;
        }
    }
}
