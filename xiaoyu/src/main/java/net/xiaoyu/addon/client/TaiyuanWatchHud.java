package net.xiaoyu.addon.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.network.TaiyuanWatchS2C;

/**
 * 破解进度 HUD（对视 / 蹲守）。
 *
 * <p>屏幕正中央偏下（准星下方）一条进度条 +「对视 4.2 / 10 秒」标签。
 * 数据来自服务端 {@link TaiyuanWatchS2C}，每 5 tick 一包；两包之间按 50ms/tick 本地插值，
 * 所以读数连续、不会一格一格跳。
 *
 * <p>为什么放在准星下方而不是行动栏：对视要**盯着人**，视线本来就在屏幕中央；
 * 进度条放在那里不用低头，也不会被物品栏挡。
 */
public final class TaiyuanWatchHud {

    /** 最后一次收到更新的时间；超过这个时长没更新就自动隐藏（防止断线/切维度后残留）。 */
    private static final long STALE_MS = 900L;
    private static final int BAR_W = 132;
    private static final int BAR_H = 5;

    private static int kind = -1;
    private static int rawTicks;
    private static int totalTicks;
    private static long updatedAt;

    private TaiyuanWatchHud() {
    }

    /** 客户端入口：注册接收器 + HUD。 */
    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(TaiyuanWatchS2C.ID, (payload, context) ->
                context.client().execute(() -> update(payload.kind(), payload.ticks(), payload.total())));
        HudRenderCallback.EVENT.register((graphics, deltaTracker) -> render(graphics));
    }

    private static void update(int newKind, int ticks, int total) {
        kind = newKind;
        rawTicks = ticks;
        totalTicks = total;
        updatedAt = System.currentTimeMillis();
    }

    private static void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui) {
            return;
        }
        long now = System.currentTimeMillis();
        if (kind < 0 || now - updatedAt > STALE_MS) {
            return;
        }
        // 两包之间本地插值：服务端每 5 tick 推一次，按 50ms/tick 平滑亚 tick 递减
        float ticks = Math.max(0.0F, rawTicks - (now - updatedAt) / 50.0F);
        if (ticks <= 0.0F || totalTicks <= 0) {
            return;
        }
        float ratio = Math.min(1.0F, ticks / (float) totalTicks);
        boolean eye = kind == TaiyuanWatchS2C.EYE;
        int color = eye ? 0xFF66D9E8 : 0xFFE0A84B;

        int x = (minecraft.getWindow().getGuiScaledWidth() - BAR_W) / 2;
        int y = (int) (minecraft.getWindow().getGuiScaledHeight() * 0.58f);

        Component label = Component.translatable(
                eye ? "hud.xiaoyu.watch.eye" : "hud.xiaoyu.watch.crouch",
                String.format(java.util.Locale.ROOT, "%.1f", ticks / 20.0f),
                String.format(java.util.Locale.ROOT, "%.1f", totalTicks / 20.0f));
        int lw = minecraft.font.width(label);
        graphics.drawString(minecraft.font, label, x + (BAR_W - lw) / 2, y - 11,
                color, true);

        // 背板 + 边框 + 填充
        graphics.fill(x - 1, y - 1, x + BAR_W + 1, y + BAR_H + 1, 0xCC0E0A14);
        graphics.fill(x, y, x + BAR_W, y + BAR_H, 0x88000000);
        graphics.fill(x, y, x + Math.round(BAR_W * ratio), y + BAR_H, color);
    }

    /** 便于其它 HUD 判断"中央是否被占着"（目前没有调用方，保留给后续 UI 协调）。 */
    public static boolean isActive() {
        return kind >= 0 && System.currentTimeMillis() - updatedAt <= STALE_MS;
    }

    /** 聊天栏提示用的格式（保留给调试）。 */
    public static Component debugText() {
        return Component.literal("watch kind=" + kind + " ticks=" + rawTicks + "/" + totalTicks)
                .withStyle(ChatFormatting.GRAY);
    }
}
