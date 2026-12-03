package net.xiaoyu.addon.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.xiaoyu.addon.network.DispatchSnapshotS2C;

/**
 * 客户端：接收调度终端快照。
 *
 * <p>两种用途合并在一个包里：
 * <ul>
 * <li>{@code open=true}（右键终端）→ 直接开屏，替换掉当前界面；</li>
 * <li>{@code open=false}（保存后的回执）→ 只刷新已经开着的终端界面，别把人家的背包/商店顶掉。</li>
 * </ul>
 */
public final class DispatchTerminalClient {

    private DispatchTerminalClient() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(DispatchSnapshotS2C.ID, (payload, context) ->
                context.client().execute(() -> {
                    Minecraft minecraft = context.client();
                    if (payload.open() || minecraft.screen instanceof DispatchTerminalScreen terminal) {
                        if (minecraft.screen instanceof DispatchTerminalScreen open && !payload.open()) {
                            open.updateFrom(payload.json());
                        } else {
                            minecraft.setScreen(new DispatchTerminalScreen(payload.json()));
                        }
                    }
                }));
    }
}
