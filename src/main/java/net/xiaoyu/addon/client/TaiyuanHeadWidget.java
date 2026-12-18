package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.contract.client.PlayerSeat;
import io.wifi.starrailexpress.util.ShopEntry;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import net.xiaoyu.addon.role.state.TaiyuanRoleData;
/**
 * 太渊上卿的「背包头像」按钮 —— 点击请求附身该玩家。
 *
 * <p>外观复用妖姬那套（{@code POISON} 精灵外扩 7px + 16px 头像），
 * 与源 Mod 的变形者 / 阿蒙保持一致，不再另画一套。
 *
 * <p>与妖姬的区别：这里只显示**已标记**的玩家（由 {@link TaiyuanInventoryMixin} 过滤），
 * 并且切换宿主有 15 秒冷却 —— 冷却中头像压灰、点击由服务端拒绝。
 */
public class TaiyuanHeadWidget extends Button implements PlayerSeat {

    public static final int SIZE = 16;
    public static final int FRAME_PAD = 7;
    public static final int FRAME_SIZE = SIZE + 2 * FRAME_PAD;

    private final PlayerInfo info;

    public TaiyuanHeadWidget(int x, int y, @NotNull PlayerInfo target) {
        super(x, y, SIZE, SIZE, Component.nullToEmpty(target.getProfile().getName()),
                button -> {
                    if (Minecraft.getInstance().player == null) {
                        return;
                    }
                    ClientPlayNetworking.send(
                            new net.xiaoyu.addon.network.TaiyuanPossessC2S(
                                    target.getProfile().getId()));
                    // 选人面板里点完就关掉（原版背包里点则不动，背包由玩家自己关）
                    if (Minecraft.getInstance().screen instanceof TaiyuanPossessScreen) {
                        Minecraft.getInstance().setScreen(null);
                    }
                },
                DEFAULT_NARRATION);
        this.info = target;
    }

    public static int frameBottom(int widgetY) {
        return widgetY + SIZE + FRAME_PAD;
    }

    @Override
    protected void renderWidget(GuiGraphics context, int mouseX, int mouseY, float delta) {
        super.renderWidget(context, mouseX, mouseY, delta);

        var data = TaiyuanClientSupport.localData();
        boolean isCurrent = data != null && info.getProfile().getId().equals(data.getPossessTarget());
        boolean cooling = data != null && data.getState() == net.xiaoyu.addon.role.state.TaiyuanRoleData.State.POSSESSING
                && !data.isSwitchReady();

        if (cooling) {
            context.setColor(0.35f, 0.35f, 0.35f, 0.6f);
        }
        context.blitSprite(ShopEntry.Type.POISON.getTexture(),
                this.getX() - FRAME_PAD, this.getY() - FRAME_PAD, FRAME_SIZE, FRAME_SIZE);
        PlayerFaceRenderer.draw(context, skin(), this.getX(), this.getY(), SIZE);
        if (cooling) {
            context.setColor(1f, 1f, 1f, 1f);
        }

        if (isCurrent) {
            // 当前附身目标：左下人字形标记，避免和"冷却灰"混淆
            context.fill(this.getX() - FRAME_PAD, this.getY() - FRAME_PAD,
                    this.getX() - FRAME_PAD + 3, this.getY() + FRAME_SIZE - FRAME_PAD, net.xiaoyu.addon.role.state.TaiyuanRoleData.MARK_COLOR);
        }

        // 冷却中：头像正中叠一个剩余秒数（妖姬同款做法），不用再猜"为什么点了没反应"
        if (cooling) {
            int secs = Math.max(1, (data.getSwitchCooldownTicks() + 19) / 20);
            Component cd = Component.translatable("hud.xiaoyu.taiyuan.cd_seconds", secs);
            var font = Minecraft.getInstance().font;
            context.pose().pushPose();
            context.pose().translate(this.getX(), this.getY(), 0);
            context.pose().scale(0.7f, 0.7f, 1f);
            int textW = font.width(cd);
            context.drawString(font, cd, (int) ((SIZE / 0.7f - textW) / 2f),
                    (int) ((SIZE / 0.7f - font.lineHeight) / 2f), 0xFFFFFFFF, true);
            context.pose().popPose();
        }

        if (this.isHovered()) {
            context.fillGradient(net.minecraft.client.renderer.RenderType.guiOverlay(),
                    this.getX(), this.getY(), this.getX() + 16, this.getY() + 16,
                    -1862287543, -1862287543, 0);
            Component tip = Component.literal(info.getProfile().getName());
            if (isCurrent) {
                tip = tip.copy().append(Component.translatable("hud.xiaoyu.taiyuan.current")
                        .withStyle(ChatFormatting.LIGHT_PURPLE));
            }
            context.renderTooltip(Minecraft.getInstance().font, tip,
                    this.getX() - 4 - Minecraft.getInstance().font.width(tip) / 2,
                    this.getY() - 9);
        }
    }

    private ResourceLocation skin() {
        var s = info.getSkin();
        if (s != null && s.texture() != null) {
            return s.texture();
        }
        return net.minecraft.client.resources.DefaultPlayerSkin
                .get(info.getProfile().getId()).texture();
    }

    @Override
    public void renderString(GuiGraphics context, net.minecraft.client.gui.Font font, int color) {
        // 文字由 tooltip 负责
    }

    @Override public PlayerInfo seatInfo() { return info; }
}
