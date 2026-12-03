package net.xiaoyu.addon.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.joml.Matrix4f;
import net.xiaoyu.addon.block.JiuhuGomokuBlockEntity;

import java.util.UUID;

/**
 * 五子棋棋盘的渲染：手绘 3×3 桌面 + 结算文字。
 *
 * <p>为什么先手写四边形而不是加载 gomoku.json：贴图/模型是观感问题，玩法靠格子与棋子已经跑通；
 * 真模型要等 GeckoLib 版棋盘，属于后续阶段。
 *
 * <p>坐标约定：方块自身占中格，桌面从本地 (-1,-1) 铺到 (2,2)，格线内缩 0.15。
 * 这套坐标必须和 {@code JiuhuGomokuBlockEntity} 里「点击位置 → 格子」的换算一致。
 *
 * <h2>结算文字为什么在渲染层做</h2>
 * 车万女仆的 {@code TileEntityGomokuRenderer#renderTipsText} 就是这么做的：把文字画在棋盘上方、
 * 永远面向摄像机，并按**本地玩家**的身份决定显示「你赢了」还是「你输了」。
 * 服务端只同步 {@code result}（1 酒狐胜 / 2 主人胜 / 3 平），视角差异全部在这里算——
 * 这样同一块棋盘，酒狐和主人看到的是相反的句子，旁观者看到「谁赢了」。
 */
@Environment(EnvType.CLIENT)
public class JiuhuGomokuRenderer implements BlockEntityRenderer<JiuhuGomokuBlockEntity> {

    private static final float BOARD_SIZE = 3.0F;
    private static final float INSET = 0.15F;
    private static final float STEP = (BOARD_SIZE - INSET * 2.0F) / (JiuhuGomokuBlockEntity.SIZE - 1);
    private static final float SURFACE_Y = 0.0625F;
    private static final float LINE_Y = 0.0665F;
    private static final float STONE_Y = 0.0675F;

    /** 结算文字离地高度（桌面 0.06 之上，抬到人眼附近）。 */
    private static final float RESULT_TEXT_Y = 1.30F;
    /** 文字只在这个距离内画（女仆是 16 格）。 */
    private static final int RESULT_TEXT_DISTANCE = 16;

    private final Font font;

    public JiuhuGomokuRenderer(BlockEntityRendererProvider.Context context) {
        this.font = context.getFont();
    }

    @Override
    public void render(JiuhuGomokuBlockEntity board, float partialTick, PoseStack pose,
                       MultiBufferSource buffer, int packedLight, int packedOverlay) {
        VertexConsumer vc = buffer.getBuffer(RenderType.debugQuads());
        Matrix4f m = pose.last().pose();

        // ---------- 桌面 ----------
        float x0 = -1.0F;
        float z0 = -1.0F;
        float x1 = 2.0F;
        float z1 = 2.0F;
        quad(vc, m, x0, SURFACE_Y, z0, x1, SURFACE_Y, z0, x1, SURFACE_Y, z1, x0, SURFACE_Y, z1,
                0.62F, 0.45F, 0.28F, 1.0F);

        // ---------- 格线 ----------
        float lineW = 0.012F;
        for (int i = 0; i < JiuhuGomokuBlockEntity.SIZE; i++) {
            float p = -1.0F + INSET + i * STEP;
            quad(vc, m,
                    p - lineW, LINE_Y, z0 + INSET,
                    p + lineW, LINE_Y, z0 + INSET,
                    p + lineW, LINE_Y, z1 - INSET,
                    p - lineW, LINE_Y, z1 - INSET,
                    0.22F, 0.14F, 0.08F, 1.0F);
            quad(vc, m,
                    x0 + INSET, LINE_Y, p - lineW,
                    x1 - INSET, LINE_Y, p - lineW,
                    x1 - INSET, LINE_Y, p + lineW,
                    x0 + INSET, LINE_Y, p + lineW,
                    0.22F, 0.14F, 0.08F, 1.0F);
        }

        // ---------- 棋子 ----------
        byte[] cells = board.getCells();
        for (int row = 0; row < JiuhuGomokuBlockEntity.SIZE; row++) {
            for (int col = 0; col < JiuhuGomokuBlockEntity.SIZE; col++) {
                byte cell = cells[row * JiuhuGomokuBlockEntity.SIZE + col];
                if (cell == 0) {
                    continue;
                }
                float cx = -1.0F + INSET + col * STEP;
                float cz = -1.0F + INSET + row * STEP;
                float r;
                float g;
                float b;
                if (cell == 1) {
                    r = 0.06F;
                    g = 0.06F;
                    b = 0.09F;
                } else {
                    r = 0.95F;
                    g = 0.95F;
                    b = 0.92F;
                }
                box(vc, m, cx, STONE_Y, cz, 0.055F, 0.045F, r, g, b);
            }
        }

        // ---------- 结算文字 ----------
        renderResultText(board, pose, buffer, packedLight);
    }

    /**
     * 棋盘上方的结算文字（照车万女仆 {@code renderTipsText} 的做法）。
     *
     * <p>视角差异：酒狐看到的是自己那一侧的结果，主人看到相反的，其他人看到「谁赢了」。
     */
    private void renderResultText(JiuhuGomokuBlockEntity board, PoseStack pose,
                                  MultiBufferSource buffer, int packedLight) {
        int result = board.getResult();
        if (result == 0) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }
        Camera camera = minecraft.gameRenderer.getMainCamera();
        var pos = board.getBlockPos();
        if (camera.getPosition().distanceToSqr(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)
                > (double) (RESULT_TEXT_DISTANCE * RESULT_TEXT_DISTANCE)) {
            return;
        }

        UUID viewer = minecraft.player.getUUID();
        MutableComponent text;
        if (result == 3) {
            text = Component.translatable("message.xiaoyu.jiuhu.gomoku_view_draw");
        } else if (viewer.equals(board.getFoxId())) {
            text = Component.translatable(result == 1
                    ? "message.xiaoyu.jiuhu.gomoku_view_win"
                    : "message.xiaoyu.jiuhu.gomoku_view_lose");
        } else if (viewer.equals(board.getMasterId())) {
            text = Component.translatable(result == 2
                    ? "message.xiaoyu.jiuhu.gomoku_view_win"
                    : "message.xiaoyu.jiuhu.gomoku_view_lose");
        } else {
            text = Component.translatable(result == 1
                    ? "message.xiaoyu.jiuhu.gomoku_view_fox_win"
                    : "message.xiaoyu.jiuhu.gomoku_view_master_win");
        }
        text.withStyle(ChatFormatting.BOLD).withStyle(ChatFormatting.LIGHT_PURPLE);

        pose.pushPose();
        pose.translate(0.5, RESULT_TEXT_Y, 0.5);
        pose.mulPose(Axis.YN.rotationDegrees(180.0F + camera.getYRot()));
        pose.mulPose(Axis.XN.rotationDegrees(camera.getXRot()));
        pose.scale(0.03F, -0.03F, 0.03F);
        float width = (float) (-this.font.width(text) / 2);
        this.font.drawInBatch(text, width, 0.0F, 0xFFFFFF, true, pose.last().pose(), buffer,
                Font.DisplayMode.POLYGON_OFFSET, 0, packedLight);
        pose.popPose();
    }

    private static void box(VertexConsumer vc, Matrix4f m, float cx, float y, float cz,
                            float half, float height, float r, float g, float b) {
        float x0 = cx - half;
        float x1 = cx + half;
        float z0 = cz - half;
        float z1 = cz + half;
        float y0 = y;
        float y1 = y + height;
        // 顶
        quad(vc, m, x0, y1, z0, x1, y1, z0, x1, y1, z1, x0, y1, z1, r, g, b, 1.0F);
        // 底（从下面看也不漏）
        quad(vc, m, x0, y0, z1, x1, y0, z1, x1, y0, z0, x0, y0, z0, r, g, b, 1.0F);
        // 四侧
        quad(vc, m, x0, y0, z0, x1, y0, z0, x1, y1, z0, x0, y1, z0, r, g, b, 1.0F);
        quad(vc, m, x1, y0, z1, x0, y0, z1, x0, y1, z1, x1, y1, z1, r, g, b, 1.0F);
        quad(vc, m, x0, y0, z1, x0, y0, z0, x0, y1, z0, x0, y1, z1, r, g, b, 1.0F);
        quad(vc, m, x1, y0, z0, x1, y0, z1, x1, y1, z1, x1, y1, z0, r, g, b, 1.0F);
    }

    private static void quad(VertexConsumer vc, Matrix4f m,
                             float ax, float ay, float az,
                             float bx, float by, float bz,
                             float cx, float cy, float cz,
                             float dx, float dy, float dz,
                             float r, float g, float b, float a) {
        vc.addVertex(m, ax, ay, az).setColor(r, g, b, a);
        vc.addVertex(m, bx, by, bz).setColor(r, g, b, a);
        vc.addVertex(m, cx, cy, cz).setColor(r, g, b, a);
        vc.addVertex(m, dx, dy, dz).setColor(r, g, b, a);
    }
}
