package net.xiaoyu.addon.client;

import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.xiaoyu.addon.XiaoyuEffects;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
import net.xiaoyu.addon.role.state.YouhunRoleData;

/**
 * 太渊上卿 / 游魂的底部状态卡。
 *
 * <h2>布局（屏幕底部居中，快捷栏正上方）</h2>
 * <pre>
 *          [ 里世界 · 剩余 12 秒 ]        ← 状态行（仅非 NORMAL；满能量时显示 Shift+G 提示）
 *          ▓▓▓▓▓▓░░░░░░░░░░  120/300    ← 能量条（5 段刻度）+ 数值
 *          ▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔▔           ← 计时条（仅带时长的状态）
 * </pre>
 *
 * <h2>为什么不再放右下角</h2>
 * 源 Mod 的统一技能 HUD（G 技能图标/冷却）本来就在右下角，能量条挤在那里会互相遮挡。
 * 底部中间在 1.21.1 原版 HUD 里是空的（血条/饥饿在两侧、经验条更靠下），不会打架。
 *
 * <h2>为什么读秒不跳</h2>
 * 服务端只在 {@code changed && time % 10 == 0} 时同步一次，直接画会在 10 tick 粒度上
 * 「跳一格」。这里按 50ms/tick 在本地插值：只要新同步值到了就重置基准，
 * 两次同步之间自己递减，读秒看起来是连续的。
 */
public final class TaiyuanHud {

    private static final int BAR_W = 132;
    private static final int BAR_H = 8;
    private static final int SEGMENTS = 5;
    /** 标记上限（= TaiyuanRoleData.MARK_LIMIT，客户端只用来画三个小方块）。 */
    private static final int MARK_DOTS = 3;
    /** 卡片底边距离屏幕底部的像素（快捷栏 + 经验条之上）。 */
    private static final int BOTTOM_INSET = 58;

    // ---------- 客户端插值基准（太渊状态计时） ----------
    private static TaiyuanRoleData.State cacheState;
    private static int cacheRaw;
    private static long cacheAt;
    // ---------- 客户端插值基准（游魂计时） ----------
    private static boolean wraithHolding;
    private static int wraithRaw;
    private static long wraithAt;

    private TaiyuanHud() {
    }

    public static void register() {
        HudRenderCallback.EVENT.register((graphics, deltaTracker) -> render(graphics));
    }

    private static void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui) {
            return;
        }
        // 游魂是独立角色：只画倒计时卡（没有能量）
        if (minecraft.player.hasEffect(XiaoyuEffects.WRAITH)) {
            renderWraith(graphics, minecraft);
            return;
        }
        if (!TaiyuanClientSupport.isLocalPlayerTaiyuan()) {
            return;
        }
        TaiyuanRoleData data = TaiyuanClientSupport.localData();
        if (data == null) {
            return;
        }
        renderTaiyuanCard(graphics, minecraft, data);
    }

    // ================= 太渊 =================

    private static void renderTaiyuanCard(GuiGraphics graphics, Minecraft minecraft,
            TaiyuanRoleData data) {
        int x = barX(minecraft);
        int y = barY(minecraft);

        int energy = data.getEnergy();
        int max = TaiyuanRoleData.ULT_COST;
        boolean ready = data.canUseUltimate();
        float ratio = Math.min(1f, Math.max(0f, energy / (float) max));

        drawBar(graphics, x, y, ratio, ready, data.getMarks().size());

        Component number = Component.translatable("hud.xiaoyu.taiyuan.energy", energy, max);
        graphics.drawString(minecraft.font, number, x + BAR_W + 6, y + 1,
                ready ? 0xFFC79BFF : 0xFFBFB3CC, true);

        TaiyuanRoleData.State state = data.getState();
        Component top = null;
        int topColor = 0xFF9FB4C8;

        if (state != TaiyuanRoleData.State.NORMAL) {
            Component label = stateLabel(state);
            int total = totalTicksOf(state);
            if (total > 0) {
                int remain = smoothTaiyuan(state, data.getStateTicks());
                top = Component.translatable("hud.xiaoyu.taiyuan.countdown", label,
                        Math.max(0, (remain + 19) / 20));
                drawCountdownBar(graphics, minecraft, x, y, remain, total, 0xFF66D9E8);
            } else if (state == TaiyuanRoleData.State.POSSESSING && !data.isSwitchReady()) {
                int secs = Math.max(1, (data.getSwitchCooldownTicks() + 19) / 20);
                top = label.copy().append(" · ").append(
                        Component.translatable("hud.xiaoyu.taiyuan.switch_cd_short", secs));
            } else {
                top = label;
            }
        } else if (ready) {
            // 满能量：直接告诉玩家可以放大招（以前只有条变色，容易看不懂）
            top = Component.translatable("hud.xiaoyu.taiyuan.ult_ready");
            topColor = 0xFFC79BFF;
        }

        if (top != null) {
            int w = minecraft.font.width(top);
            graphics.drawString(minecraft.font, top, x + (BAR_W - w) / 2, y - 12, topColor, true);
        }
    }

    // ================= 游魂 =================

    private static void renderWraith(GuiGraphics graphics, Minecraft minecraft) {
        YouhunRoleData data = io.wifi.starrailexpress.api.data.RoleData.getNullable(
                YouhunRoleData.class, minecraft.player);
        if (data == null) {
            return;
        }
        boolean holding = data.getState() == YouhunRoleData.State.HOLD;
        int total = holding ? YouhunRoleData.HOLD_TICKS : YouhunRoleData.WRAITH_TICKS;
        int remain = smoothWraith(holding, holding ? data.getHoldTicks() : data.getTicks());
        int secs = Math.max(0, (remain + 19) / 20);

        int x = barX(minecraft);
        int y = barY(minecraft);

        float ratio = Math.min(1f, Math.max(0f, remain / (float) total));
        graphics.fill(x - 1, y - 1, x + BAR_W + 1, y + BAR_H + 1, 0xFF3B2A55);
        graphics.fill(x, y, x + BAR_W, y + BAR_H, 0xCC0E0A14);
        if (ratio > 0f) {
            graphics.fill(x, y, x + Math.round(BAR_W * ratio), y + BAR_H, 0xFF7E57C2);
        }

        Component line = holding
                ? Component.translatable("hud.xiaoyu.youhun.holding", secs)
                : Component.translatable("hud.xiaoyu.youhun.wraith", secs);
        int w = minecraft.font.width(line);
        graphics.drawString(minecraft.font, line, x + (BAR_W - w) / 2, y - 12, 0xFFB39DDB, true);
    }

    // ================= 画图工具 =================

    private static int barX(Minecraft minecraft) {
        return (minecraft.getWindow().getGuiScaledWidth() - BAR_W) / 2;
    }

    private static int barY(Minecraft minecraft) {
        return minecraft.getWindow().getGuiScaledHeight() - BOTTOM_INSET;
    }

    /** 能量条：底、填充、5 段刻度、满能量描边、左侧标记计数。 */
    private static void drawBar(GuiGraphics graphics, int x, int y, float ratio, boolean ready,
            int marks) {
        int border = ready ? 0xFFC79BFF : 0xFF3B2A55;
        graphics.fill(x - 1, y - 1, x + BAR_W + 1, y + BAR_H + 1, border);
        graphics.fill(x, y, x + BAR_W, y + BAR_H, 0xCC0E0A14);
        if (ratio > 0f) {
            graphics.fill(x, y, x + Math.round(BAR_W * ratio), y + BAR_H,
                    ready ? 0xFFC79BFF : 0xFF7A4FA8);
        }
        for (int i = 1; i < SEGMENTS; i++) {
            int sx = x + BAR_W * i / SEGMENTS;
            graphics.fill(sx, y, sx + 1, y + BAR_H, 0x80000000);
        }
        // 标记上限：条左侧三个小方块，亮 = 已标记（3/3 一眼可见）
        for (int i = 0; i < MARK_DOTS; i++) {
            int dx = x - 26 + i * 8;
            int dotColor = i < marks ? 0xFFC79BFF : 0x553B2A55;
            graphics.fill(dx, y + 2, dx + 4, y + 6, dotColor);
        }
    }

    /** 计时条：能量条下方的一条 3px 细条，随剩余时间收缩。 */
    private static void drawCountdownBar(GuiGraphics graphics, Minecraft minecraft, int x, int y,
            int remain, int total, int color) {
        int barY = y + BAR_H + 2;
        graphics.fill(x - 1, barY - 1, x + BAR_W + 1, barY + 3, 0xCC0E0A14);
        float left = Math.min(1f, Math.max(0f, remain / (float) total));
        if (left > 0f) {
            graphics.fill(x, barY, x + Math.round(BAR_W * left), barY + 2, color);
        }
    }

    // ================= 插值 / 常量 =================

    /** 把 10 tick 粒度的同步值插值成逐 tick 递减的剩余量。 */
    private static int smoothTaiyuan(TaiyuanRoleData.State state, int raw) {
        long now = System.currentTimeMillis();
        if (cacheState != state || Math.abs(raw - cacheRaw) > 2) {
            cacheState = state;
            cacheRaw = raw;
            cacheAt = now;
            return raw;
        }
        long elapsedTicks = (now - cacheAt) / 50L;
        return Math.max(0, cacheRaw - (int) elapsedTicks);
    }

    /** 游魂两套计时（存活 / 附身）各自插值。 */
    private static int smoothWraith(boolean holding, int raw) {
        long now = System.currentTimeMillis();
        if (wraithHolding != holding || Math.abs(raw - wraithRaw) > 2) {
            wraithHolding = holding;
            wraithRaw = raw;
            wraithAt = now;
            return raw;
        }
        long elapsedTicks = (now - wraithAt) / 50L;
        return Math.max(0, wraithRaw - (int) elapsedTicks);
    }

    /** 各状态的满时长（用于画计时条）。 */
    private static int totalTicksOf(TaiyuanRoleData.State state) {
        return switch (state) {
            case REALM -> TaiyuanRoleData.REALM_TICKS;
            case REALM_LOCK -> TaiyuanRoleData.REALM_LOCK_TICKS;
            case GHOST -> TaiyuanRoleData.GHOST_TICKS;
            case GHOST_HOLD -> TaiyuanRoleData.GHOST_HOLD_TICKS;
            default -> 0;
        };
    }

    private static Component stateLabel(TaiyuanRoleData.State state) {
        return switch (state) {
            case POSSESSING -> Component.translatable("hud.xiaoyu.taiyuan.state_possessing");
            case GHOST -> Component.translatable("hud.xiaoyu.taiyuan.state_ghost");
            case GHOST_HOLD -> Component.translatable("hud.xiaoyu.taiyuan.state_holding");
            case REALM -> Component.translatable("hud.xiaoyu.taiyuan.state_realm");
            case REALM_LOCK -> Component.translatable("hud.xiaoyu.taiyuan.state_lock");
            default -> Component.empty();
        };
    }
}
