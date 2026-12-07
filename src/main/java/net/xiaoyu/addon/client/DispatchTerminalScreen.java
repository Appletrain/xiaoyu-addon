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
import java.nio.charset.StandardCharsets;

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
        final boolean enabled;
        final int defChance;
        final int defMax;
        final int defMin;
        final int defMaxPlayer;
        final boolean egg;
        final boolean editable;
        private final int origChance;
        private final int origMax;
        private final int origMin;
        private final int origMaxPlayer;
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
            this.defChance = json.get("defChance").getAsInt();
            this.defMax = json.get("defMax").getAsInt();
            this.defMin = json.get("defMin").getAsInt();
            this.defMaxPlayer = json.has("defMaxPlayer") ? json.get("defMaxPlayer").getAsInt() : -1;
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
            this.maxPlayer = this.defMaxPlayer;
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
    private int replyTicks;
    private String session;
    private long revision;
    private String statusKey = "xiaoyu.dispatch.saved";

    /**
     * 四项刷新参数的输入框 + 「确定」按钮（2026-10-29 按小鱼要求改成手输）。
     *
     * <p>顺序与 renderDetail 的四个标签一致：0 概率 / 1 每局上限 / 2 最低人数 / 3 最高人数。
     * 用 {@code EditBox} 而不是自绘，是为了直接拿到光标、选区、退格与 IME 行为。
     */
    private final List<EditBox> fieldBoxes = new ArrayList<>();

    // 布局（init 里按窗口尺寸算一次，render/点击都用同一套，避免各行算各的）
    static final class Layout {
        final int listW;
        final int panelX;
        final int panelW;
        final int ctrlX;
        final int rowsTop;
        final int rowsBottom;
        final int bottomY;
        final int hintY;
        final int eggX;
        final int eggY;
        final int eggW;
        final int eggH;
        final boolean compactEgg;
        final int eggBtnMinMinusX;
        final int eggBtnMinMinusY;
        final int eggBtnMinMinusW;
        final int eggBtnMinPlusX;
        final int eggBtnMinPlusY;
        final int eggBtnMinPlusW;
        final int eggBtnChanceMinusX;
        final int eggBtnChanceMinusY;
        final int eggBtnChanceMinusW;
        final int eggBtnChancePlusX;
        final int eggBtnChancePlusY;
        final int eggBtnChancePlusW;
        final int compactTextMaxW;

        private Layout(
                int listW,
                int panelX,
                int panelW,
                int ctrlX,
                int rowsTop,
                int rowsBottom,
                int bottomY,
                int hintY,
                int eggX,
                int eggY,
                int eggW,
                int eggH,
                boolean compactEgg,
                int eggBtnMinMinusX,
                int eggBtnMinMinusY,
                int eggBtnMinMinusW,
                int eggBtnMinPlusX,
                int eggBtnMinPlusY,
                int eggBtnMinPlusW,
                int eggBtnChanceMinusX,
                int eggBtnChanceMinusY,
                int eggBtnChanceMinusW,
                int eggBtnChancePlusX,
                int eggBtnChancePlusY,
                int eggBtnChancePlusW,
                int compactTextMaxW) {
            this.listW = listW;
            this.panelX = panelX;
            this.panelW = panelW;
            this.ctrlX = ctrlX;
            this.rowsTop = rowsTop;
            this.rowsBottom = rowsBottom;
            this.bottomY = bottomY;
            this.hintY = hintY;
            this.eggX = eggX;
            this.eggY = eggY;
            this.eggW = eggW;
            this.eggH = eggH;
            this.compactEgg = compactEgg;
            this.eggBtnMinMinusX = eggBtnMinMinusX;
            this.eggBtnMinMinusY = eggBtnMinMinusY;
            this.eggBtnMinMinusW = eggBtnMinMinusW;
            this.eggBtnMinPlusX = eggBtnMinPlusX;
            this.eggBtnMinPlusY = eggBtnMinPlusY;
            this.eggBtnMinPlusW = eggBtnMinPlusW;
            this.eggBtnChanceMinusX = eggBtnChanceMinusX;
            this.eggBtnChanceMinusY = eggBtnChanceMinusY;
            this.eggBtnChanceMinusW = eggBtnChanceMinusW;
            this.eggBtnChancePlusX = eggBtnChancePlusX;
            this.eggBtnChancePlusY = eggBtnChancePlusY;
            this.eggBtnChancePlusW = eggBtnChancePlusW;
            this.compactTextMaxW = compactTextMaxW;
        }

        static Layout compute(int width, int height) {
            int listW = Math.max(110, Math.min(190, (int) (width * 0.34)));
            int panelX = PAD + listW + 10;
            int panelW = Math.max(150, width - panelX - PAD);
            // 输入框贴在右侧，由 panelW 反推 —— 否则窄窗口下 ctrlX 会退到 panelX，把左侧标签盖住
            int ctrlX = panelX + Math.max(118, panelW - 106);
            int rowsTop = LIST_TOP + 30;
            int rowsBottom = rowsTop + 3 * FIELD_STEP + 12;
            int bottomY = height - 24;
            int hintY = bottomY - 12;

            int fullEggH = 66;
            int fullEggW = Math.min(220, panelW);
            int fullEggY = hintY - 6 - fullEggH;
            boolean compactEgg = fullEggY < rowsBottom + 24;

            if (compactEgg) {
                int eggX = panelX;
                int eggW = panelW;
                int eggH = 22;
                int eggY = hintY - 4 - eggH;
                int btnY = eggY + 3;
                int minMinusX = eggX + eggW - 94;
                int minPlusX = eggX + eggW - 74;
                int chanceMinusX = eggX + eggW - 52;
                int chancePlusX = eggX + eggW - 26;
                int compactTextMaxW = Math.max(0, minMinusX - (eggX + 4) - 4);
                return new Layout(
                        listW, panelX, panelW, ctrlX, rowsTop, rowsBottom, bottomY, hintY,
                        eggX, eggY, eggW, eggH, true,
                        minMinusX, btnY, 18,
                        minPlusX, btnY, 18,
                        chanceMinusX, btnY, 24,
                        chancePlusX, btnY, 24,
                        compactTextMaxW);
            }

            int eggW = fullEggW;
            int eggH = fullEggH;
            int eggX = panelX + panelW - eggW;
            int eggY = fullEggY;
            int minMinusX = eggX + eggW - 48;
            int minMinusY = eggY + 26;
            int minPlusX = eggX + eggW - 26;
            int chanceMinusX = eggX + eggW - 58;
            int chanceMinusY = eggY + 44;
            int chancePlusX = eggX + eggW - 30;
            return new Layout(
                    listW, panelX, panelW, ctrlX, rowsTop, rowsBottom, bottomY, hintY,
                    eggX, eggY, eggW, eggH, false,
                    minMinusX, minMinusY, 20,
                    minPlusX, minMinusY, 20,
                    chanceMinusX, chanceMinusY, 26,
                    chancePlusX, chanceMinusY, 26,
                    0);
        }
    }

    private Layout layout;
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
        selected = null;
        parse(snapshotJson);
        replyTicks = 0;
        statusTicks = 100;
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
        session = null;
        revision = 0L;
        try {
            JsonObject root = JsonParser.parseString(snapshotJson).getAsJsonObject();
            session = root.has("session") ? root.get("session").getAsString() : null;
            revision = root.has("revision") ? root.get("revision").getAsLong() : 0L;
            if (root.has("status")) {
                statusKey = root.get("status").getAsString();
            }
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
        fieldBoxes.clear();
        // ---------- 布局 ----------
        layout = Layout.compute(this.width, this.height);
        listW = layout.listW;
        panelX = layout.panelX;
        panelW = layout.panelW;
        ctrlX = layout.ctrlX;
        rowsTop = layout.rowsTop;
        eggX = layout.eggX;
        eggY = layout.eggY;
        eggW = layout.eggW;
        eggH = layout.eggH;
        compactEgg = layout.compactEgg;
        int bottomY = layout.bottomY;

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
        addRenderableWidget(button("-1", layout.eggBtnMinMinusX, layout.eggBtnMinMinusY,
                layout.eggBtnMinMinusW, () -> eggMin = Math.max(1, eggMin - 1)));
        addRenderableWidget(button("+1", layout.eggBtnMinPlusX, layout.eggBtnMinPlusY,
                layout.eggBtnMinPlusW, () -> eggMin = Math.min(64, eggMin + 1)));
        addRenderableWidget(button("-5%", layout.eggBtnChanceMinusX, layout.eggBtnChanceMinusY,
                layout.eggBtnChanceMinusW, () -> eggChance = Math.max(0, eggChance - 5)));
        addRenderableWidget(button("+5%", layout.eggBtnChancePlusX, layout.eggBtnChancePlusY,
                layout.eggBtnChancePlusW, () -> eggChance = Math.min(100, eggChance + 5)));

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
        return Button.builder(Component.literal(label), b -> {
            if (replyTicks == 0) {
                action.run();
            }
        }).bounds(x, y, w, 16).build();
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
        switch (index) {
            case 0 -> selected.chance = Math.max(-1, Math.min(10000, value));
            case 1 -> selected.max = Math.max(-1, Math.min(64, value));
            case 2 -> selected.min = Math.max(-1, Math.min(100, value));
            default -> selected.maxPlayer = Math.max(-1, Math.min(100, value));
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
            for (EditBox box : fieldBoxes) {
                box.setFocused(false);
            }
            refreshFieldBoxes();
        }
    }

    private void save() {
        statusTicks = 100;
        if (session == null || !ClientPlayNetworking.canSend(DispatchApplyC2S.ID)) {
            statusKey = "xiaoyu.dispatch.expired";
            return;
        }
        JsonObject root = new JsonObject();
        if (eggMin != origEggMin) {
            root.addProperty("eggMin", eggMin);
        }
        if (eggChance != origEggChance) {
            root.addProperty("eggChance", eggChance);
        }
        JsonArray roleChanges = changedRows(roles);
        JsonArray modifierChanges = changedRows(modifiers);
        if (root.size() == 0 && roleChanges.isEmpty() && modifierChanges.isEmpty()) {
            statusKey = "xiaoyu.dispatch.no_changes";
            return;
        }
        root.addProperty("session", session);
        if (revision > 0L) {
            root.addProperty("revision", revision);
        }
        root.add("roles", roleChanges);
        root.add("modifiers", modifierChanges);
        String json = root.toString();
        if (json.getBytes(StandardCharsets.UTF_8).length > DispatchApplyC2S.MAX_BYTES) {
            statusKey = "xiaoyu.dispatch.too_large";
            return;
        }
        ClientPlayNetworking.send(new DispatchApplyC2S(json));
        replyTicks = 60;
        statusKey = "xiaoyu.dispatch.saved";
    }

    private JsonArray changedRows(List<Row> source) {
        JsonArray array = new JsonArray();
        for (Row row : source) {
            if (!row.editable || !row.changed()) {
                continue;
            }
            JsonObject item = new JsonObject();
            item.addProperty("id", row.id);
            if (row.chance != row.origChance) {
                item.addProperty("chance", row.chance);
            }
            if (row.max != row.origMax) {
                item.addProperty("max", row.max);
            }
            if (row.min != row.origMin) {
                item.addProperty("min", row.min);
            }
            if (row.maxPlayer != row.origMaxPlayer) {
                item.addProperty("maxPlayer", row.maxPlayer);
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

        Component hintText = Component.translatable("xiaoyu.dispatch.hint");
        int hintY = layout.hintY;
        if (statusTicks > 0) {
            int color = ("xiaoyu.dispatch.applied".equals(statusKey) || "xiaoyu.dispatch.saved".equals(statusKey))
                    ? 0x55FF55 : 0xFF6666;
            Component statusText = Component.translatable(statusKey);
            int hintW = this.font.width(hintText);
            int statusW = this.font.width(statusText);
            if (hintW + 12 + statusW <= layout.panelW) {
                graphics.drawString(this.font, hintText, layout.panelX, hintY, 0x808080, false);
                graphics.drawString(this.font, statusText, layout.panelX + layout.panelW - statusW, hintY, color, false);
            } else {
                String clippedStatus = this.font.plainSubstrByWidth(statusText.getString(), layout.panelW);
                graphics.drawString(this.font, clippedStatus, layout.panelX, hintY, color, false);
            }
        } else {
            String clippedHint = this.font.plainSubstrByWidth(hintText.getString(), layout.panelW);
            graphics.drawString(this.font, clippedHint, layout.panelX, hintY, 0x808080, false);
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
        Component stateText = Component.translatable(selected.enabled
                ? "xiaoyu.dispatch.state_enabled"
                : "xiaoyu.dispatch.state_disabled");
        int stateW = this.font.width(stateText);
        int stateX = Math.max(layout.panelX + 80, layout.panelX + layout.panelW - stateW);
        int nameMaxW = Math.max(20, stateX - layout.panelX - 6);
        String clippedName = this.font.plainSubstrByWidth(selected.displayName().getString(), nameMaxW);
        graphics.drawString(this.font, clippedName, layout.panelX, LIST_TOP, nameColor(selected), false);
        String subId = this.font.plainSubstrByWidth(selected.id + (selected.egg ? " ★" : ""), layout.panelW);
        graphics.drawString(this.font, subId, layout.panelX, LIST_TOP + 11, 0x808080, false);
        graphics.drawString(this.font, stateText, stateX, LIST_TOP + 2,
                selected.enabled ? 0x55FF55 : 0xFF5555, false);

        // 标签 + 现值：输入框在右边，左边永远能看到「原来是多少」，
        // 概率照旧显示成 `3000 / 10000` 的形状（-1 显示成「默认」）。
        int valueMaxW = Math.max(20, layout.ctrlX - (layout.panelX + 76) - 4);
        for (int i = 0; i < 4; i++) {
            int rowY = layout.rowsTop + i * FIELD_STEP + 5;
            graphics.drawString(this.font, Component.translatable(fieldLabelKey(i)), layout.panelX, rowY, 0xFFFFFF, false);
            String valueStr = this.font.plainSubstrByWidth(fieldValueText(i).getString(), valueMaxW);
            graphics.drawString(this.font, valueStr, layout.panelX + 76, rowY, 0xA0A0A0, false);
        }

        int noteY = layout.rowsBottom + 4;
        if (!selected.editable) {
            String readonlyStr = this.font.plainSubstrByWidth(
                    Component.translatable("xiaoyu.dispatch.readonly").getString(), layout.panelW);
            graphics.drawString(this.font, readonlyStr, layout.panelX, noteY, 0xFF5555, false);
            noteY += 11;
        }
        if (!selected.enabled) {
            String disabledStr = this.font.plainSubstrByWidth(
                    Component.translatable("xiaoyu.dispatch.disabled_note").getString(), layout.panelW);
            graphics.drawString(this.font, disabledStr, layout.panelX, noteY, 0xFF8855, false);
        }
    }

    private void renderEggGate(GuiGraphics graphics) {
        graphics.fill(layout.eggX, layout.eggY, layout.eggX + layout.eggW, layout.eggY + layout.eggH, 0x60000000);
        if (layout.compactEgg) {
            String compactStr = this.font.plainSubstrByWidth(
                    Component.translatable("xiaoyu.dispatch.egg_gate_compact", eggChance, eggMin).getString(),
                    layout.compactTextMaxW);
            graphics.drawString(this.font, compactStr,
                    layout.eggX + 4, layout.eggY + 7, 0xFFD37A, false);
            return;
        }
        graphics.drawString(this.font, Component.translatable("xiaoyu.dispatch.egg_gate"),
                layout.eggX + 4, layout.eggY + 4, 0xFFD37A, false);
        graphics.drawString(this.font, Component.translatable("xiaoyu.dispatch.egg_hint"),
                layout.eggX + 4, layout.eggY + 15, 0xC8A25A, false);
        int minMaxW = Math.max(20, layout.eggBtnMinMinusX - (layout.eggX + 4) - 4);
        String minStr = this.font.plainSubstrByWidth(
                Component.translatable("xiaoyu.dispatch.egg_min", eggMin).getString(), minMaxW);
        graphics.drawString(this.font, minStr, layout.eggX + 4, layout.eggY + 30, 0xFFFFFF, false);
        int chanceMaxW = Math.max(20, layout.eggBtnChanceMinusX - (layout.eggX + 4) - 4);
        String chanceStr = this.font.plainSubstrByWidth(
                Component.translatable("xiaoyu.dispatch.egg_chance", eggChance).getString(), chanceMaxW);
        graphics.drawString(this.font, chanceStr, layout.eggX + 4, layout.eggY + 48, 0xFFFFFF, false);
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
        if (replyTicks > 0 && --replyTicks == 0) {
            statusKey = "xiaoyu.dispatch.no_reply";
            statusTicks = 100;
        }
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
