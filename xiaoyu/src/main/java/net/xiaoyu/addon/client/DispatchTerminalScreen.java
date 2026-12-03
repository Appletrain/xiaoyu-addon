package net.xiaoyu.addon.client;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.TMMRoles;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.network.DispatchApplyC2S;
import org.agmas.harpymodloader.modifiers.HMLModifiers;
import org.agmas.harpymodloader.modifiers.SREModifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 调度终端界面：左边是「角色 + 修饰符」列表（可搜索），右边是选中项的四项刷新参数与启用开关，
 * **右下角**是彩蛋局门（所有 ★ 彩蛋角色共用的那道门）。
 *
 * <p>数据流：服务端发 {@code DispatchSnapshotS2C}（全量）→ 本界面只改内存副本 → 按「保存」把
 * **改动过的行**打包成 {@code DispatchApplyC2S} 交回服务端写配置。
 * 客户端不做任何本地持久化，也不假设自己写的值会被接受（服务端有钳制与门禁校验）。
 *
 * <p>名字：角色走官方 {@code announcement.star.role.<path>}（{@link SRERole#getName()}），修饰符走
 * {@link SREModifier#getName(boolean)}。这样别的 addon 只要按规范声明翻译键，这里就自动显中文名；
 * 没有翻译键的回退成 path（一眼能看出是谁的模组）。
 *
 * <p>禁用状态（红名）来自 {@code HarpyModLoaderConfig} 的禁用名单，和官方
 * {@code /setEnabledRole} / {@code /setEnabledModifier} / 官方的角色管理界面是同一份数据。
 */
public class DispatchTerminalScreen extends Screen {

    private static final int ROW_HEIGHT = 13;
    private static final int FIELD_STEP = 18;
    private static final int PAD = 8;
    private static final int LIST_TOP = 52;
    private static final int LIST_BOTTOM_INSET = 26;

    /** 一行（角色或修饰符）的可变状态（快照解析出来的副本）。 */
    private static final class Row {
        final boolean modifier;
        final String id;
        final ResourceLocation key;
        final String path;
        int chance;
        int max;
        int min;
        int maxPlayer;
        boolean enabled;
        final int defChance;
        final int defMax;
        final int defMin;
        final boolean egg;
        final boolean editable;
        private final int origChance;
        private final int origMax;
        private final int origMin;
        private final int origMaxPlayer;
        private final boolean origEnabled;
        private Component cachedName;

        Row(JsonObject json, boolean modifier) {
            this.modifier = modifier;
            this.id = json.get("id").getAsString();
            this.key = ResourceLocation.tryParse(this.id);
            this.path = key == null ? this.id : key.getPath();
            this.chance = json.get("chance").getAsInt();
            this.max = json.get("max").getAsInt();
            this.min = json.get("min").getAsInt();
            this.maxPlayer = json.get("maxPlayer").getAsInt();
            this.enabled = !json.has("enabled") || json.get("enabled").getAsBoolean();
            this.origChance = this.chance;
            this.origMax = this.max;
            this.origMin = this.min;
            this.origMaxPlayer = this.maxPlayer;
            this.origEnabled = this.enabled;
            this.defChance = json.get("defChance").getAsInt();
            this.defMax = json.get("defMax").getAsInt();
            this.defMin = json.get("defMin").getAsInt();
            this.egg = json.has("egg") && json.get("egg").getAsBoolean();
            this.editable = json.get("editable").getAsBoolean();
        }

        /** 只有真的动过的行才回写：避免「点一次保存」把没碰过的条目配置全部重写一遍。 */
        boolean changed() {
            // enabled 不参与比较：本界面改不了它，显示用的红名不该触发回写
            return chance != origChance || max != origMax || min != origMin || maxPlayer != origMaxPlayer;
        }

        /** 角色名 / 修饰符名都走官方实现，别的 addon 只要声明了翻译键就自动显中文名。 */
        Component displayName() {
            if (cachedName == null) {
                if (modifier) {
                    SREModifier mod = key == null ? null : HMLModifiers.getModifier(key);
                    cachedName = mod != null ? mod.getName(false) : Component.literal(path);
                } else {
                    SRERole role = key == null ? null : TMMRoles.ROLES.get(key);
                    cachedName = role != null ? role.getName() : Component.literal(path);
                }
            }
            return cachedName;
        }

        void reset() {
            this.chance = this.defChance;
            this.max = this.defMax;
            this.min = this.defMin;
            this.enabled = true;
        }
    }

    /** 列表项：要么是分节标题（不可点），要么是一行。 */
    private record Item(String headerKey, Row row) {
        static Item header(String key) {
            return new Item(key, null);
        }

        static Item of(Row row) {
            return new Item(null, row);
        }
    }

    private final List<Row> roles = new ArrayList<>();
    private final List<Row> modifiers = new ArrayList<>();
    private final List<Item> visible = new ArrayList<>();
    private Row selected;
    private EditBox searchBox;
    private int scroll;
    private int eggMin;
    private int eggChance;
    private int origEggMin;
    private int origEggChance;
    private int statusTicks;
    /** 状态行显示的翻译键（成功 / 数字不合法两种，2026-10-29 加手输后需要区分）。 */
    private String statusKey = "xiaoyu.dispatch.saved";

    /**
     * 四项刷新参数的输入框 + 「确定」按钮（2026-10-29 按小鱼要求改成手输）。
     *
     * <p>顺序与 renderDetail 的四个标签一致：0 概率 / 1 每局上限 / 2 最低人数 / 3 最高人数。
     * 用 {@code EditBox} 而不是自绘，是为了直接拿到光标、选区、退格与 IME 行为。
     */
    private final List<EditBox> fieldBoxes = new ArrayList<>();

    // 布局（init 里按窗口尺寸算一次，render/点击都用同一套，避免各行算各的）
    private int listW;
    private int panelX;
    private int panelW;
    private int rowsTop;
    private int ctrlX;
    private int eggX;
    private int eggY;
    private int eggW;
    private int eggH;
    private boolean compactEgg;

    public DispatchTerminalScreen(String snapshotJson) {
        super(Component.translatable("xiaoyu.dispatch.title"));
        parse(snapshotJson);
    }

    /** 已开着界面时收到新快照（保存回执）：就地刷新，不重建屏幕。 */
    public void updateFrom(String snapshotJson) {
        String keepId = selected == null ? null : selected.id;
        boolean keepModifier = selected != null && selected.modifier;
        parse(snapshotJson);
        refilter();
        if (keepId != null) {
            for (Item item : visible) {
                if (item.row() != null && item.row().id.equals(keepId) && item.row().modifier == keepModifier) {
                    selected = item.row();
                    break;
                }
            }
        }
    }

    private void parse(String snapshotJson) {
        roles.clear();
        modifiers.clear();
        try {
            JsonObject root = JsonParser.parseString(snapshotJson).getAsJsonObject();
            this.eggMin = root.has("eggMin") ? root.get("eggMin").getAsInt() : 12;
            this.eggChance = root.has("eggChance") ? root.get("eggChance").getAsInt() : 15;
            this.origEggMin = this.eggMin;
            this.origEggChance = this.eggChance;
            JsonArray roleArray = root.has("roles") ? root.getAsJsonArray("roles") : new JsonArray();
            for (JsonElement element : roleArray) {
                roles.add(new Row(element.getAsJsonObject(), false));
            }
            JsonArray modifierArray = root.has("modifiers") ? root.getAsJsonArray("modifiers") : new JsonArray();
            for (JsonElement element : modifierArray) {
                modifiers.add(new Row(element.getAsJsonObject(), true));
            }
        } catch (Exception ignored) {
            // 快照坏了就当空列表：界面还能关，不至于崩客户端
        }
    }

    private void refilter() {
        String query = searchBox == null ? "" : searchBox.getValue().trim().toLowerCase(Locale.ROOT);
        visible.clear();
        visible.add(Item.header("xiaoyu.dispatch.group_roles"));
        for (Row row : roles) {
            if (matches(row, query)) {
                visible.add(Item.of(row));
            }
        }
        visible.add(Item.header("xiaoyu.dispatch.group_modifiers"));
        for (Row row : modifiers) {
            if (matches(row, query)) {
                visible.add(Item.of(row));
            }
        }
        if (selected == null || !containsRow(selected)) {
            selected = firstRow();
        }
        scroll = 0;
    }

    private boolean matches(Row row, String query) {
        return query.isEmpty()
                || row.path.toLowerCase(Locale.ROOT).contains(query)
                || row.displayName().getString().toLowerCase(Locale.ROOT).contains(query);
    }

    private boolean containsRow(Row row) {
        for (Item item : visible) {
            if (item.row() == row) {
                return true;
            }
        }
        return false;
    }

    private Row firstRow() {
        for (Item item : visible) {
            if (item.row() != null) {
                return item.row();
            }
        }
        return null;
    }

    @Override
    protected void init() {
        // ---------- 布局 ----------
        listW = Math.max(110, Math.min(190, (int) (this.width * 0.34)));
        panelX = PAD + listW + 10;
        panelW = Math.max(150, this.width - panelX - PAD);
        // 输入框贴在右侧，由 panelW 反推 —— 否则窄窗口下 ctrlX 会退到 panelX，把左侧标签盖住
        ctrlX = panelX + Math.max(118, panelW - 106);
        rowsTop = LIST_TOP + 30;

        int bottomY = this.height - 24;
        int rowsBottom = rowsTop + 4 * FIELD_STEP;
        eggW = Math.min(196, Math.max(120, panelW - 70));
        eggH = 56;
        eggX = this.width - PAD - eggW;
        eggY = bottomY - 6 - eggH;
        compactEgg = eggY < rowsBottom + 6;
        if (compactEgg) {
            eggH = 22;
            eggY = bottomY - 6 - eggH;
        }

        // ---------- 搜索框 ----------
        searchBox = new EditBox(this.font, PAD, LIST_TOP - 20, listW, 16,
                Component.translatable("xiaoyu.dispatch.search"));
        searchBox.setHint(Component.translatable("xiaoyu.dispatch.search").withStyle(ChatFormatting.DARK_GRAY));
        searchBox.setResponder(text -> refilter());
        addRenderableWidget(searchBox);

        // 这里刻意**没有**启用/禁用开关（2026-10-29 移除）：官方 ESC → Mod 设置 → 角色管理
        // 已经能做，而且我们写回的名单要等官方界面刷新才生效，出现了「按了没反应」的错觉。
        // 本界面只读这份名单用来把禁用条目显示成红色。

        // ---------- 四项刷新参数：输入框 + 确定（2026-10-29 改成手输，不再用 ± 按钮）----------
        for (int i = 0; i < 4; i++) {
            int rowY = rowsTop + i * FIELD_STEP;
            EditBox box = new EditBox(this.font, ctrlX, rowY - 4, 56, 16, Component.empty());
            // 只放数字（允许开头一个负号：-1 = 不限制）；长度 6 位够 10000 与 -1
            box.setFilter(text -> text.isEmpty() || text.matches("-?\\d{0,5}"));
            box.setMaxLength(6);
            addRenderableWidget(box);
            fieldBoxes.add(box);
            final int field = i;
            addRenderableWidget(button(Component.translatable("xiaoyu.dispatch.apply").getString(),
                    ctrlX + 60, rowY - 4, 46, () -> applyField(field)));
        }
        refreshFieldBoxes();

        // ---------- 彩蛋局门（右下角，所有 ★ 角色共用，所以不放进每个角色的详情里）----------
        if (compactEgg) {
            addRenderableWidget(button("-1", eggX + eggW - 96, eggY + 3, 18, () -> eggMin = Math.max(1, eggMin - 1)));
            addRenderableWidget(button("+1", eggX + eggW - 76, eggY + 3, 18, () -> eggMin = Math.min(64, eggMin + 1)));
            addRenderableWidget(button("-5%", eggX + eggW - 54, eggY + 3, 24,
                    () -> eggChance = Math.max(0, eggChance - 5)));
            addRenderableWidget(button("+5%", eggX + eggW - 28, eggY + 3, 24,
                    () -> eggChance = Math.min(100, eggChance + 5)));
        } else {
            addRenderableWidget(button("-1", eggX + eggW - 48, eggY + 18, 20,
                    () -> eggMin = Math.max(1, eggMin - 1)));
            addRenderableWidget(button("+1", eggX + eggW - 26, eggY + 18, 20,
                    () -> eggMin = Math.min(64, eggMin + 1)));
            addRenderableWidget(button("-5%", eggX + eggW - 58, eggY + 34, 26,
                    () -> eggChance = Math.max(0, eggChance - 5)));
            addRenderableWidget(button("+5%", eggX + eggW - 30, eggY + 34, 26,
                    () -> eggChance = Math.min(100, eggChance + 5)));
        }

        // ---------- 底部 ----------
        addRenderableWidget(button(Component.translatable("xiaoyu.dispatch.save").getString(),
                panelX, bottomY, 60, this::save));
        addRenderableWidget(button(Component.translatable("xiaoyu.dispatch.reset").getString(),
                panelX + 64, bottomY, 60, this::resetSelected));
        addRenderableWidget(button(Component.translatable("xiaoyu.dispatch.close").getString(),
                panelX + 128, bottomY, 50, this::onClose));

        refilter();
    }

    private Button button(String label, int x, int y, int w, Runnable action) {
        return Button.builder(Component.literal(label), b -> action.run()).bounds(x, y, w, 16).build();
    }

    /**
     * 把某个输入框里的数字应用到当前选中条目，并立刻提交（等同「修改 + 保存」）。
     *
     * <p>为什么确定就提交：小鱼要的是「输入数值 → 点确定」两步结束，不再需要再按保存；
     * 提交走的是同一份 {@link #save()}，所以旁路存档 / 整表快照 / 官方文件的写入顺序不变。
     */
    private void applyField(int index) {
        if (selected == null || !selected.editable) {
            return;
        }
        EditBox box = fieldBoxes.get(index);
        String text = box.getValue().trim();
        int value;
        try {
            value = Integer.parseInt(text);
        } catch (NumberFormatException e) {
            // 空框 / 只有一个负号也会走到这里
            statusKey = "xiaoyu.dispatch.bad_number";
            statusTicks = 100;
            return;
        }
        int before;
        switch (index) {
            case 0 -> {
                before = selected.chance;
                selected.chance = Math.max(-1, Math.min(10000, value));
            }
            case 1 -> {
                before = selected.max;
                selected.max = Math.max(-1, Math.min(64, value));
            }
            case 2 -> {
                before = selected.min;
                selected.min = Math.max(-1, Math.min(100, value));
            }
            default -> {
                before = selected.maxPlayer;
                selected.maxPlayer = Math.max(-1, Math.min(100, value));
            }
        }
        if (before != fieldValue(index)) {
            statusKey = "xiaoyu.dispatch.applied";
        } else {
            statusKey = "xiaoyu.dispatch.saved";
        }
        save();
        refreshFieldBoxes();
    }

    /** 当前选中条目的第 {@code index} 个字段值（越界/无选中都返回 -1，调用方自己保证前提）。 */
    private int fieldValue(int index) {
        if (selected == null) {
            return -1;
        }
        return switch (index) {
            case 0 -> selected.chance;
            case 1 -> selected.max;
            case 2 -> selected.min;
            default -> selected.maxPlayer;
        };
    }

    /** 选中条目变化 / 外部快照刷新后，把四个输入框的文本同步成当前值（有焦点的框不动）。 */
    private void refreshFieldBoxes() {
        for (int i = 0; i < fieldBoxes.size(); i++) {
            EditBox box = fieldBoxes.get(i);
            boolean use = selected != null && selected.editable;
            box.setEditable(use);
            if (use && !box.isFocused()) {
                String text = Integer.toString(fieldValue(i));
                // 每 tick 都会被调用，值没变就别 setValue（否则光标/选区每次都被重置）
                if (!text.equals(box.getValue())) {
                    box.setValue(text);
                }
            }
        }
    }

    /** 第 {@code index} 个字段的标签文案键（顺序与输入框一致）。 */
    private static String fieldLabelKey(int index) {
        return switch (index) {
            case 0 -> "xiaoyu.dispatch.field_chance";
            case 1 -> "xiaoyu.dispatch.field_max";
            case 2 -> "xiaoyu.dispatch.field_min_player";
            default -> "xiaoyu.dispatch.field_max_player";
        };
    }

    /**
     * 第 {@code index} 个字段的「现值」文本：概率显示成 {@code 3000 / 10000}（照旧版界面的形状），
     * {@code -1} 翻译成「默认 / 不限」，因为 -1 在官方语义里是「这一项不设限制」。
     */
    private Component fieldValueText(int index) {
        int value = fieldValue(index);
        if (value < 0) {
            return Component.translatable(index <= 1 ? "xiaoyu.dispatch.value_default"
                    : "xiaoyu.dispatch.value_unlimited");
        }
        if (index == 0) {
            return Component.translatable("xiaoyu.dispatch.chance_value", value);
        }
        return Component.literal(Integer.toString(value));
    }

    private void resetSelected() {
        if (selected != null && selected.editable) {
            selected.reset();
        }
    }

    private void save() {
        JsonObject root = new JsonObject();
        if (eggMin != origEggMin) {
            root.addProperty("eggMin", eggMin);
        }
        if (eggChance != origEggChance) {
            root.addProperty("eggChance", eggChance);
        }
        root.add("roles", changedRows(roles));
        root.add("modifiers", changedRows(modifiers));
        ClientPlayNetworking.send(new DispatchApplyC2S(root.toString()));
        statusTicks = 100;
    }

    private JsonArray changedRows(List<Row> source) {
        JsonArray array = new JsonArray();
        for (Row row : source) {
            if (!row.changed()) {
                continue;
            }
            JsonObject item = new JsonObject();
            item.addProperty("id", row.id);
            // 只有四项刷新参数进包：启用/禁用归官方界面管（见 init() 里的说明），
            // 这里带 enabled 位只会让服务端误以为要改名单。
            if (row.editable) {
                item.addProperty("chance", row.chance);
                item.addProperty("max", row.max);
                item.addProperty("min", row.min);
                item.addProperty("maxPlayer", row.maxPlayer);
            } else {
                // 只读条目（模组作者禁止改刷新参数）一个数字都不发 —— 发了服务端也会挡。
                continue;
            }
            array.add(item);
        }
        return array;
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        graphics.drawCenteredString(this.font, this.title, this.width / 2, 14, 0xFFFFFF);

        renderList(graphics, mouseX, mouseY);
        renderDetail(graphics);
        renderEggGate(graphics);

        graphics.drawString(this.font, Component.translatable("xiaoyu.dispatch.hint"),
                panelX, this.height - 40, 0x808080, false);
        if (statusTicks > 0) {
            graphics.drawString(this.font, Component.translatable(statusKey),
                    panelX + 190, this.height - 40, 0x55FF55, false);
        }
    }

    private void renderList(GuiGraphics graphics, int mouseX, int mouseY) {
        int listBottom = this.height - LIST_BOTTOM_INSET;
        graphics.fill(PAD - 2, LIST_TOP - 2, PAD + listW + 2, listBottom + 2, 0x40000000);
        graphics.enableScissor(PAD, LIST_TOP, PAD + listW, listBottom);
        int y = LIST_TOP - scroll;
        for (Item item : visible) {
            if (y + ROW_HEIGHT >= LIST_TOP && y <= listBottom) {
                Row row = item.row();
                if (row == null) {
                    graphics.drawString(this.font, Component.translatable(item.headerKey()).withStyle(ChatFormatting.GOLD),
                            PAD + 2, y + 3, 0xFFFFFF, false);
                } else {
                    boolean hovered = mouseX >= PAD && mouseX <= PAD + listW
                            && mouseY >= y && mouseY < y + ROW_HEIGHT;
                    if (row == selected) {
                        graphics.fill(PAD, y, PAD + listW, y + ROW_HEIGHT, 0x80FFFFFF);
                    } else if (hovered) {
                        graphics.fill(PAD, y, PAD + listW, y + ROW_HEIGHT, 0x40FFFFFF);
                    }
                    // 尾巴上的 id 缩写先量出宽度，名字再按剩余宽度裁剪 —— 否则长名字会把它盖住
                    String tail = row.egg ? "★" : row.id.substring(0, Math.min(4, row.id.length()));
                    int tailW = this.font.width(tail);
                    int nameRoom = listW - 8 - tailW - 6;
                    String name = this.font.plainSubstrByWidth(row.displayName().getString(), Math.max(20, nameRoom));
                    int color = nameColor(row);
                    graphics.drawString(this.font, name, PAD + 3, y + 3, color, false);
                    graphics.drawString(this.font, tail, PAD + listW - tailW - 3, y + 3,
                            row.enabled ? 0x9A9A9A : 0xFF5555, false);
                }
            }
            y += ROW_HEIGHT;
        }
        graphics.disableScissor();
    }

    /** 禁用 = 红名；彩蛋 = 金黄；只读（模组作者禁止配置）= 灰；其余白。 */
    private int nameColor(Row row) {
        if (!row.enabled) {
            return 0xFF5555;
        }
        if (!row.editable) {
            return 0x808080;
        }
        return row.egg ? 0xFFD37A : 0xFFFFFF;
    }

    private void renderDetail(GuiGraphics graphics) {
        if (selected == null) {
            return;
        }
        graphics.drawString(this.font, selected.displayName(), panelX, LIST_TOP, nameColor(selected), false);
        graphics.drawString(this.font, selected.id + (selected.egg ? " ★" : ""), panelX, LIST_TOP + 11,
                0x808080, false);
        graphics.drawString(this.font,
                Component.translatable(selected.enabled ? "xiaoyu.dispatch.state_enabled"
                        : "xiaoyu.dispatch.state_disabled"),
                panelX + panelW - 150, LIST_TOP + 2,
                selected.enabled ? 0x55FF55 : 0xFF5555, false);

        // 标签 + 现值：输入框在右边，左边永远能看到「原来是多少」，
        // 概率照旧显示成 `3000 / 10000` 的形状（-1 显示成「默认」）。
        for (int i = 0; i < 4; i++) {
            int rowY = rowsTop + i * FIELD_STEP + 5;
            graphics.drawString(this.font, Component.translatable(fieldLabelKey(i)), panelX, rowY, 0xFFFFFF, false);
            graphics.drawString(this.font, fieldValueText(i), panelX + 76, rowY, 0xA0A0A0, false);
        }

        if (!selected.editable) {
            graphics.drawString(this.font, Component.translatable("xiaoyu.dispatch.readonly"),
                    panelX, rowsTop + FIELD_STEP * 4 + 2, 0xFF5555, false);
        }
        if (!selected.enabled) {
            graphics.drawString(this.font, Component.translatable("xiaoyu.dispatch.disabled_note"),
                    panelX, rowsTop + FIELD_STEP * 4 + (selected.editable ? 12 : 14), 0xFF8855, false);
        }
    }

    private void renderEggGate(GuiGraphics graphics) {
        graphics.fill(eggX, eggY, eggX + eggW, eggY + eggH, 0x60000000);
        if (compactEgg) {
            graphics.drawString(this.font, Component.translatable("xiaoyu.dispatch.egg_gate_compact", eggMin, eggChance),
                    eggX + 4, eggY + 7, 0xFFD37A, false);
            return;
        }
        graphics.drawString(this.font, Component.translatable("xiaoyu.dispatch.egg_gate"),
                eggX + 4, eggY + 4, 0xFFD37A, false);
        graphics.drawString(this.font, Component.translatable("xiaoyu.dispatch.egg_hint"),
                eggX + 4, eggY + 15, 0xC8A25A, false);
        graphics.drawString(this.font, Component.translatable("xiaoyu.dispatch.egg_min", eggMin),
                eggX + 4, eggY + 22, 0xFFFFFF, false);
        graphics.drawString(this.font, Component.translatable("xiaoyu.dispatch.egg_chance", eggChance),
                eggX + 4, eggY + 38, 0xFFFFFF, false);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        // 输入框里按回车 = 点右边的「确定」，省得来回切鼠标
        if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_ENTER
                || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_KP_ENTER) {
            for (int i = 0; i < fieldBoxes.size(); i++) {
                if (fieldBoxes.get(i).isFocused()) {
                    applyField(i);
                    return true;
                }
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void tick() {
        super.tick();
        if (statusTicks > 0) {
            statusTicks--;
        }
        // 选中条目被外部快照替换后，输入框要跟上（有焦点的框不动，正在输入的文字不能被覆盖）
        refreshFieldBoxes();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0 && mouseX >= PAD && mouseX <= PAD + listW
                && mouseY >= LIST_TOP && mouseY <= this.height - LIST_BOTTOM_INSET) {
            int index = (int) ((mouseY - LIST_TOP + scroll) / ROW_HEIGHT);
            if (index >= 0 && index < visible.size()) {
                Row row = visible.get(index).row();
                if (row != null) {
                    selected = row;
                    refreshFieldBoxes();
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double scrollX, double scrollY) {
        int maxScroll = Math.max(0, visible.size() * ROW_HEIGHT - (this.height - LIST_TOP - LIST_BOTTOM_INSET));
        scroll = (int) Math.max(0, Math.min(maxScroll, scroll - scrollY * ROW_HEIGHT * 2));
        return true;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
