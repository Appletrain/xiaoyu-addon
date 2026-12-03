package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.api.data.RoleData;
import io.wifi.starrailexpress.client.SREClient;
import io.wifi.starrailexpress.event.client.RoleInstinctEvents;
import io.wifi.starrailexpress.util.Color;
import io.wifi.starrailexpress.util.TrueFalseAndCustomResult;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.catalog.AddonRoles;
import net.xiaoyu.addon.role.state.ChanghongXianRoleData;

import net.xiaoyu.addon.role.action.AddonSkills;
/**
 * 长虹仙的「透视玩家」能力（觉醒技【长虹贯日】生效期间）。
 *
 * ⚠️ 【日月转轮】的 3 秒透视**不走这里**：用户明确那是「目标发光、全场可见」的老行为，
 * 由服务端 {@code MobEffects.GLOWING} 实现（见 AddonSkills）。
 *
 * 用的是源 Mod 的 instinct 系统（纯客户端渲染，**不需要 Mixin、不需要网络包**）：
 * {@code RoleInstinctEvents.OBSERVER_HIGHLIGHT_EVENT.register(职业id, (client, viewer, target, hasInstinct) -> ...)}
 * 返回值三态：{@code pass()} 交给后续逻辑 / {@code custom(颜色)} 用该颜色描框 / {@code disallow()} 明确不高亮。
 *
 * 语义：**不是「所有人能看到长虹仙的框」，而是长虹仙自己临时获得「透视玩家」的能力**——
 * 只有长虹仙的客户端会执行这个回调，所以框只有他自己看得见。
 * 颜色为绿色（{@code Color.GREEN}），半径 20 格（{@link ChanghongXianRoleData#AWAKEN_INSTINCT_RADIUS}），
 * 全员无差别（不分阵营、不看职业）。
 *
 * 关键先例（源 Mod 内）：
 * <ul>
 * <li>葬仪 {@code MORTICIAN_BODYMAKER}：对所有玩家 {@code custom(自己颜色)}；</li>
 * <li>烛人 {@code CANDLE_BEARER} / 鹈鹕 {@code PELICAN}：
 * {@code target.distanceToSqr(self) > R * R → disallow()}（距离限制就是这个写法）；</li>
 * <li>毒师 / 雇佣兵 / 纵火犯：**不检查** {@code hasInstinct}，直接给框——说明「临时状态给框」
 * 无需依赖玩家的手动直觉开关，本类同样忽略 {@code isInstinctEnabled}。</li>
 * </ul>
 *
 * ⚠️ 依赖 {@code ChanghongXianRoleData} 已同步到客户端（SRERoleDataPlayerComponent 实现
 * ClientTickingComponent，会自动同步），否则觉醒期间读不到状态、框不会出现。
 */
public final class XiaoyuInstincts {

    private XiaoyuInstincts() {
    }

    public static void register() {
        // 2026-11-09（用户定案）：警长的本能「默认锁死，觉醒技解锁，效果结束再锁回去」。
        // 做法：角色定义里 canUseInstinct = false（源头就不给），这里每 tick 按觉醒状态在客户端临时开/关。
        // 只改客户端镜像的 SRERole（SREClient.gameComponent 里那份），服务端定义不动 —— isInstinctEnabled()
        // 读的就是这份镜像，所以 HUD 的「本能可用」与按下去的效果都跟着觉醒窗口走。
        ClientTickEvents.END_CLIENT_TICK.register(client -> tickAwakenInstinctLock(client.player));

        RoleInstinctEvents.OBSERVER_HIGHLIGHT_EVENT.register(AddonRoles.CHANGHONG_XIAN_ID,
                (client, viewer, target, isInstinctEnabled) -> {
                    if (viewer == null) {
                        return TrueFalseAndCustomResult.<Integer>pass();
                    }
                    // 只处理其他玩家（不给自己描框）
                    if (!(target instanceof net.minecraft.world.entity.player.Player targetPlayer)
                            || targetPlayer == viewer) {
                        return TrueFalseAndCustomResult.<Integer>pass();
                    }

                    // 觉醒技生效中才会描框；状态从同步过来的角色数据里读
                    ChanghongXianRoleData data = RoleData.getNullable(ChanghongXianRoleData.class, viewer);
                    if (data == null || !data.isAwakenActive()) {
                        return TrueFalseAndCustomResult.<Integer>pass();
                    }

                    // 20 格之外不给框（写法对齐源 Mod 的烛人/鹈鹕）
                    double radius = ChanghongXianRoleData.AWAKEN_INSTINCT_RADIUS;
                    if (targetPlayer.distanceToSqr(viewer) > radius * radius) {
                        return TrueFalseAndCustomResult.<Integer>disallow();
                    }

                    // 20 格内全员无差别：一律绿色
                    return TrueFalseAndCustomResult.<Integer>custom(Color.GREEN.getRGB());
                });

        XiaoyuAddon.LOGGER.info("[xiaoyu] 客户端 instinct 注册完成: 觉醒技【长虹贯日】{}格内全员绿色透视框",
                (int) ChanghongXianRoleData.AWAKEN_INSTINCT_RADIUS);
    }

    /**
     * 按觉醒状态给长虹仙的本能上锁 / 解锁（客户端镜像）。
     *
     * <p>觉醒期间解锁，是为了让本能 HUD 按键可用（用户要的「觉醒技能解锁本能」）；
     * 觉醒结束立刻锁回去，避免他平时也能开本能看到一堆物品高亮。
     *
     * <p>绿色透视框本身不依赖这个开关 —— 那是 {@code OBSERVER_HIGHLIGHT_EVENT} 回调，
     * 只认 {@link ChanghongXianRoleData#isAwakenActive()}。
     */
    private static void tickAwakenInstinctLock(net.minecraft.client.player.LocalPlayer player) {
        if (player == null || SREClient.gameComponent == null) {
            return;
        }
        var role = SREClient.gameComponent.getRole(player);
        if (role == null || !AddonRoles.CHANGHONG_XIAN_ID.equals(role.identifier())) {
            return;
        }
        ChanghongXianRoleData data = RoleData.getNullable(ChanghongXianRoleData.class, player);
        boolean awake = data != null && data.isAwakenActive();
        if (role.canUseInstinct() != awake) {
            role.setCanUseInstinct(awake);
        }
    }
}
