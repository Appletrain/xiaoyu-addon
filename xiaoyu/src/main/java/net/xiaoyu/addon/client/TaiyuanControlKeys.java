package net.xiaoyu.addon.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.xiaoyu.addon.network.TaiyuanDetachC2S;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
import org.lwjgl.glfw.GLFW;

/**
 * 附身期间的按键：E 打开选人面板、G 主动脱离（进里世界）。
 *
 * <h2>为什么要自己接管按键</h2>
 * 附身 = 真旁观。旁观者打不开原版背包，官方技能链对旁观者也会直接 return，
 * 所以原来「E 开背包点头像」「G 走技能」这两条在附身期间都不可靠。
 * 这里用独立按键 + 独立包，只处理**附身中**的情况；正常状态下 E/G 仍然走原版背包与技能链。
 */
public final class TaiyuanControlKeys {

    private static KeyMapping possessMenuKey;
    private static KeyMapping detachKey;
    private static KeyMapping exitRealmKey;

    private TaiyuanControlKeys() {
    }

    /** 技能列表 HUD 要显示「真实按键文本」，改键后跟着变，所以暴露只读访问器。 */
    public static KeyMapping detachKey() {
        return detachKey;
    }

    /** 见 {@link #detachKey()}。 */
    public static KeyMapping exitRealmKey() {
        return exitRealmKey;
    }

    public static void register() {
        possessMenuKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.xiaoyu.taiyuan.possess_menu",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_E,
                "key.categories.xiaoyu"));
        detachKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.xiaoyu.taiyuan.detach",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_G,
                "key.categories.xiaoyu"));
        // 里世界里按 Y 提前结束（用户 2026-10-24）
        exitRealmKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.xiaoyu.taiyuan.exit_realm",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_Y,
                "key.categories.xiaoyu"));
        ClientTickEvents.END_CLIENT_TICK.register(TaiyuanControlKeys::tick);
    }

    private static void tick(Minecraft client) {
        if (client.player == null) {
            return;
        }
        TaiyuanRoleData data = TaiyuanClientSupport.localData();
        boolean possessing = data != null
                && data.getState() == TaiyuanRoleData.State.POSSESSING;

        // 附身中按 E：原版/源 Mod 的「背包+商店」界面（LimitedInventoryScreen）会先抢一次，
        // 所以这里既允许"没有界面时打开"，也允许"被背包/商店界面占住时直接替换成选人面板"。
        while (possessMenuKey.consumeClick()) {
            if (possessing && (client.screen == null || isInventoryOrShop(client.screen))) {
                client.setScreen(new TaiyuanPossessScreen());
            }
        }
        while (detachKey.consumeClick()) {
            if (possessing) {
                ClientPlayNetworking.send(new TaiyuanDetachC2S());
            }
        }
        boolean inRealm = data != null && data.getState() == TaiyuanRoleData.State.REALM;
        while (exitRealmKey.consumeClick()) {
            if (inRealm) {
                ClientPlayNetworking.send(new TaiyuanDetachC2S());
            }
        }
        // 任何时候只要附身中冒出背包/商店界面，立刻换成选人面板（否则第一下 E 会看到商店）
        if (possessing && isInventoryOrShop(client.screen)) {
            client.setScreen(new TaiyuanPossessScreen());
        }
    }

    /**
     * 该界面是不是「背包 / 商店」类界面。
     *
     * <p>附身者是旁观者，按 E 时源 Mod 的 {@code LimitedInventoryScreen}（背包 + 角色商店）
     * 仍可能抢先打开，导致第一次按 E 看到的是商店页、第二次才是我们的选人面板。
     * 用类名判断，避免直接依赖源 Mod 的类（版本变动也不会崩）。
     */
    private static boolean isInventoryOrShop(net.minecraft.client.gui.screens.Screen screen) {
        if (screen == null || screen instanceof TaiyuanPossessScreen) {
            return false;
        }
        String name = screen.getClass().getName().toLowerCase(java.util.Locale.ROOT);
        return name.contains("inventory") || name.contains("shop");
    }
}
