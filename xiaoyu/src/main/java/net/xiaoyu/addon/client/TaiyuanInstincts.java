package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.api.data.RoleData;
import io.wifi.starrailexpress.event.client.CommonInstinctEvents;
import io.wifi.starrailexpress.event.client.RoleInstinctEvents;
import io.wifi.starrailexpress.util.TrueFalseAndCustomResult;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
import net.xiaoyu.addon.role.catalog.TaiyuanRoles;

/**
 * 太渊上卿的标记载荷显示：被标记玩家在 instinct 里换成标记色（深绿）。
 *
 * <p>用户 2026-10-20 定案：「标记是覆盖杀手 instinct 的绿色轮廓」。用的是源 Mod 的 instinct
 * 事件（纯客户端渲染，不需要 Mixin、不需要网络包）：只有太渊自己的客户端会执行回调，
 * 所以标记色只有他自己看得见 —— 正是需求。
 *
 * <p><b>2026-10-25 修「小透明这类打不出透视框」（第二次，找到真因）</b>：源 Mod 的
 * {@code RoleInstinctRegister#registerNormalLogic} 自己也注册在
 * {@code CommonInstinctEvents.ALIVE_COMMON_BEFORE_EVENT} 上，且**比我们早**（官方客户端先初始化）。
 * 它内部对 {@code isTargetInvisibleToInstinct(target)} 为真的目标直接 {@code disallow()}，
 * 而那个方法写死了小透明 / 持烛者 / 捣蛋鬼 / 赌徒四个角色。事件是「首个非 pass 生效」，
 * 所以我们后注册的监听器根本轮不到执行（与 {@code beSeenInstinctType} 的 NONE 分支无关 ——
 * 那条更靠后，早就被前面的 disallow 截断了）。
 *
 * <p>事件没有优先级参数，因此真正生效的是 {@code MarkedHighlightMixin}
 * （在 {@code InstinctManager#getCommonAliveInstinct} 的 HEAD 抢答）。本类保留两个事件监听器
 * 作兜底：源 Mod 哪天调整顺序、或别的 mod 抢先注册时仍有机会。
 */
public final class TaiyuanInstincts {

    private TaiyuanInstincts() {
    }

    public static void register() {
        // 第一道：目标侧的「隐藏」规则之前就给出标记色（小透明 / 潜水员 / 捣蛋鬼 / 迷失杀手…）
        CommonInstinctEvents.ALIVE_COMMON_BEFORE_EVENT.register(
                (self, target, isInstinctEnabled) -> markColorResult(self, target));

        // 第二道：普通角色的常规路径（观察者事件）。返回 custom 同样会抢在角色默认色之前。
        RoleInstinctEvents.OBSERVER_HIGHLIGHT_EVENT.register(TaiyuanRoles.TAIYUAN_ID,
                (client, viewer, target, isInstinctEnabled) -> markColorResult(viewer, target));
    }

    /**
     * 目标被太渊标记过就返回标记色，否则 {@code null}。
     *
     * <p>{@code null} 而不是 {@code pass()}：Mixin 需要在 HEAD 里判断「要不要抢答」，
     * 用 {@code null} 比每次构造 {@code pass()} 结果更直白。
     */
    public static Integer markColorOrNull(LocalPlayer viewer, Entity target) {
        if (viewer == null) {
            return null;
        }
        if (!(target instanceof net.minecraft.world.entity.player.Player targetPlayer)
                || targetPlayer == viewer) {
            return null;
        }
        // 便宜判断：不是太渊就直接放行（BEFORE 事件对每个实体、每个玩家每帧都会跑）
        var game = io.wifi.starrailexpress.client.SREClient.gameComponent;
        var viewerRole = game == null ? null : game.getRole(viewer);
        if (viewerRole == null || !TaiyuanRoles.TAIYUAN_ID.equals(viewerRole.identifier())) {
            return null;
        }
        TaiyuanRoleData data = RoleData.getNullable(TaiyuanRoleData.class, viewer);
        if (data == null || data.getMarks().isEmpty()) {
            return null;
        }
        if (!data.isMarked(targetPlayer.getUUID())) {
            return null;
        }
        return TaiyuanRoleData.MARK_COLOR;
    }

    /**
     * 目标被太渊标记过就返回标记色，否则 {@code pass()}。
     *
     * <p>每帧每个可见实体都会走一次，所以先做最便宜的类型 / 身份判断，
     * 再碰 {@link RoleData}（CCA 组件 + 反序列化）。
     */
    private static TrueFalseAndCustomResult<Integer> markColorResult(LocalPlayer viewer, Entity target) {
        Integer color = markColorOrNull(viewer, target);
        return color == null
                ? TrueFalseAndCustomResult.<Integer>pass()
                : TrueFalseAndCustomResult.<Integer>custom(color);
    }
}
