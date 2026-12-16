package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.client.gui.RoundTextRenderer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.xiaoyu.addon.network.TraitorListS2C;
import net.xiaoyu.addon.role.behavior.Traitors;
import net.xiaoyu.addon.role.catalog.HuangRoles;

import java.util.Map;
import java.util.UUID;

/** 只替换结算名单里的职业引用，局内名册和技能仍使用原职业。 */
public final class TraitorRosterClient {

    private TraitorRosterClient() {
    }

    public static void register() {
        // 收包：整表替换（服务端每次发权威全量，见 TraitorListS2C 的注释）
        ClientPlayNetworking.registerGlobalReceiver(TraitorListS2C.ID, (payload, context) ->
                context.client().execute(() -> Traitors.replaceAll(payload.ids())));

        // 断开连接清空：静态表是进程级的，换服/回主菜单不清会把上一局的名单带过去
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            Traitors.replaceAll(java.util.List.of());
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
            if (role == null || !Traitors.onClient(id)) {
                continue;
            }
            // 已经是显示副本（中立、非好人、带本能）就不再重复套
            if (HuangRoles.THRALL != null && role != HuangRoles.THRALL) {
                entry.setValue(HuangRoles.THRALL);
            }
        }
    }
}
