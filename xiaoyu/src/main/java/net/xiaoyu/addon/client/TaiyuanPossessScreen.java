package net.xiaoyu.addon.client;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.network.chat.Component;
import net.xiaoyu.addon.network.TaiyuanPossessC2S;

import java.util.List;
import java.util.UUID;

import net.xiaoyu.addon.role.state.TaiyuanRoleData;
/**
 * 附身中的「选人面板」（按 E 打开）。
 *
 * <h2>为什么不再用原版背包</h2>
 * 附身现在是真正的 {@code SPECTATOR}：旁观者打不开背包，原来画在
 * {@code LimitedInventoryScreen} 里的头像按钮就点不到了。所以附身期间改成这个独立界面，
 * 内容仍然是**已标记的玩家**（最多 3 个），点一下 = 请求切换宿主（服务端校验 + 15 秒切换 CD）。
 *
 * <p>正常状态（还没附身）仍沿用原版背包里的头像 UI —— 那条路本来就走得通，不必重写。
 */
public class TaiyuanPossessScreen extends Screen {

    public TaiyuanPossessScreen() {
        super(Component.translatable("screen.xiaoyu.taiyuan.choose"));
    }

    @Override
    protected void init() {
        var data = TaiyuanClientSupport.localData();
        if (data == null) {
            this.onClose();
            return;
        }
        List<UUID> marks = data.getMarks();
        int step = TaiyuanHeadWidget.FRAME_SIZE + 10;
        int cols = Math.max(1, Math.min(3, marks.size()));
        int rows = Math.max(1, (marks.size() + cols - 1) / cols);
        int startX = this.width / 2 - (cols * step) / 2 + 5;
        int startY = this.height / 2 - (rows * step) / 2 + 5;

        for (int i = 0; i < marks.size(); i++) {
            UUID id = marks.get(i);
            int x = startX + (i % cols) * step;
            int y = startY + (i / cols) * step;
            PlayerInfo info = this.minecraft == null || this.minecraft.getConnection() == null
                    ? null : this.minecraft.getConnection().getPlayerInfo(id);
            if (info != null) {
                this.addRenderableWidget(new TaiyuanHeadWidget(x, y, info));
            } else {
                // 目标不在客户端可见范围内（远距离附身很常见）：退化成名字按钮
                this.addRenderableWidget(Button.builder(Component.literal(shortId(id)),
                        b -> {
                            ClientPlayNetworking.send(new TaiyuanPossessC2S(id));
                            this.onClose();
                        }).bounds(x, y, 44, 20).build());
            }
        }
    }

    private static String shortId(UUID id) {
        String s = id.toString();
        return s.substring(0, 8);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        this.renderBackground(graphics, mouseX, mouseY, delta);
        super.render(graphics, mouseX, mouseY, delta);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 20, net.xiaoyu.addon.role.state.TaiyuanRoleData.MARK_COLOR);
        Component hint = Component.translatable("screen.xiaoyu.taiyuan.choose_hint");
        graphics.drawCenteredString(this.font, hint, this.width / 2, this.height - 30, 0xFF9A9A9A);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
