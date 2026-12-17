package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.event.client.OnRenderRoleName;
import io.wifi.starrailexpress.util.TrueFalseAndCustomResult;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.xiaoyu.addon.network.JiuhuNameVisibilityS2C;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 接收服务端按观察者视角计算的酒狐模型与名称显示名单。 */
public final class JiuhuNameVisibilityClient {

    private static final Set<UUID> FOX_IDS = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> MASKED_NAME_IDS = ConcurrentHashMap.newKeySet();

    private JiuhuNameVisibilityClient() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(JiuhuNameVisibilityS2C.ID, (payload, context) ->
                context.client().execute(() -> {
                    FOX_IDS.clear();
                    FOX_IDS.addAll(payload.foxIds());
                    MASKED_NAME_IDS.clear();
                    MASKED_NAME_IDS.addAll(payload.maskedNameIds());
                    JiuhuRoles.setClientHasFox(!FOX_IDS.isEmpty());
                }));

        OnRenderRoleName.RENDER_PLAYER_NAME.register((self, target, ctx, tickCounter, font) -> {
            if (!MASKED_NAME_IDS.contains(target.getUUID())) {
                return TrueFalseAndCustomResult.<Component>pass();
            }
            return TrueFalseAndCustomResult.custom(Component.literal(target.getName().getString())
                    .withStyle(ChatFormatting.OBFUSCATED));
        });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clear());
    }

    public static boolean isFox(UUID playerId) {
        return playerId != null && FOX_IDS.contains(playerId);
    }

    private static void clear() {
        FOX_IDS.clear();
        MASKED_NAME_IDS.clear();
        JiuhuRoles.setClientHasFox(false);
    }
}
