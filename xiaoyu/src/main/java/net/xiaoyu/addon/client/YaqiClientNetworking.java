package net.xiaoyu.addon.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.xiaoyu.addon.XiaoyuAddon;

/**
 * 客户端的网络接收器。
 *
 * <p>目前只处理一件：服务端下发的「某玩家当前是哪种动物」同步包
 * （{@link net.xiaoyu.addon.network.YaqiAnimalSyncPayload}），
 * 把它交给 {@link AnimalDisguiseRenderer}，供渲染时查表。
 *
 * <p>在 {@code XiaoyuAddonClient#onInitializeClient} 里注册一次。
 */
public final class YaqiClientNetworking {

    private YaqiClientNetworking() {
    }

    public static void registerReceivers() {
        ClientPlayNetworking.registerGlobalReceiver(
                net.xiaoyu.addon.network.YaqiAnimalSyncPayload.ID,
                (payload, context) -> {
                    // 网络线程 → 客户端主线程
                    context.client().execute(() -> {
                        if (payload.isCleared()) {
                            AnimalDisguiseRenderer.clear(payload.player());
                        } else {
                            AnimalDisguiseRenderer.set(payload.player(), payload.form());
                        }
                    });
                });

        XiaoyuAddon.LOGGER.info("[xiaoyu] 客户端接收器已注册（妖姬动物形态同步）");
    }
}
