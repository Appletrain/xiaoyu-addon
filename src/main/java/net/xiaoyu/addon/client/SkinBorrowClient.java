package net.xiaoyu.addon.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.network.SkinClearS2C;
import pro.fazeclan.river.stupid_express.modifier.split_personality.cca.SkinSplitPersonalityComponent;

/**
 * 客户端：处理「清除借来的皮肤」。
 *
 * <p>官方组件把 {@code null} 编码成空 tag，客户端读到空 tag 不会覆盖旧值
 * （详见 {@link SkinClearS2C} 的类注释）。所以这里收到包后**直接改本地副本**，
 * 让本地玩家第三人称、以及别人看自己都立刻回到原皮。
 */
public final class SkinBorrowClient {

    private SkinBorrowClient() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(SkinClearS2C.ID, (payload, context) ->
                context.client().execute(() -> {
                    ClientLevel level = Minecraft.getInstance().level;
                    if (level == null) {
                        return;
                    }
                    for (Player player : level.players()) {
                        if (!player.getUUID().equals(payload.target())) {
                            continue;
                        }
                        SkinSplitPersonalityComponent.KEY.maybePeek(player)
                                .ifPresent(SkinSplitPersonalityComponent::clear);
                        XiaoyuAddon.LOGGER.info("[太渊上卿] 客户端清除借皮: {}",
                                player.getName().getString());
                        return;
                    }
                }));
    }
}
