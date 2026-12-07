package net.xiaoyu.addon.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.xiaoyu.addon.network.TaiyuanFxS2C;

/**
 * 瞬间特效 HUD（目前只有「替抗」）。
 *
 * <p>表现：屏幕四周一圈金色描边 + 中央「替 抗」两个大字，850ms 内淡出。
 * 用 ARGB 的 alpha 做淡出，不给客户端留状态、不挡视线、也不和原版 title 抢位置。
 */
public final class TaiyuanFxHud {

    private static final long DURATION_MS = 850L;

    private static int kind = -1;
    private static long startedAt;

    private TaiyuanFxHud() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(TaiyuanFxS2C.ID, (payload, context) ->
                context.client().execute(() -> {
                    kind = payload.kind();
                    startedAt = System.currentTimeMillis();
                }));
        HudRenderCallback.EVENT.register((graphics, deltaTracker) -> render(graphics));
    }

    private static void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui || kind < 0) {
            return;
        }
        long elapsed = System.currentTimeMillis() - startedAt;
        if (elapsed > DURATION_MS) {
            kind = -1;
            return;
        }
        float progress = elapsed / (float) DURATION_MS;
        float alpha = 1f - progress;                 // 线性淡出
        int a = (int) (0xC0 * alpha) << 24;
        int gold = a | 0xE8B44B;
        int w = minecraft.getWindow().getGuiScaledWidth();
        int h = minecraft.getWindow().getGuiScaledHeight();

        // 边框：随时间变粗一点，像"被震了一下"
        int t = 2 + (int) (progress * 3f);
        graphics.fill(0, 0, w, t, gold);
        graphics.fill(0, h - t, w, h, gold);
        graphics.fill(0, 0, t, h, gold);
        graphics.fill(w - t, 0, w, h, gold);

        if (kind == TaiyuanFxS2C.ABSORB) {
            Component text = Component.translatable("hud.xiaoyu.taiyuan.absorb_flash");
            float scale = 1.15f + progress * 0.2f;
            var font = minecraft.font;
            int textW = font.width(text);
            graphics.pose().pushPose();
            graphics.pose().translate(w / 2f, h * 0.44f, 0);
            graphics.pose().scale(scale, scale, 1f);
            graphics.drawString(font, text, -textW / 2, 0, gold, true);
            graphics.pose().popPose();
        }
    }
}
