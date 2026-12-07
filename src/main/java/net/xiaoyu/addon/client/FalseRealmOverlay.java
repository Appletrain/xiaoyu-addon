package net.xiaoyu.addon.client;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.xiaoyu.addon.network.FalseRealmFxS2C;

/**
 * 假世真界 · 倒带遮罩（灰色窗口）。
 *
 * <p>用户定案（2026-10-31）：「给玩家加一个灰色的窗口，看起来更有感觉些」。
 * 所以不是压黑，是**灰色**：一层灰雾 + 四周暗角 + 一圈窗框 + 一条自下往上扫的扫描线，
 * 读起来像「隔着一段旧录像往回倒」，而不是「屏幕坏了」。
 *
 * <h2>为什么是纯客户端倒计时</h2>
 * 服务端倒带是 100 tick（5 秒）的逐 tick 传送，遮罩只要跟着这段时间走即可。
 * 客户端自己数 tick，服务端自然结束时补一个 {@link FalseRealmFxS2C#DONE} 让淡出播完；
 * 被打断（开会/回合结束）补 {@link FalseRealmFxS2C#STOP} 立刻收掉，
 * 这样即使中途丢包，遮罩最多多留 5 秒，不会永久卡在屏幕上。
 *
 * <p>所有颜色都用 ARGB 直接给 alpha，不依赖 shader、不加渲染层，也不碰任何屏幕状态。
 */
public final class FalseRealmOverlay {

    /** 整体灰雾（灰而不是黑，峰值 alpha 约 0.44）。 */
    private static final int WASH_RGB = 0x9AA0A6;
    private static final float WASH_ALPHA = 0.44f;
    /** 窗框颜色与尺寸。 */
    private static final int FRAME_RGB = 0xC8CDD2;
    private static final int FRAME_INSET = 16;
    private static final int FRAME_THICKNESS = 2;
    private static final int CORNER_LENGTH = 26;
    private static final int CORNER_THICKNESS = 3;

    private static int ticksLeft;
    private static int total;

    private FalseRealmOverlay() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(FalseRealmFxS2C.ID, (payload, context) ->
                context.client().execute(() -> {
                    if (payload.phase() == FalseRealmFxS2C.START) {
                        total = Math.max(1, payload.ticks());
                        ticksLeft = total;
                    } else {
                        // STOP（打断）与 DONE（自然结束）都只是不再推进，由下面的 fade 逻辑收尾
                        ticksLeft = Math.min(ticksLeft, Math.max(1, total / 5));
                    }
                }));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (ticksLeft > 0) {
                ticksLeft--;
            }
        });
        HudRenderCallback.EVENT.register((graphics, deltaTracker) -> render(graphics));
    }

    private static void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui || ticksLeft <= 0 || total <= 0) {
            return;
        }
        int w = minecraft.getWindow().getGuiScaledWidth();
        int h = minecraft.getWindow().getGuiScaledHeight();
        // progress：0 = 刚开始倒带，1 = 结束
        float progress = 1f - ticksLeft / (float) total;
        // 淡入 8%、淡出 20%，中段满强度；这样「啪一下全灰」不会吓人
        float fade = Math.min(1f, Math.min(progress / 0.08f, (1f - progress) / 0.2f));
        if (fade <= 0f) {
            return;
        }
        // 旧录像的轻微闪烁：不改变整体亮度太多，只让灰雾呼吸
        float flicker = 0.94f + 0.06f * (float) Math.sin(System.currentTimeMillis() / 47.0);

        // ① 灰雾
        graphics.fill(0, 0, w, h, argb(WASH_ALPHA * fade * flicker, WASH_RGB));

        // ② 四周暗角：四条边各 10 段，越靠边越暗（比整块压黑更像镜头）
        drawVignette(graphics, w, h, fade);

        // ③ 窗框：两道细线 + 四角刻线
        drawWindowFrame(graphics, w, h, fade);

        // ④ 扫描线：自下而上，模拟磁带往回卷
        int scanY = (int) (h * (1f - progress * 1.15f));
        if (scanY > -4 && scanY < h) {
            int scanAlpha = (int) (0x2C * fade * flicker);
            graphics.fill(0, scanY, w, scanY + 2, argb(scanAlpha / 255f, 0xFFFFFF));
            graphics.fill(0, scanY + 2, w, scanY + 4, argb(scanAlpha / 510f, 0xFFFFFF));
        }

        // ⑤ 右侧进度条：一眼看出「倒到哪了」，位置贴着窗框内侧
        drawProgressBar(graphics, w, h, progress, fade);
    }

    private static void drawVignette(GuiGraphics graphics, int w, int h, float fade) {
        int steps = 10;
        int depth = Math.max(24, h / 6);
        for (int i = 0; i < steps; i++) {
            float t = (i + 1) / (float) steps;
            int band = depth / steps + 1;
            float alpha = 0.5f * (1f - t) * fade;
            int color = argb(alpha, 0x000000);
            int top = i * band;
            graphics.fill(0, top, w, top + band, color);                        // 上
            graphics.fill(0, h - top - band, w, h - top, color);                // 下
            graphics.fill(top, 0, top + band, h, color);                        // 左
            graphics.fill(w - top - band, 0, w - top, h, color);                // 右
        }
    }

    private static void drawWindowFrame(GuiGraphics graphics, int w, int h, float fade) {
        int x1 = FRAME_INSET;
        int y1 = FRAME_INSET;
        int x2 = w - FRAME_INSET;
        int y2 = h - FRAME_INSET;
        int outer = argb(0.70f * fade, FRAME_RGB);
        int inner = argb(0.28f * fade, FRAME_RGB);

        // 外框
        graphics.fill(x1, y1, x2, y1 + FRAME_THICKNESS, outer);
        graphics.fill(x1, y2 - FRAME_THICKNESS, x2, y2, outer);
        graphics.fill(x1, y1, x1 + FRAME_THICKNESS, y2, outer);
        graphics.fill(x2 - FRAME_THICKNESS, y1, x2, y2, outer);

        // 内框（往内退 4 格，细 1 格，做出"双层窗"）
        int in = 5;
        int ix1 = x1 + in;
        int iy1 = y1 + in;
        int ix2 = x2 - in;
        int iy2 = y2 - in;
        graphics.fill(ix1, iy1, ix2, iy1 + 1, inner);
        graphics.fill(ix1, iy2 - 1, ix2, iy2, inner);
        graphics.fill(ix1, iy1, ix1 + 1, iy2, inner);
        graphics.fill(ix2 - 1, iy1, ix2, iy2, inner);

        // 四角刻线：像取景框的角标
        int corners = argb(0.9f * fade, FRAME_RGB);
        // 左上
        graphics.fill(x1, y1, x1 + CORNER_LENGTH, y1 + CORNER_THICKNESS, corners);
        graphics.fill(x1, y1, x1 + CORNER_THICKNESS, y1 + CORNER_LENGTH, corners);
        // 右上
        graphics.fill(x2 - CORNER_LENGTH, y1, x2, y1 + CORNER_THICKNESS, corners);
        graphics.fill(x2 - CORNER_THICKNESS, y1, x2, y1 + CORNER_LENGTH, corners);
        // 左下
        graphics.fill(x1, y2 - CORNER_THICKNESS, x1 + CORNER_LENGTH, y2, corners);
        graphics.fill(x1, y2 - CORNER_LENGTH, x1 + CORNER_THICKNESS, y2, corners);
        // 右下
        graphics.fill(x2 - CORNER_LENGTH, y2 - CORNER_THICKNESS, x2, y2, corners);
        graphics.fill(x2 - CORNER_THICKNESS, y2 - CORNER_LENGTH, x2, y2, corners);
    }

    private static void drawProgressBar(GuiGraphics graphics, int w, int h, float progress, float fade) {
        int barW = 2;
        int trackX = w - FRAME_INSET - 6;
        int top = FRAME_INSET + CORNER_LENGTH + 8;
        int bottom = h - FRAME_INSET - CORNER_LENGTH - 8;
        if (bottom <= top) {
            return;
        }
        graphics.fill(trackX, top, trackX + barW, bottom, argb(0.18f * fade, FRAME_RGB));
        int filled = (int) ((bottom - top) * Math.min(1f, progress));
        // 倒带是往回走：进度条从下往上填
        graphics.fill(trackX, bottom - filled, trackX + barW, bottom, argb(0.85f * fade, FRAME_RGB));
    }

    private static int argb(float alpha, int rgb) {
        int a = Math.max(0, Math.min(255, (int) (alpha * 255f)));
        return (a << 24) | (rgb & 0xFFFFFF);
    }
}
