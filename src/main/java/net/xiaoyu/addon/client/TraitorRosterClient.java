package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.client.gui.RoundTextRenderer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.xiaoyu.addon.network.TraitorListS2C;
import net.xiaoyu.addon.role.behavior.Traitors;

import java.util.Map;
import java.util.UUID;

/**
 * 客户端：接收「倒戈者名单」，并把它体现在**结算名单分栏**上。
 *
 * <h2>为什么要在客户端做（2026-11-01 用户要求：「结算分栏要的」）</h2>
 * 结算名单 {@code RoundTextRenderer} 的分栏条件读的是**角色对象**：
 * <pre>
 *   if (role.isInnocent() &amp;&amp; !role.canUseKiller() &amp;&amp; !role.isNeutrals() &amp;&amp; !role.isVigilanteTeam()) → 好人栏
 *   else if (role.isInnocent() || role.isVigilanteTeam())                                     → 警长栏
 *   else if (role.canUseKiller())                                                            → 杀手栏
 * </pre>
 * 倒戈者保留平民职业（方案 B），角色对象层面永远是「好人 ⇒ 好人栏」。
 * 这段逻辑在客户端渲染里，服务端改不到；而角色对象是**按职业共享**的，
 * 不能直接改它的 isInnocent（会连带把别的平民也改掉）。所以这里做的是**按 UUID 换引用**：
 * 结算名单的数据源 {@link RoundTextRenderer#lastRole} 是 {@code UUID → SRERole}，
 * 我们给倒戈者塞一个「同 id / 同颜色 / 同心情，但阵营改成杀手」的合成角色。
 *
 * <p>这样做的好处：结算里显示的角色名（读 id）与颜色都不变，只是排进杀手那一栏；
 * 坏处是它只影响结算名单，其它按角色对象取阵营的界面（身份栏、轮换界面）仍然是原职业 —— 已记录在 README §11.10h。
 */
public final class TraitorRosterClient {

    private TraitorRosterClient() {
    }

    public static void register() {
        // 收包：整表替换（服务端每次发权威全量，见 TraitorListS2C 的注释）
        ClientPlayNetworking.registerGlobalReceiver(TraitorListS2C.ID, (payload, context) ->
                context.client().execute(() -> Traitors.replaceAll(payload.ids())));

        // 断开连接清空：静态表是进程级的，换服/回主菜单不清会把上一局的名单带过去
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            Traitors.clear();
            TraitorDisplayRole.clear();
        });

        ClientTickEvents.END_CLIENT_TICK.register(TraitorRosterClient::tick);
    }

    private static void tick(Minecraft client) {
        if (client.level == null) {
            return;
        }
        Map<UUID, SRERole> roster = RoundTextRenderer.lastRole;
        if (roster == null || roster.isEmpty()) {
            return;
        }
        for (Map.Entry<UUID, SRERole> entry : roster.entrySet()) {
            UUID id = entry.getKey();
            SRERole role = entry.getValue();
            if (role == null || !Traitors.isTraitor(id)) {
                continue;
            }
            // 已经是显示副本（中立、非好人、带本能）就不再重复套
            if (!role.isInnocent() && role.isNeutrals()) {
                continue;
            }
            entry.setValue(killerFactionCopy(role));
        }
    }

    /**
     * 结算名单里用的「倒戈者形态」：与 {@code mixin\client\TraitorDisplayRoleMixin} 用的是同一份副本，
     * 保证结算分栏和身份栏看到的是同一个阵营（中立栏 / 紫色）。
     */
    private static SRERole killerFactionCopy(SRERole original) {
        return TraitorDisplayRole.copyOf(original);
    }

    /** 让 IDE 知道这个类是有意只暴露静态 register()（由 XiaoyuAddonClient 调）。 */
}
