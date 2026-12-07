package net.xiaoyu.addon.client;

import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.Mth;
import net.minecraft.Util;
import net.xiaoyu.addon.XiaoyuEffects;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;

import net.xiaoyu.addon.role.action.TaiyuanSkills;
/**
 * 太渊上卿的【技能列表】HUD：四条能力竖排，从上到下。
 *
 * <h2>为什么不用源 Mod 的统一技能 HUD</h2>
 * 源 Mod 的 {@code UnifiedSkillHud} 一行对应一个 {@code RoleSkill.Definition}，
 * 而太渊的四个能力**不是四个技能**：
 * <ul>
 *   <li>标记 / 脱离附身 / 退出里世界 —— 统一复用技能键 G，靠状态机分流（附身与里世界走
 *       {@link TaiyuanControlKeys}，另外保留可选的独立退出里世界键，默认不占用 Y）；</li>
 *   <li>疯魔 —— Shift+G，官方是靠 `shifted` 定义分流。</li>
 * </ul>
 * 官方列表无法按状态拆成四行展示，所以 {@code TaiyuanSkills} 里把技能设成 {@code showOnHud(false)}，
 * 这里自绘四行，顺序为：标记 → 脱离附身 → 退出里世界 → 疯魔。
 *
 * <h2>布局</h2>
 * 右下角锚定（与官方技能列表同一处，避免和底部居中的能量卡打架）：
 * <pre>
 *            G        标记            2/3
 *            G        脱离附身
 *            G        退出里世界
 *        Shift+G      疯魔          300/300
 * </pre>
 * 可用 = 金色呼吸侧边条 + 亮字；不可用 = 灰字（照官方「empty」行的观感，不做隐藏，
 * 否则玩家不知道这一局到底有哪几个能力）。
 */
public final class TaiyuanSkillListHud {

    private static final int PAD = 5;
    private static final int ROW_H = 13;
    private static final int ACCENT_W = 2;
    /** 键位标签与技能名之间的间距。 */
    private static final int KEY_GAP = 8;
    private static final int NAME_EXTRA_GAP = 6;
    /** 面板右边缘距屏幕右边缘。 */
    private static final int RIGHT_INSET = 6;
    /** 面板底边距屏幕底部（官方技能列表是 -20）。 */
    private static final int BOTTOM_INSET = 20;

    private static final int GOLD = 0xFFD4AF37;
    private static final int TEXT = 0xFFFFF4DC;
    private static final int MUTED = 0xFF9E8B6E;
    private static final int EXTRA = 0xFF9FB4C8;

    private TaiyuanSkillListHud() {
    }

    public static void register() {
        HudRenderCallback.EVENT.register((graphics, deltaTracker) -> render(graphics));
    }

    /** 一行：键位、名字、是否可用、右侧附注（可空）。 */
    private record Row(Component key, Component name, boolean usable, Component extra) {
    }

    private static void render(GuiGraphics graphics) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null || minecraft.options.hideGui) {
            return;
        }
        // 游魂是独立角色：它没有这四个能力，别画
        if (minecraft.player.hasEffect(XiaoyuEffects.WRAITH)) {
            return;
        }
        if (!TaiyuanClientSupport.isLocalPlayerTaiyuan()) {
            return;
        }
        TaiyuanRoleData data = TaiyuanClientSupport.localData();
        if (data == null) {
            return;
        }

        Row[] rows = buildRows(minecraft, data);

        int keyW = 0;
        int bodyW = 0;
        for (Row row : rows) {
            keyW = Math.max(keyW, minecraft.font.width(row.key()));
            int w = minecraft.font.width(row.name());
            if (row.extra() != null) {
                w += NAME_EXTRA_GAP + minecraft.font.width(row.extra());
            }
            bodyW = Math.max(bodyW, w);
        }
        int panelW = PAD + ACCENT_W + 3 + keyW + KEY_GAP + bodyW + PAD;
        int panelH = rows.length * ROW_H + PAD * 2;
        int baseX = graphics.guiWidth() - panelW - RIGHT_INSET;
        int baseY = graphics.guiHeight() - panelH - BOTTOM_INSET;

        int textX = baseX + PAD + ACCENT_W + 3;
        int nameX = textX + keyW + KEY_GAP;

        for (int i = 0; i < rows.length; i++) {
            Row row = rows[i];
            int rowY = baseY + PAD + i * ROW_H;
            int textY = rowY + (ROW_H - minecraft.font.lineHeight) / 2 + 1;

            if (row.usable()) {
                // 与官方「选中行」同款：金色侧边条呼吸
                float pulse = 0.7F + 0.3F
                        * Mth.sin((Util.getMillis() % 1600L) / 1600.0F * Mth.TWO_PI);
                int accent = (((int) (0xFF * pulse)) << 24) | (GOLD & 0xFFFFFF);
                graphics.fill(baseX + PAD, rowY + 1, baseX + PAD + ACCENT_W, rowY + ROW_H - 2, accent);
            }

            graphics.drawString(minecraft.font, row.key(), textX, textY,
                    row.usable() ? GOLD : MUTED, true);
            graphics.drawString(minecraft.font, row.name(), nameX, textY,
                    row.usable() ? TEXT : blend(TEXT, MUTED, 0.55F), true);
            if (row.extra() != null) {
                int extraX = baseX + panelW - PAD - minecraft.font.width(row.extra());
                graphics.drawString(minecraft.font, row.extra(), extraX, textY,
                        row.usable() ? GOLD : EXTRA, true);
            }
        }
    }

    /** 四行内容与可用性判定（判定与 {@code TaiyuanSkills.handle} 的分派保持一致）。 */
    private static Row[] buildRows(Minecraft minecraft, TaiyuanRoleData data) {
        TaiyuanRoleData.State state = data.getState();
        boolean normal = state == TaiyuanRoleData.State.NORMAL
                || state == TaiyuanRoleData.State.REALM_LOCK;

        Component markKey = abilityKey();
        Component frenzyKey = Component.empty()
                .append(minecraft.options.keyShift.getTranslatedKeyMessage())
                .append(Component.literal("+"))
                .append(abilityKey());

        int marks = data.getMarks().size();
        boolean markUsable = normal
                && marks < TaiyuanRoleData.MARK_LIMIT
                && data.getSkillCooldownTicks() <= 0;
        boolean detachUsable = state == TaiyuanRoleData.State.POSSESSING;
        boolean exitUsable = state == TaiyuanRoleData.State.REALM;
        boolean frenzyUsable = normal && data.canUseUltimate();

        int energy = data.getEnergy();
        int ult = TaiyuanRoleData.ULT_COST;

        return new Row[] {
                new Row(markKey, Component.translatable("hud.xiaoyu.taiyuan.skill.mark"),
                        markUsable,
                        Component.literal(marks + "/" + TaiyuanRoleData.MARK_LIMIT)),
                new Row(keyOf(TaiyuanControlKeys::detachKey, "G"),
                        Component.translatable("hud.xiaoyu.taiyuan.skill.detach"),
                        detachUsable, null),
                new Row(exitRealmKey(markKey),
                        Component.translatable("hud.xiaoyu.taiyuan.skill.exit_realm"),
                        exitUsable, null),
                new Row(frenzyKey, Component.translatable("hud.xiaoyu.taiyuan.skill.frenzy"),
                        frenzyUsable,
                        Component.literal(energy + "/" + ult)),
        };
    }

    /**
     * 退出里世界的按键标签：默认直接显示技能键（G）；若玩家在设置里额外绑定了独立键且与技能键不同，
     * 则合并显示为 {@code G/自定义键}，避免未绑定时出现「未指定」。
     */
    private static Component exitRealmKey(Component fallbackAbilityKey) {
        try {
            net.minecraft.client.KeyMapping extra = TaiyuanControlKeys.exitRealmKey();
            if (extra != null && !extra.isUnbound()) {
                net.minecraft.client.KeyMapping ability = TaiyuanControlKeys.detachKey();
                if (ability == null || !extra.same(ability)) {
                    return Component.empty()
                            .append(fallbackAbilityKey)
                            .append(Component.literal("/"))
                            .append(extra.getTranslatedKeyMessage());
                }
            }
        } catch (Throwable ignored) {
            // 按键未初始化时直接回退技能键
        }
        return fallbackAbilityKey;
    }

    /**
     * 读我们自己注册或复用的按键（{@code TaiyuanControlKeys}）。
     *
     * <p>用真实按键文本而不是写死 "G"，玩家改键后 HUD 会跟着变。
     */
    private interface KeySource {
        net.minecraft.client.KeyMapping get();
    }

    private static Component keyOf(KeySource source, String fallback) {
        try {
            net.minecraft.client.KeyMapping mapping = source.get();
            if (mapping != null) {
                return mapping.getTranslatedKeyMessage();
            }
        } catch (Throwable ignored) {
            // 按键还没注册时（理论上不会，HUD 只在游戏内画）退回常量
        }
        return Component.literal(fallback);
    }

    /**
     * 官方技能键（G）。
     *
     * <p>它由源 Mod 注册，不归我们管；反射式的 try/catch 只是防止类初始化顺序问题，
     * 拿不到时退回字面量 G，不至于整块 HUD 崩掉。
     */
    private static Component abilityKey() {
        try {
            net.minecraft.client.KeyMapping bind =
                    org.agmas.noellesroles.client.NoellesrolesClient.abilityBind;
            if (bind != null) {
                return bind.getTranslatedKeyMessage();
            }
        } catch (Throwable ignored) {
            // ignore
        }
        return Component.literal("G");
    }

    private static int blend(int c1, int c2, float t) {
        int a1 = (c1 >>> 24) & 0xFF;
        int r1 = (c1 >> 16) & 0xFF;
        int g1 = (c1 >> 8) & 0xFF;
        int b1 = c1 & 0xFF;
        int a2 = (c2 >>> 24) & 0xFF;
        int r2 = (c2 >> 16) & 0xFF;
        int g2 = (c2 >> 8) & 0xFF;
        int b2 = c2 & 0xFF;
        int a = (int) (a1 + (a2 - a1) * t);
        int r = (int) (r1 + (r2 - r1) * t);
        int g = (int) (g1 + (g2 - g1) * t);
        int b = (int) (b1 + (b2 - b1) * t);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
