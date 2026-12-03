package net.xiaoyu.addon.mixin.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.xiaoyu.addon.client.TaiyuanClientSupport;
import net.xiaoyu.addon.client.TaiyuanPossessScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.Locale;

/**
 * 附身期间**禁止打开背包/商店界面**。
 *
 * <h2>为什么要在 setScreen 入口拦</h2>
 * 源 Mod 在 {@code Minecraft#handleKeybinds} 里把原版背包替换成
 * {@code LimitedInventoryScreen}（= 背包 + 角色商店），而且是**每帧开头**就换。
 * 我们之前只在客户端 tick 末尾把它替换成选人面板，实际表现是"先闪一下商店/甚至停留"。
 * 直接在 {@code setScreen} 的 HEAD 拦下来，商店根本没有机会被设置上去。
 *
 * <p>只拦「类名含 inventory / shop」的界面，且只在**本地玩家处于附身状态**时生效；
 * 正常状态、以及其它模组自己的界面完全不受影响。
 */
@Mixin(Minecraft.class)
public class NoShopWhilePossessingMixin {

    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$blockInventoryShopWhilePossessing(Screen screen, CallbackInfo ci) {
        if (screen == null || screen instanceof TaiyuanPossessScreen) {
            return;
        }
        if (!TaiyuanClientSupport.isPossessingLocal()) {
            return;
        }
        String name = screen.getClass().getName().toLowerCase(Locale.ROOT);
        if (!name.contains("inventory") && !name.contains("shop")) {
            return;
        }
        ci.cancel();
        Minecraft client = Minecraft.getInstance();
        client.setScreen(new TaiyuanPossessScreen());
    }
}
