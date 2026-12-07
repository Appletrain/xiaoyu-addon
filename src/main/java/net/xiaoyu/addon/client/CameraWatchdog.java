package net.xiaoyu.addon.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.xiaoyu.addon.XiaoyuAddon;

/**
 * 相机看门狗：相机实体一旦失效，立刻切回自己。
 *
 * <h2>为什么需要</h2>
 * 附身/游魂附身时，服务端用 {@code ClientboundSetCameraPacket(宿主/尸体)} 把视角挂到别人身上。
 * 对局结束（或宿主被传送/移除/换维度）时，宿主实体在客户端可能已经查不到 ——
 * 原版 {@code ClientPacketListener.handleSetCamera} 只会按实体 ID 找，找不到就把相机置空，
 * 于是渲染**没有相机**，画面直接变白。
 *
 * <p>服务端那边虽然会在下一 tick 发「相机切回自己」，但玩家已经先白了一帧到几百毫秒。
 * 这里在客户端每 tick 检查一次，发现相机为空 / 已移除 / 不在当前维度，立刻切回本地玩家，
 * 保证任何情况下都不会卡在白屏。
 *
 * <p>只处理**失效**的相机：鹈鹕吞人、其它模组正常锁定的相机都还是有效实体，不会被动到。
 */
public final class CameraWatchdog {

    private static boolean logged = false;

    private CameraWatchdog() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(CameraWatchdog::tick);
    }

    private static void tick(Minecraft client) {
        if (client.player == null) {
            return;
        }
        Entity camera = client.getCameraEntity();
        boolean broken = camera == null
                || camera.isRemoved()
                || camera.level() != client.level;
        if (!broken) {
            return;
        }
        client.setCameraEntity(client.player);
        if (!logged) {
            logged = true;
            XiaoyuAddon.LOGGER.info("[xiaoyu] 检测到相机失效（实体已移除/跨维度），已切回本地玩家");
        }
    }
}
