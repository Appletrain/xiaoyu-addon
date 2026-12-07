package net.xiaoyu.addon.client;

import com.mojang.math.Axis;
import io.wifi.starrailexpress.api.data.RoleData;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.state.ChanghongXianRoleData;

/**
 * 【日月转轮】的屏幕上方旋转时钟 HUD（纯客户端）。
 *
 * 何时显示：{@link ChanghongXianRoleData#isMoonSunWindowActive()} 为真时 ——
 * 也就是长虹仙按下技能键（G）之后的 **20 秒窗口**内。
 * 这个窗口同时是「黑灯阵亡 → 破暗之光」判定的条件一，所以时钟既是表现也是提示：
 * 刻度环还在走 = 你还处在"献祭窗口"里。
 *
 * 表现（2026-09-15 用户要求「炫酷一些，时钟转一圈刚好效果结束」后重做）：
 * <ul>
 * <li>表盘贴图 {@code xiaoyu:textures/gui/moon_sun_clock.png}（192×192，按用户给的参考照片重画：
 * 金色珠串花边 + 象牙白盘面 + 黑色罗马数字 I–XII + 中央暗纹 + 分钟刻度轨；由
 * {@code tools/gen_moon_sun_clock.ps1} 程序化生成，不引外部素材）；</li>
 * <li><b>24 格刻度环</b>：走一格点一格，走满一圈（360°）= 窗口结束；</li>
 * <li><b>外圈脉冲光环</b>：越接近结束越亮，颜色随进度「青晶 → 赤霞」渐变
 * （与仙弓灵矢的拖尾同一个调色板：{@code #7DF3FF} / {@code #C2452E}）；</li>
 * <li><b>指针</b>（2026-09-15 按同一张参考照片换的样式）：黑色叶形指针（根部略宽、梢部收细，
 * 轴心背面带一小截配重）+ <b>金色轴心圆帽</b> —— 角度 = 进度 × 360°，<b>正好一圈 = 20 秒</b>；</li>
 * <li>表盘下方补一个与指针同色的<b>剩余秒数</b>，便于读时间。</li>
 * </ul>
 *
 * 时间基准（沿用本工程既定的做法：HUD 由**同步 tick** 驱动，不按帧计数）：
 * 服务端每 10 tick 同步一次 {@code MoonSunWindowTicks} 权威值，这里把它当**锚点**，
 * 锚点之间用真实时间推进（50 ms = 1 tick）做平滑 ——
 * 既不会在同步点之间冻住不动，也不受帧率影响（帧率低也不会变慢）。
 */
public final class XiaoyuHudRenderer {

    /** 表盘贴图（192×192，HUD 上按 {@link #SIZE} 缩放绘制） */
    public static final ResourceLocation CLOCK_TEXTURE = XiaoyuAddon.id("textures/gui/moon_sun_clock.png");

    /**
     * 表盘边长（GUI 像素）。2026-09-15：48 → 64 —— 用户要求换成带罗马数字的参考图，
     * 48 px 下数字根本糊成一团，放大到 64 才能读出来（贴图同步提到 192，3:1 缩放后依然锐利）。
     */
    private static final int SIZE = 64;

    /** 距屏幕顶部的边距 */
    private static final int TOP_MARGIN = 8;

    /** 刻度环半径（像素）—— 落在罗马数字内侧的空白处（48 px 时代按比例放大而来） */
    private static final float RING_RADIUS = 19.0F;

    /** 脉冲光环半径（像素）—— 贴近表盘内缘（金色花边内侧） */
    private static final float GLOW_RADIUS = 30.0F;

    /** 刻度数量：24 格 × 15° = 一整圈 */
    private static final int TICKS = 24;

    /** 指针长度（像素）—— 与参考图一样：梢部伸到罗马数字内缘 */
    private static final int HAND_LENGTH = SIZE / 2 - 8;

    /** 指针主体墨色（参考图那种近黑针身，在象牙盘面上对比最清楚） */
    private static final int HAND_INK = 0xFF17140F;

    /** 指针轴心金盖（参考图中心那个金色小圆帽） */
    private static final int HAND_CAP = 0xFFFFD75E;

    /** 指针叶形根部半宽（参考图针身在靠近轴心处略鼓） */
    private static final int HAND_LEAF_HALF = 2;

    /** 指针细杆半宽 */
    private static final int HAND_SHAFT_HALF = 1;

    /** 指针轴心背面的配重尾长度（参考图针尾那一小截） */
    private static final int HAND_TAIL = 5;

    /** 刻度起始角：12 点方向（屏幕坐标 Y 轴向下，故 -90° 朝上） */
    private static final float START_ANGLE_DEG = -90.0F;

    /** 进度色起点：青晶（同灵矢拖尾） */
    private static final int ARC_NEAR_RGB = 0x7DF3FF;

    /** 进度色终点：赤霞（同灵矢拖尾） */
    private static final int ARC_FAR_RGB = 0xC2452E;

    /** 未点亮的刻度底色（暗金，带透明度） */
    private static final int TICK_IDLE = 0x33FFD75E;

    /** 一秒 = 20 tick 的毫秒数：锚点之间按真实时间平滑，不用帧计数 */
    private static final double MILLIS_PER_TICK = 50.0D;

    /** 同步锚点：服务端给的剩余 tick，以及它在本地对应的时刻（nanos） */
    private static int anchoredTicks = -1;
    private static long anchorNanos = 0L;

    private XiaoyuHudRenderer() {
    }

    public static void register() {
        HudRenderCallback.EVENT.register((guiGraphics, deltaTracker) -> render(guiGraphics));
        XiaoyuAddon.LOGGER.info("[xiaoyu] HUD 注册完成: 【日月转轮】屏幕上方旋转时钟（{}px 罗马数字表盘 + 24 格刻度环 + 叶形指针，一圈 = 窗口结束）", SIZE);
    }

    private static void render(GuiGraphics guiGraphics) {
        Minecraft client = Minecraft.getInstance();
        if (client.player == null || client.level == null || client.options.hideGui) {
            resetAnchor();
            return;
        }

        ChanghongXianRoleData data = RoleData.getNullable(ChanghongXianRoleData.class, client.player);
        if (data == null || !data.isMoonSunWindowActive()) {
            resetAnchor();
            return;
        }

        float remaining = smoothRemainingTicks(data.getMoonSunWindowTicks());
        float progress = clamp01(1.0F - remaining / (float) ChanghongXianRoleData.MOON_SUN_WINDOW_TICKS);

        int centreX = client.getWindow().getGuiScaledWidth() / 2;
        int centreY = TOP_MARGIN + SIZE / 2;

        // ① 金色表盘
        guiGraphics.blit(CLOCK_TEXTURE, centreX - SIZE / 2, centreY - SIZE / 2, 0, 0, SIZE, SIZE, SIZE, SIZE);

        // ② 外圈脉冲光环：随时间呼吸，且进度越靠近结束越亮（透明度 30 → 110）
        double breath = Math.sin((ChanghongXianRoleData.MOON_SUN_WINDOW_TICKS - remaining) * 0.35D);
        int glowAlpha = (int) Math.round(30.0D + 20.0D * (breath * 0.5D + 0.5D) + 60.0D * progress);
        drawRing(guiGraphics, centreX, centreY, GLOW_RADIUS, TICKS, withAlpha(ARC_NEAR_RGB, ARC_FAR_RGB, progress, glowAlpha), 1);

        // ③ 刻度环：走过的刻度点亮（青 → 赤渐变），未走的留暗金底
        int litTicks = (int) Math.ceil(progress * (float) TICKS);
        for (int i = 0; i < TICKS; i++) {
            boolean lit = i < litTicks;
            float angle = START_ANGLE_DEG + 360.0F * (float) i / (float) TICKS;
            int colour = lit ? withAlpha(ARC_NEAR_RGB, ARC_FAR_RGB, (float) i / (float) TICKS, 0xF0) : TICK_IDLE;
            int half = lit ? 2 : 1;
            int x = centreX + (int) Math.round(Math.cos(Math.toRadians(angle)) * RING_RADIUS);
            int y = centreY + (int) Math.round(Math.sin(Math.toRadians(angle)) * RING_RADIUS);
            guiGraphics.fill(x - half, y - half, x + half + 1, y + half + 1, colour);
        }

        // ④ 指针（参考图样式）：黑色叶形针身（梢部收细到 1 px）+ 轴心背面配重 + 金色圆帽。
        //    角度由进度决定 —— 走满 360° 刚好是窗口结束的那一刻。
        guiGraphics.pose().pushPose();
        guiGraphics.pose().translate(centreX, centreY, 0.0F);
        guiGraphics.pose().mulPose(Axis.ZP.rotationDegrees(progress * 360.0F));
        // 轴心背面的配重尾
        guiGraphics.fill(-HAND_SHAFT_HALF - 1, 1, HAND_SHAFT_HALF + 1, HAND_TAIL, HAND_INK);
        // 叶形根部 → 细杆 → 尖端（三段递细，最后 1 px 收成针尖）
        guiGraphics.fill(-HAND_LEAF_HALF, -HAND_LENGTH / 3, HAND_LEAF_HALF + 1, 2, HAND_INK);
        guiGraphics.fill(-HAND_SHAFT_HALF, -HAND_LENGTH * 2 / 3, HAND_SHAFT_HALF + 1, -HAND_LENGTH / 3 + 1, HAND_INK);
        guiGraphics.fill(-HAND_SHAFT_HALF, -HAND_LENGTH, HAND_SHAFT_HALF + 1, -HAND_LENGTH * 2 / 3 + 1, HAND_INK);
        guiGraphics.fill(0, -HAND_LENGTH - 2, 1, -HAND_LENGTH + 1, HAND_INK);
        // 金色轴心圆帽（三轮近似圆）
        guiGraphics.fill(-2, -1, 3, 2, HAND_CAP);
        guiGraphics.fill(-1, -2, 2, 3, HAND_CAP);
        guiGraphics.pose().popPose();

        // ⑤ 剩余秒数（与指针/刻度同色，画在表盘正下方）
        int seconds = Math.max(0, (int) Math.ceil(remaining / 20.0F));
        guiGraphics.drawCenteredString(client.font, seconds + "s",
                centreX, centreY + SIZE / 2 + 2, withAlpha(ARC_NEAR_RGB, ARC_FAR_RGB, progress, 0xFF));
    }

    /** 窗口结束/换维度/隐藏 GUI 时丢弃锚点，下次窗口开启重新对齐权威值。 */
    private static void resetAnchor() {
        anchoredTicks = -1;
        anchorNanos = 0L;
    }

    /**
     * 估算当前剩余 tick：同步值当锚点（每 10 tick 一次权威值），锚点之间按**真实时间**推进。
     *
     * @param syncedTicks 客户端当前读到的同步剩余 tick（权威值）
     */
    private static float smoothRemainingTicks(int syncedTicks) {
        long now = System.nanoTime();
        if (syncedTicks != anchoredTicks) {
            anchoredTicks = syncedTicks;
            anchorNanos = now;
            return syncedTicks;
        }
        double sinceTicks = (now - anchorNanos) / (MILLIS_PER_TICK * 1_000_000.0D);
        return (float) Math.max(0.0D, (double) anchoredTicks - sinceTicks);
    }

    /** 沿圆均匀画一圈小方块（光环/刻度共用）。 */
    private static void drawRing(GuiGraphics guiGraphics, int centreX, int centreY, float radius,
            int count, int colour, int half) {
        for (int i = 0; i < count; i++) {
            double angle = Math.toRadians(START_ANGLE_DEG + 360.0D * i / count);
            int x = centreX + (int) Math.round(Math.cos(angle) * radius);
            int y = centreY + (int) Math.round(Math.sin(angle) * radius);
            guiGraphics.fill(x - half, y - half, x + half + 1, y + half + 1, colour);
        }
    }

    private static float clamp01(float value) {
        if (value < 0.0F) {
            return 0.0F;
        }
        return value > 1.0F ? 1.0F : value;
    }

    /**
     * 两个 RGB 之间线性插值并套上透明度。
     *
     * @param fromRgb 起点颜色（0xRRGGBB，忽略其 alpha）
     * @param toRgb   终点颜色（0xRRGGBB）
     * @param t       进度（0 → from，1 → to；自动夹在 [0,1]）
     * @param alpha   目标透明度 0-255
     */
    private static int withAlpha(int fromRgb, int toRgb, float t, int alpha) {
        float f = clamp01(t);
        int r = (int) Math.round(((fromRgb >>> 16) & 0xFF) * (1.0F - f) + ((toRgb >>> 16) & 0xFF) * f);
        int g = (int) Math.round(((fromRgb >>> 8) & 0xFF) * (1.0F - f) + ((toRgb >>> 8) & 0xFF) * f);
        int b = (int) Math.round((fromRgb & 0xFF) * (1.0F - f) + (toRgb & 0xFF) * f);
        int a = Math.max(0, Math.min(255, alpha));
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
