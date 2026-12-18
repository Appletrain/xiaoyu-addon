package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.contract.client.PlayerSeat;
import com.habitrain.core.api.client.menu.InventoryShopLayoutAccess;
import io.wifi.starrailexpress.api.data.RoleData;
import io.wifi.starrailexpress.client.SREClient;
import io.wifi.starrailexpress.util.ShopEntry;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.GameType;
import net.xiaoyu.addon.network.YaqiTransformC2SPacket;
import net.xiaoyu.addon.role.state.YaqiRoleData;
import org.jetbrains.annotations.NotNull;

import java.awt.*;

/**
 * 妖姬「点头像变形」的玩家头像按钮。
 *
 * <h2>外观完全照抄源 Mod 变形者的 {@code MorphlingPlayerWidget}</h2>
 * 2026-10-16 用户反馈「头像 UI 样子不对，用变形者那样的」，所以这里逐项对齐：
 * <ul>
 * <li>底图：{@code ShopEntry.Type.POISON.getTexture()} 精灵，画在 {@code (x-7, y-7)} 处 30×30；</li>
 * <li>头像：{@code PlayerFaceRenderer.draw(context, skin, x, y, 16)}；</li>
 * <li>悬停：{@code drawShopSlotHighlight} 那套三层 fillGradient 高光 + 名字 tooltip；</li>
 * <li>下方文字：死亡显示 {@code hud.general.dead}（暗红）、**杀手同伙**显示
 *     {@code hud.general.killer_friend}（金色）。</li>
 * </ul>
 *
 * <h2>与变形者的差异</h2>
 * <ul>
 * <li>点击发的是本模组的 {@link YaqiTransformC2SPacket}，不是 {@code MorphC2SPacket}；</li>
 * <li>变形冷却显示在玩家头像上，黑雾冷却继续由官方技能 HUD 显示。</li>
 * </ul>
 */
public class YaqiPlayerHeadWidget extends Button implements com.habitrain.core.api.role.v2.client.RoleInventoryPanelSpec.LiveAvatar, PlayerSeat {
    @Override public void syncCustomSeatState() { syncSeatCooldown(); }


    /** 头像边长（像素）—— 与变形者一致。 */
    public static final int SIZE = 16;

    /** 底图精灵向四周外扩的像素（变形者同款：画在 {@code x-7, y-7}）。 */
    public static final int FRAME_PAD = 7;

    /** 底图精灵边长 = {@code SIZE + 2 * FRAME_PAD}。 */
    public static final int FRAME_SIZE = SIZE + 2 * FRAME_PAD;

    /**
     * 头像**框**的下边缘（相对屏幕的绝对 y）。
     *
     * <p>注意框比头像本身大一圈（外扩 {@link #FRAME_PAD}），
     * 所以「头像框下面」是 {@code y + SIZE + FRAME_PAD}，不是 {@code y + SIZE}。
     * 提示文字放错 7 像素就会压在框上 —— 用户 2026-10-19 反馈的正是这个问题。
     */
    public static int frameBottom(int widgetY) {
        return widgetY + SIZE + FRAME_PAD;
    }

    private final PlayerInfo info;
    private Component displayText = Component.empty();
    private int seatCooldownSeconds;

    // Core draws the adopted seat instead of calling this widget's renderWidget.
    public void syncSeatCooldown() {
        int seconds = (xiaoyu$transformCooldownTicks() + 19) / 20;
        if (seconds == seatCooldownSeconds) return;
        seatCooldownSeconds = seconds;
        InventoryShopLayoutAccess.setCustomSeatState(this, seconds == 0 ? null :
                new InventoryShopLayoutAccess.CustomSeatState(InventoryShopLayoutAccess.SeatBadgeKind.COOLDOWN,
                        Component.literal(seconds + "s"),
                        Component.translatable("hud.xiaoyu.yaoji.cooldown_short", seconds), true));
    }
    private java.util.List<net.minecraft.util.FormattedCharSequence> cachedLines = new java.util.ArrayList<>();

    public YaqiPlayerHeadWidget(int x, int y, @NotNull PlayerInfo target) {
        super(x, y, SIZE, SIZE, Component.nullToEmpty(target.getProfile().getName()),
                button -> {
                    // 客户端只负责发意图；服务端在 YaqiEvents 里做全部权威校验
                    ClientPlayNetworking.send(
                            new YaqiTransformC2SPacket(target.getProfile().getId()));
                },
                DEFAULT_NARRATION);
        this.info = target;
        refreshLabel();
    }

    /**
     * 刷新下方文字（死亡 / 杀手同伙）。
     *
     * <p>在构造时算一次、并在每次渲染前重算 —— 角色信息可能在对局中途变化
     * （变形、伪装等），变形者只在构造时算，这里做成每帧重算更稳。
     */
    private void refreshLabel() {
        // 源 Mod 用 ADVENTURE 表示"存活可交互"；其它（旁观等）视为已死亡
        if (info.getGameMode() != GameType.ADVENTURE) {
            setDisplayText(Component.translatable("hud.general.dead")
                    .withStyle(ChatFormatting.DARK_RED));
            return;
        }
        // 查验也能看见职业，只有服务端的队友标记能确认同伙关系。
        if (SREClient.gameComponent != null
                && SREClient.gameComponent.isVisibleTeammate(info.getProfile().getId())) {
            setDisplayText(Component.translatable("hud.general.killer_friend")
                    .withStyle(ChatFormatting.GOLD));
            return;
        }
        setDisplayText(Component.empty());
    }

    @Override
    protected void renderWidget(GuiGraphics context, int mouseX, int mouseY, float delta) {
        refreshLabel();

        super.renderWidget(context, mouseX, mouseY, delta);

        // 变形冷却中的头像读数（用户 2026-10-19 要求：**不要**用聊天框提示，改成头像上的灰白读条）
        int cd = xiaoyu$transformCooldownTicks();
        boolean cooling = cd > 0;

        // 底图 + 头像（坐标与变形者完全一致）；冷却中先套一层灰度，再画头像
        if (cooling) {
            // 与源 Mod 变形者一致：setColor(0.25,0.25,0.25,0.5) 把底图与头像一起压灰
            context.setColor(0.25f, 0.25f, 0.25f, 0.5f);
        }
        context.blitSprite(ShopEntry.Type.POISON.getTexture(),
                this.getX() - FRAME_PAD, this.getY() - FRAME_PAD, FRAME_SIZE, FRAME_SIZE);
        PlayerFaceRenderer.draw(context, xiaoyu$skin(), this.getX(), this.getY(), SIZE);
        if (cooling) {
            context.setColor(1f, 1f, 1f, 1f);   // 必须复位，否则会把后面所有 UI 一起染色
        }

        if (cooling) {
            xiaoyu$drawCooldownReadout(context, cd);
        }

        if (this.isHovered()) {
            drawShopSlotHighlight(context, this.getX(), this.getY(), 0);
            String name = info.getProfile().getName();
            // 冷却中把剩余秒数也塞进 tooltip，鼠标悬停能看精确值
            Component tip = cooling
                    ? Component.literal(name).append(Component.translatable(
                            "hud.xiaoyu.yaoji.cooldown_short", (cd + 19) / 20))
                    : Component.nullToEmpty(name);
            context.renderTooltip(Minecraft.getInstance().font, tip,
                    this.getX() - 4 - Minecraft.getInstance().font.width(name) / 2,
                    this.getY() - 9);
        }

        renderDisplayText(context);
    }

    /**
     * 本地玩家（妖姬）的变形剩余冷却（tick）。{@code 0} = 已就绪。
     *
     * <p>读的是 {@link YaqiRoleData} —— 它经 {@code writeToSyncNbt / readFromSyncNbt}
     * 同步到客户端，所以客户端能直接拿到剩余值，**不需要额外开一个网络包**。
     * 拿不到（非妖姬 / 未同步）时返回 0，头像按"就绪"正常显示。
     */
    private static int xiaoyu$transformCooldownTicks() {
        net.minecraft.client.player.LocalPlayer self = Minecraft.getInstance().player;
        if (self == null) {
            return 0;
        }
        try {
            YaqiRoleData data = RoleData.getNullable(YaqiRoleData.class, self);
            return data == null ? 0 : Math.max(0, data.getTransformCooldownTicks());
        } catch (Throwable t) {
            return 0;   // 同步尚未到达等情况：静默按就绪处理，绝不因为画 HUD 而崩
        }
    }

    /**
     * 在头像上画**灰白色读条** + 剩余秒数。
     *
     * <p>源 Mod 的变形者/造尸者只做「灰度 + 红色秒数」，用户这次明确要**读条**，
     * 所以在头像底边加一条随冷却回满而增长的灰白进度条（背景半透明黑），
     * 并把秒数改成白色居中 —— 整体色调与"灰白"一致。
     *
     * @param cd 剩余冷却（tick）
     */
    private void xiaoyu$drawCooldownReadout(GuiGraphics context, int cd) {
        int total = YaqiRoleData.TRANSFORM_COOLDOWN_TICKS;
        float recovered = total <= 0 ? 1f : 1f - Math.min(1f, cd / (float) total);

        // ① 头像底部的灰白读条（16×2），随冷却回复从左往右填满
        int barH = 2;
        int barY = this.getY() + SIZE - barH;
        context.fill(this.getX(), barY, this.getX() + SIZE, barY + barH, 0xAA000000);
        int filled = Math.round(SIZE * recovered);
        if (filled > 0) {
            context.fill(this.getX(), barY, this.getX() + filled, barY + barH, 0xFFE8E8E8);
        }

        // ② 剩余秒数：白色、居中压在头像上（与源 Mod 变形者同样把数字压在头像内）
        String secs = String.valueOf((cd + 19) / 20);
        Font font = Minecraft.getInstance().font;
        int textW = font.width(secs);
        int textX = this.getX() + (SIZE - textW) / 2;
        int textY = this.getY() + (SIZE - font.lineHeight) / 2 - 1;
        // 先垫一层半透明黑，保证任何皮肤上都看得清
        context.fill(textX - 1, textY - 1, textX + textW + 1, textY + font.lineHeight, 0x99000000);
        context.drawString(font, secs, textX, textY, 0xFFFFFFFF, true);
    }

    /** 与变形者同款的高光：三层 fillGradient 拼出斜角高光。 */
    private void drawShopSlotHighlight(GuiGraphics context, int x, int y, int z) {
        int color = -1862287543;
        context.fillGradient(RenderType.guiOverlay(), x, y, x + 16, y + 14, color, color, 0);
        context.fillGradient(RenderType.guiOverlay(), x, y + 14, x + 15, y + 15, color, color, 0);
        context.fillGradient(RenderType.guiOverlay(), x, y + 15, x + 14, y + 16, color, color, 0);
    }

    /**
     * 取目标玩家的皮肤贴图，**带兜底**。
     *
     * <p>变形者那边直接 {@code getSkin().texture()} 不判空；这里加一层保护 ——
     * 皮肤还没从服务端同步下来时 {@code getSkin()} 可能是 null，
     * 一旦 NPE 会直接让整个背包界面崩掉（比头像显示错更严重）。
     */
    private net.minecraft.resources.ResourceLocation xiaoyu$skin() {
        net.minecraft.client.resources.PlayerSkin skin = info.getSkin();
        if (skin != null && skin.texture() != null) {
            return skin.texture();
        }
        return net.minecraft.client.resources.DefaultPlayerSkin
                .get(info.getProfile().getId()).texture();
    }

    /**
     * 设置要显示的文本（死亡 / 杀手同伙）。
     */
    public void setDisplayText(Component text) {
        if (text != null && text.getString().equals(this.displayText.getString())) {
            return;   // 内容没变就不重算换行
        }
        this.displayText = text;
        this.cachedLines.clear();
    }

    /** 渲染头像**框**下方的文字（带半透明底衬，居中，与变形者一致的排版）。 */
    private void renderDisplayText(GuiGraphics context) {
        if (displayText == null || displayText.getString().isEmpty()) {
            return;
        }
        Font font = Minecraft.getInstance().font;
        int maxWidth = 50;
        int lineHeight = font.lineHeight + 1;
        // 从「框的下边缘」再往下 2px，而不是从「头像的下边缘」——
        // 框比头像外扩 FRAME_PAD，用 getHeight() 会让文字压在框的下边框上（用户 2026-10-19 反馈）。
        int yOffset = FRAME_PAD + 2;

        if (cachedLines.isEmpty()) {
            cachedLines = font.split(displayText, maxWidth);
        }

        int startY = this.getY() + this.getHeight() + yOffset;
        for (int i = 0; i < cachedLines.size(); i++) {
            net.minecraft.util.FormattedCharSequence line = cachedLines.get(i);
            int lineWidth = font.width(line);
            int x = this.getX() + (this.getWidth() - lineWidth) / 2;
            int y = startY + (i * lineHeight);
            context.fill(x - 2, y - 1, x + lineWidth + 2, y + font.lineHeight + 1, 0x80000000);
            context.drawString(font, line, x, y, 0xFFFFFF, true);
        }
    }

    /** 空实现：文字由 {@link #renderDisplayText} 自己画（与变形者一致）。 */
    @Override
    public void renderString(GuiGraphics context, Font textRenderer, int color) {
    }

    @Override public PlayerInfo seatInfo() { return info; }
    @Override public Component seatLabel() { return displayText; }
}
