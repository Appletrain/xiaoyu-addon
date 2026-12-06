package net.xiaoyu.addon.client;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.xiaoyu.addon.mixin.client.KeyMappingAccessor;
import net.xiaoyu.addon.network.TaiyuanDetachC2S;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
import org.agmas.noellesroles.client.NoellesrolesClient;
import org.agmas.noellesroles.content.effects.TimeStopEffect;
import org.agmas.noellesroles.init.ModEffects;
import org.lwjgl.glfw.GLFW;

/**
 * 太渊上卿附身与里世界期间的按键分流：
 * <ul>
 *   <li>附身中：复用原版背包键（E）打开选人面板；复用 SRE 技能键（G）脱离附身并进入里世界；</li>
 *   <li>里世界中：复用 SRE 技能键（G）提前退出里世界（不再默认占用 Y，避免与他模组冲突）；</li>
 *   <li>仍保留可选的独立里世界退出键（默认 {@code GLFW_KEY_UNKNOWN} 未绑定），玩家可按习惯自行绑定。</li>
 * </ul>
 *
 * <p>必须在 {@link ClientTickEvents#START_CLIENT_TICK} 执行：上游 {@code NoellesrolesClient}
 * 在 {@code END_CLIENT_TICK} 无条件消费 {@code abilityBind.consumeClick()}，若放在
 * {@code END_CLIENT_TICK} 会永远拿不到按键。里世界期间又挂了 {@code SKILL_BANED}，
 * 上游 {@code MobEffectKeyMixin} 会把 {@code consumeClick()} 返回值改为 {@code false}，
 * 因此通过 {@link KeyMappingAccessor} 读取并清零原始 {@code clickCount}。
 */
public final class TaiyuanControlKeys {

    private static KeyMapping exitRealmKey;

    private TaiyuanControlKeys() {
    }

    /** 技能列表 HUD 读取 SRE/HML 原生技能键绑定。 */
    public static KeyMapping detachKey() {
        return NoellesrolesClient.abilityBind;
    }

    /** 可选的独立里世界退出按键（默认未绑定，不占用 Y）。 */
    public static KeyMapping exitRealmKey() {
        return exitRealmKey;
    }

    public static void register() {
        // 默认不占用 Y（GLFW_KEY_UNKNOWN = -1），避免与他模组冲突；按 G 即可提前退出里世界
        exitRealmKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.xiaoyu.taiyuan.exit_realm",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_UNKNOWN,
                "key.categories.xiaoyu"));
        // 挂 START_CLIENT_TICK：严格早于 NoellesrolesClient 的 END_CLIENT_TICK 消费技能键
        ClientTickEvents.START_CLIENT_TICK.register(TaiyuanControlKeys::tick);
    }

    private static void tick(Minecraft client) {
        LocalPlayer player = client.player;
        if (player == null) {
            return;
        }
        boolean isTaiyuan = TaiyuanClientSupport.isLocalPlayerTaiyuan();
        TaiyuanRoleData data = isTaiyuan ? TaiyuanClientSupport.localData() : null;
        boolean possessing = data != null && data.getState() == TaiyuanRoleData.State.POSSESSING;
        boolean inRealm = data != null && data.getState() == TaiyuanRoleData.State.REALM;

        // 仅在附身中消费原版背包键，正常状态绝不吞键
        if (possessing) {
            while (client.options.keyInventory.consumeClick()) {
                if (client.screen == null || isInventoryOrShop(client.screen)) {
                    client.setScreen(new TaiyuanPossessScreen());
                }
            }
            if (isInventoryOrShop(client.screen)) {
                client.setScreen(new TaiyuanPossessScreen());
            }
        }

        // 始终排空可选的独立退出键，避免非里世界期间积压点击在进入里世界瞬间误触
        boolean exitKeyPressed = false;
        while (exitRealmKey != null && exitRealmKey.consumeClick()) {
            if (inRealm && client.screen == null && !isBlockedByExternalControl(player)) {
                exitKeyPressed = true;
            }
        }

        // 仅在附身中或里世界中抢先消费技能键 G；NORMAL / REALM_LOCK 等状态绝不碰 abilityBind
        boolean abilityPressed = false;
        if ((possessing || inRealm)
                && client.screen == null
                && !isBlockedByExternalControl(player)) {
            KeyMapping abilityBind = NoellesrolesClient.abilityBind;
            if (abilityBind != null) {
                abilityPressed = consumeAbilityBindBypassingBan(abilityBind);
            }
        }

        if (possessing && abilityPressed) {
            ClientPlayNetworking.send(new TaiyuanDetachC2S(TaiyuanDetachC2S.Action.DETACH_TO_REALM));
        } else if (inRealm && (abilityPressed || exitKeyPressed)) {
            ClientPlayNetworking.send(new TaiyuanDetachC2S(TaiyuanDetachC2S.Action.EXIT_REALM));
        }
    }

    /**
     * 抢先消费 {@code NoellesrolesClient.abilityBind} 并绕过里世界 {@code SKILL_BANED}
     * 在 {@code MobEffectKeyMixin} 中对 {@code consumeClick()} 返回值的屏蔽。
     *
     * <p>无论同一 tick 累积多少次点击都一次性清零，确保单次按键只发一条网络包。
     */
    private static boolean consumeAbilityBindBypassingBan(KeyMapping abilityBind) {
        boolean triggered = false;
        if (abilityBind instanceof KeyMappingAccessor accessor) {
            if (accessor.xiaoyu$getClickCount() > 0) {
                accessor.xiaoyu$setClickCount(0);
                triggered = true;
            }
        }
        // 兼容 multi-key-bindings 等可能将副键点击存在独立队列的模组，并清干净残余点击
        while (abilityBind.consumeClick()) {
            triggered = true;
        }
        return triggered;
    }

    /** 塔罗会议或外部时停冻结期间不越权触发脱离/退出里世界。 */
    private static boolean isBlockedByExternalControl(LocalPlayer player) {
        if (player.hasEffect(ModEffects.TAROT_ASSEMBLY)) {
            return true;
        }
        return player.hasEffect(ModEffects.TIME_STOP)
                && !TimeStopEffect.canMovePlayers.contains(player.getUUID());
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
