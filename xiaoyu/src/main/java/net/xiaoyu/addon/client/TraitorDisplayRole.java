package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.api.NormalRole;
import io.wifi.starrailexpress.api.SRERole;

import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 「倒戈者的显示用角色」—— 客户端专用，只改观感与本能/体力条，不改服务端判定。
 *
 * <h2>为什么需要它（2026-11-01 实机反馈）</h2>
 * 方案 B 保留原职业，服务端只把「谁是杀手侧」改成按玩家判定。但客户端所有表现都读**角色对象**：
 * <ul>
 *   <li>本能开关：{@code SREClient.isInstinctEnabled()} 读 {@code role.canUseInstinct()}；</li>
 *   <li>体力条：{@code StaminaProvider.getMaxStamina()} 读 {@code role.getMaxSprintTime()}；</li>
 *   <li>身份栏 / 阵营颜色：读 {@code role.isInnocent() / canUseKiller() / isNeutrals() / getColor()}；</li>
 *   <li>结算分栏：{@code RoundTextRenderer} 读同一套标志。</li>
 * </ul>
 * 角色对象是**按职业共享**的，不能直接改（会把同职业的其他人一起改了）。所以这里做一份
 * 「同 id / 同颜色 / 同心情」的副本，只把阵营标志和体力条改掉，由
 * {@code mixin\client\TraitorDisplayRoleMixin} 在客户端把 {@code getRole(...)} 的返回值换掉。
 *
 * <h2>为什么 canUseKiller 故意留 false</h2>
 * 改成 true 会让客户端把商店货架切成杀手货架（用户明确说「杀手商店不用」），
 * 也会让名牌/本能的其它分支误判。本能靠 {@code setCanUseInstinctAndNightVision(true)} 单独打开，
 * 体力条靠 {@code maxSprintTime = Integer.MAX_VALUE} 关掉，结界/结算靠 {@code isNeutrals = true}，
 * 都不需要 canUseKiller。
 *
 * <p>保留 {@code identifier()} 原样是关键：技能 HUD（{@code RoleSkill.getDefinitions(role)}）、
 * 商店、角色名都按 id 查表，所以「保留职业的技能与商店」这件事不受影响。
 */
public final class TraitorDisplayRole {

    /** 按原角色对象缓存（IdentityHashMap：换职业/换局后原对象变了就自然重建）。 */
    private static final Map<SRERole, SRERole> CACHE = new IdentityHashMap<>();

    private TraitorDisplayRole() {
    }

    /** 生成（或取出缓存的）显示用角色；原角色已是我们自己的副本时直接返回。 */
    public static SRERole copyOf(SRERole original) {
        if (original == null) {
            return null;
        }
        if (!original.isInnocent() && original.isNeutrals() && original.canUseInstinct()) {
            // 已经是显示副本（或本来就是中立职业），不必再套一层
            return original;
        }
        return CACHE.computeIfAbsent(original, TraitorDisplayRole::build);
    }

    private static SRERole build(SRERole original) {
        // NormalRole(…, isInnocent=false, canUseKiller=false, …, isNeutralsArg=false)
        // ⇒ 构造器内部 setNeutrals(!canUseKiller && !isNeutralsArg) = true，正好落进「中立」那一档
        SRERole copy = new NormalRole(
                original.identifier(),
                original.getColor(),
                false,
                false,
                // 心情/san 用杀手那一档：REAL 会让左上角显示成好人心情（绿色）并画心情，
                // 而倒戈者其实不吃心情（服务端由 TraitorMoodMixin 挡住）
                SRERole.MoodType.FAKE,
                Integer.MAX_VALUE,   // 无限冲刺 ⇒ 客户端不画体力条
                false);
        copy.setNeutralForKiller(true);              // 与杀手同侧结算
        copy.setCanUseInstinctAndNightVision(true);  // 杀手直觉 + 夜视
        copy.setCanSeeTime(true);
        return copy;
    }

    /** 换局/断线时清掉缓存（客户端 TraitorRosterClient 调）。 */
    public static void clear() {
        CACHE.clear();
    }
}
