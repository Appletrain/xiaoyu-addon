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
import net.xiaoyu.addon.network.JiuhuBindC2S;
import org.jetbrains.annotations.NotNull;

/**
 * 酒狐「按 E 打开背包后，点头像选主人」的头像按钮（界面注入见
 * {@code InventoryPlayerGridMixin}）。
 *
 * <p>为什么不做成独立面板：用户 m02155 明确「正常按 E 是打开背包的，看太渊」——
 * 太渊的选人就是画在源 Mod 的背包界面里，酒狐照同一套走，E 不再被抢。
 *
 * <p>只有**喂过自己**的玩家才出现在这里（服务端还会再校验一次「刷到吃/喝任务」与
 * 「还没认主」），所以这里不做灰化处理，点了没反应就是服务端拒绝。
 */
public class JiuhuHeadWidget extends Button implements PlayerSeat {

    public static final int SIZE = 16;
    public static final int FRAME_PAD = 7;
    public static final int FRAME_SIZE = SIZE + 2 * FRAME_PAD;

    private final PlayerInfo info;

    public JiuhuHeadWidget(int x, int y, @NotNull PlayerInfo target) {
        super(x, y, SIZE, SIZE, Component.nullToEmpty(target.getProfile().getName()),
                button -> {
                    if (Minecraft.getInstance().player == null) {
                        return;
                    }
                    ClientPlayNetworking.send(new JiuhuBindC2S(target.getProfile().getId()));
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

        var data = JiuhuClientSupport.localData();
        boolean isMaster = data != null && data.hasMaster()
                && info.getProfile().getId().equals(data.getMaster());

        // 已认主：头像压成金色调 + 左侧金边，表示「这就是主人，不能再换」
        if (isMaster) {
            context.setColor(1.0f, 0.85f, 0.45f, 1.0f);
        }
        context.blitSprite(ShopEntry.Type.POISON.getTexture(),
                this.getX() - FRAME_PAD, this.getY() - FRAME_PAD, FRAME_SIZE, FRAME_SIZE);
        PlayerFaceRenderer.draw(context, skin(), this.getX(), this.getY(), SIZE);
        if (isMaster) {
            context.setColor(1f, 1f, 1f, 1f);
            context.fill(this.getX() - FRAME_PAD, this.getY() - FRAME_PAD,
                    this.getX() - FRAME_PAD + 3, this.getY() + FRAME_SIZE - FRAME_PAD, 0xFFFFC24B);
        }

        if (this.isHovered()) {
            Component tip = Component.literal(info.getProfile().getName());
            if (isMaster) {
                tip = tip.copy().append(Component.translatable("hud.xiaoyu.jiuhu.current_master")
                        .withStyle(ChatFormatting.GOLD));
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
