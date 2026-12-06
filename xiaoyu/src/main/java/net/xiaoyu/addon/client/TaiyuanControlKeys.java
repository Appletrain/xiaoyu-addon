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
 * 附身期间的按键：E 打开选人面板、G 主动脱离（进里世界）、Y 提前结束里世界。
 *
 * <h2>为什么要自己接管按键</h2>
 * 附身 = 真旁观。旁观者打不开原版背包，官方技能链对旁观者也会直接 return
 * （{@code RoleSkill.java:441} 的 {@code if (!player.isSpectator())}），
 * 所以原来「E 开背包点头像」「G 走技能」这两条在附身期间都不可靠。
 *
 * <h2>为什么 G/Y 用轮询而不是 consumeClick（2026-12-06 修）</h2>
 * 原版 {@code KeyMapping} 的 {@code MAP} 是 <b>一个键只放一个 KeyMapping</b>
 * （构造器里无条件 {@code MAP.put(key, this)}，{@code KeyMapping.set(key, held)}
 * 也只取 {@code MAP.get(key)}）。G 键上同时挂着
 * {@code habitrain_core.drone_scan}、{@code noellesroles.ability} 和我们的
 * {@code xiaoyu.taiyuan.detach}，<b>最后注册的那个赢</b>——官方技能键在我们之后注册，
 * 所以我们的 mapping {@code consumeClick()} 永远是 0，附身后按 G 脱离不了。
 * 现在改成每个 client tick 直接查 GLFW 的按键状态 + 边沿检测，
 * 不再依赖原版按键分发；按下时官方技能键仍会照常触发（旁观者技能链会 return，无副作用）。
 *
 * @see <a href="https://minecraft.wiki/w/Key_binding">原版一个键只绑定一个动作</a>
 */
public final class TaiyuanControlKeys {

    private static KeyMapping possessMenuKey;
    private static KeyMapping detachKey;
    private static KeyMapping exitRealmKey;

    /** G 的上一帧状态（边沿检测，避免按住不放时每 tick 发一次包）。 */
    private static boolean lastDetachDown;
    /** Y 的上一帧状态。 */
    private static boolean lastExitRealmDown;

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
        boolean inRealm = data != null && data.getState() == TaiyuanRoleData.State.REALM;

        // 附身中按 E：原版/源 Mod 的「背包+商店」界面（LimitedInventoryScreen）会先抢一次，
        // 所以这里既允许"没有界面时打开"，也允许"被背包/商店界面占住时直接替换成选人面板"。
        while (possessMenuKey.consumeClick()) {
            if (possessing && (client.screen == null || isInventoryOrShop(client.screen))) {
                client.setScreen(new TaiyuanPossessScreen());
            }
        }

        // G：主动脱离（见类注释，必须轮询，不能依赖 consumeClick）
        boolean detachDown = isKeyDown(client, detachKey);
        if (detachDown && !lastDetachDown && possessing && client.screen == null) {
            ClientPlayNetworking.send(new TaiyuanDetachC2S());
        }
        lastDetachDown = detachDown;

        // Y：里世界里提前结束
        boolean exitDown = isKeyDown(client, exitRealmKey);
        if (exitDown && !lastExitRealmDown && inRealm && client.screen == null) {
            ClientPlayNetworking.send(new TaiyuanDetachC2S());
        }
        lastExitRealmDown = exitDown;

        // 任何时候只要附身中冒出背包/商店界面，立刻换成选人面板（否则第一下 E 会看到商店）
        if (possessing && isInventoryOrShop(client.screen)) {
            client.setScreen(new TaiyuanPossessScreen());
        }
    }

    /**
     * 直接读 GLFW 的按键状态。
     *
     * <p>用{@code getKey().getValue()}而不是写死 GLFW_KEY_G，玩家在控制里改键后仍然有效。
     * 窗口失焦时 GLFW 返回 false，正好不会误触发。
     */
    private static boolean isKeyDown(Minecraft client, KeyMapping key) {
        if (key == null || client.getWindow() == null) {
            return false;
        }
        InputConstants.Key bound = ((net.xiaoyu.addon.mixin.client.KeyMappingAccessor) key).xiaoyu$key();
        if (bound == null || bound == InputConstants.UNKNOWN) {
            return false;
        }
        return InputConstants.isKeyDown(client.getWindow().getWindow(), bound.getValue());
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
