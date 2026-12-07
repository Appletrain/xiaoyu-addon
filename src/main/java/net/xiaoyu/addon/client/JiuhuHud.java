package net.xiaoyu.addon.client;

import io.wifi.starrailexpress.api.data.RoleData;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.state.JiuhuRoleData;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;

/**
 * 酒狐的好感度 HUD：粉色小爱心 + 「好感度 x/5」。
 *
 * <p>用户 2026-11-30 定案：爱心图标 + 后面跟「好感度 多少/5」，连字一起做成粉色。
 *
 * <p>位置放在底部中间（快捷栏与经验条之上），与 {@link TaiyuanHud} 同一档；
 * 太渊的卡片只在太渊/游魂时画，两个角色不会同时出现，所以不会撞。
 *
 * <p>为什么只画给自己看：好感度是「这只酒狐与主人之间」的私有数值，
 * 主人那边用聊天栏/提示就够了，没必要让全场都知道别人的好感度。
 */
public final class JiuhuHud {

    /** 粉色小爱心（9×9，程序化生成，见 tools/gen_jiuhu_heart.ps1）。 */
    private static final ResourceLocation HEART =
            XiaoyuAddon.id("textures/gui/jiuhu_heart.png");
    private static final int HEART_SIZE = 9;
    private static final int GAP = 4;
    /** 粉色文字（与爱心同色系，用户要求「这几个字也是粉色的」）。 */
    private static final int TEXT_COLOR = 0xFFFF7FB6;
    /** 底边距（快捷栏 + 经验条之上），与 TaiyuanHud 保持一致。 */
    private static final int BOTTOM_INSET = 58;

    private JiuhuHud() {
    }

    public static void register() {
        HudRenderCallback.EVENT.register((graphics, deltaTracker) -> render(graphics));
    }

    private static void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null || minecraft.options.hideGui) {
            return;
        }
        if (!JiuhuRoles.isJiuhu(minecraft.player)) {
            return;
        }
        JiuhuRoleData data = RoleData.getNullable(JiuhuRoleData.class, minecraft.player);
        if (data == null) {
            return;
        }
        int favor = Math.max(0, Math.min(JiuhuRoleData.MAX_FAVORABILITY, data.getFavorability()));
        Component text = Component.translatable("hud.xiaoyu.jiuhu.favorability", favor,
                JiuhuRoleData.MAX_FAVORABILITY);
        int textWidth = minecraft.font.width(text);
        int totalWidth = HEART_SIZE + GAP + textWidth;
        int x = (graphics.guiWidth() - totalWidth) / 2;
        int y = graphics.guiHeight() - BOTTOM_INSET;
        graphics.blit(HEART, x, y, 0, 0, HEART_SIZE, HEART_SIZE, HEART_SIZE, HEART_SIZE);
        graphics.drawString(minecraft.font, text, x + HEART_SIZE + GAP, y + 1, TEXT_COLOR, true);
    }
}
