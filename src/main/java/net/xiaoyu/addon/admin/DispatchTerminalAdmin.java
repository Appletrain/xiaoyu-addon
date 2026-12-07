package net.xiaoyu.addon.admin;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.habitrain.core.api.menu.MenuGateApi;
import io.wifi.starrailexpress.api.EggRole;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.TMMRoles;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.item.AddonItems;
import net.xiaoyu.addon.network.DispatchSnapshotS2C;
import net.xiaoyu.addon.role.config.AddonSpawnInfoConfig;
import org.agmas.harpymodloader.config.HarpyModLoaderConfig;
import org.agmas.harpymodloader.modifiers.HMLModifiers;
import org.agmas.harpymodloader.modifiers.SREModifier;
import org.agmas.noellesroles.config.NoellesRolesConfig;
import org.agmas.noellesroles.config.SpawnInfoConfig;
import org.agmas.noellesroles.config.SpawnInfoConfig.SpawnInfo;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 「角色概率生成修改终端」的服务端逻辑：把全部已注册角色的刷新参数打包给客户端，
 * 验证提交并持久化写回配置。
 */
public final class DispatchTerminalAdmin {

    private static final int MAX_ROWS = 384;
    private static final long SAVE_INTERVAL = TimeUnit.MILLISECONDS.toNanos(250);
    private static final long SESSION_DURATION = TimeUnit.MINUTES.toNanos(15);
    private static final Gson GSON = new Gson();
    private static final Object ADMIN_LOCK = new Object();
    private static final AtomicLong CONFIG_REVISION = new AtomicLong(1L);
    private static final Map<UUID, EditSession> SESSIONS = new HashMap<>();
    private static final Set<String> REQUEST_KEYS = Set.of(
            "session", "revision", "eggMin", "eggChance", "roles", "modifiers");
    private static final Set<String> ROW_KEYS = Set.of("id", "chance", "max", "min", "maxPlayer");

    private DispatchTerminalAdmin() {
    }

    public static long currentRevision() {
        return CONFIG_REVISION.get();
    }

    public static void ensureRevisionAtLeast(long minRevision) {
        if (minRevision > 0) {
            CONFIG_REVISION.accumulateAndGet(minRevision, Math::max);
        }
    }

    /**
     * 权限校验：OP2 管理员，或未开作弊的集成单人房主，且必须未被 Core 菜单门禁拦截。
     */
    public static boolean isUnlocked(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        MinecraftServer server = player.getServer();
        boolean privileged = player.hasPermissions(2)
                || (server != null && server.isSingleplayerOwner(player.getGameProfile()));
        return privileged && !MenuGateApi.isBlocked(player);
    }

    public static void closeFor(ServerPlayer player) {
        if (player == null) {
            return;
        }
        synchronized (ADMIN_LOCK) {
            SESSIONS.remove(player.getUUID());
        }
    }

    public static void clearAll() {
        synchronized (ADMIN_LOCK) {
            SESSIONS.clear();
        }
    }

    /** 右键终端时发出配置快照，并为当前玩家 UUID 建立编辑会话。 */
    public static void openFor(ServerPlayer player) {
        if (player == null || player.hasDisconnected()) {
            return;
        }
        if (!isUnlocked(player) || !ServerPlayNetworking.canSend(player, DispatchSnapshotS2C.ID)) {
            player.displayClientMessage(Component.translatable("xiaoyu.dispatch.no_permission"), false);
            return;
        }
        synchronized (ADMIN_LOCK) {
            sendSnapshotLocked(player, true, null);
        }
    }

    private static void sendSnapshotLocked(ServerPlayer player, boolean open, String status) {
        long revision = CONFIG_REVISION.get();
        JsonObject snapshot = buildSnapshot(revision);
        long now = System.nanoTime();
        EditSession previous = SESSIONS.get(player.getUUID());
        EditSession session = new EditSession(
                UUID.randomUUID().toString(),
                revision,
                now + SESSION_DURATION,
                previous == null ? now : previous.nextApplyAt(),
                snapshot,
                indexRows(snapshot.getAsJsonArray("roles")),
                indexRows(snapshot.getAsJsonArray("modifiers")));
        SESSIONS.put(player.getUUID(), session);
        snapshot.addProperty("session", session.token());
        if (status != null) {
            snapshot.addProperty("status", status);
        }
        ServerPlayNetworking.send(player, new DispatchSnapshotS2C(GSON.toJson(snapshot), open));
    }

    private static Map<String, JsonObject> indexRows(JsonArray rows) {
        Map<String, JsonObject> indexed = new HashMap<>();
        for (JsonElement row : rows) {
            JsonObject object = row.getAsJsonObject();
            indexed.put(object.get("id").getAsString(), object);
        }
        return indexed;
    }

    public static JsonObject buildSnapshot() {
        return buildSnapshot(CONFIG_REVISION.get());
    }

    private static JsonObject buildSnapshot(long revision) {
        NoellesRolesConfig serverConfig = NoellesRolesConfig.instance();
        HarpyModLoaderConfig hp = HarpyModLoaderConfig.HANDLER.instance();
        JsonObject root = new JsonObject();
        root.addProperty("revision", revision);
        root.addProperty("eggMin", serverConfig.minPlayerForEggRoles);
        root.addProperty("eggChance", serverConfig.chanceOfEggRoles);

        JsonArray roles = new JsonArray();
        TMMRoles.ROLES.values().stream()
                .sorted(Comparator.comparing(role -> role.identifier().toString()))
                .forEach(role -> roles.add(roleToJson(role, hp)));
        root.add("roles", roles);

        JsonArray modifiers = new JsonArray();
        HMLModifiers.MODIFIERS.stream()
                .sorted(Comparator.comparing(modifier -> modifier.identifier().toString()))
                .forEach(modifier -> modifiers.add(modifierToJson(modifier, hp)));
        root.add("modifiers", modifiers);
        return root;
    }

    private static JsonObject roleToJson(SRERole role, HarpyModLoaderConfig hp) {
        SpawnInfo info = spawnInfoOf(role);
        JsonObject json = new JsonObject();
        json.addProperty("id", role.identifier().toString());
        json.addProperty("chance", info.enableChance);
        json.addProperty("max", info.maxSpawn);
        json.addProperty("min", info.minEnabledPlayer);
        json.addProperty("maxPlayer", info.maxEnabledPlayer);
        json.addProperty("defChance", role.defaultEnableChance);
        json.addProperty("defMax", role.defaultMaxCount);
        json.addProperty("defMin", role.defaultEnableNeedPlayerCount);
        json.addProperty("defMaxPlayer", role.defaultEnableMaxPlayerCount);
        json.addProperty("egg", role instanceof EggRole);
        json.addProperty("editable", role.canSetSpawnInfoInConfig());
        json.addProperty("enabled", !isRoleDisabled(role, hp));
        return json;
    }

    private static JsonObject modifierToJson(SREModifier modifier, HarpyModLoaderConfig hp) {
        SpawnInfo info = modifierSpawnInfoOf(modifier);
        JsonObject json = new JsonObject();
        json.addProperty("id", modifier.identifier().toString());
        json.addProperty("chance", info.enableChance);
        json.addProperty("max", info.maxSpawn);
        json.addProperty("min", info.minEnabledPlayer);
        json.addProperty("maxPlayer", info.maxEnabledPlayer);
        json.addProperty("defChance", modifier.defaultEnableChance);
        json.addProperty("defMax", modifier.defaultMaxCount);
        json.addProperty("defMin", modifier.defaultNeedPlayerCount);
        json.addProperty("defMaxPlayer", modifier.defaultMaxPlayerCount);
        json.addProperty("editable", modifier.canSetSpawnInfoInConfig());
        json.addProperty("enabled", !isModifierDisabled(modifier, hp));
        return json;
    }

    private static boolean isRoleDisabled(SRERole role, HarpyModLoaderConfig hp) {
        return hp.disabled != null && hp.disabled.contains(role.identifier().toString());
    }

    private static boolean isModifierDisabled(SREModifier modifier, HarpyModLoaderConfig hp) {
        return hp.disabledModifiers != null && hp.disabledModifiers.contains(modifier.identifier().toString());
    }

    private static SpawnInfo spawnInfoOf(SRERole role) {
        return SpawnInfoConfig.instance().roleDetails.maps.getOrDefault(role.identifier(), role.spawnInfo);
    }

    private static SpawnInfo modifierSpawnInfoOf(SREModifier modifier) {
        return SpawnInfoConfig.instance().modifierDetails.maps.getOrDefault(modifier.identifier(), modifier.spawnInfo);
    }

    /** 在服务端线程验证整批变更，确认存盘并推进全局修订号后才同步给客户端。 */
    public static void apply(ServerPlayer player, String json) {
        if (player == null || player.hasDisconnected()) {
            return;
        }
        if (!isUnlocked(player) || !ServerPlayNetworking.canSend(player, DispatchSnapshotS2C.ID)) {
            closeFor(player);
            player.displayClientMessage(Component.translatable("xiaoyu.dispatch.no_permission"), false);
            return;
        }
        synchronized (ADMIN_LOCK) {
            applyLocked(player, json);
        }
    }

    private static void applyLocked(ServerPlayer player, String json) {
        EditSession session = SESSIONS.get(player.getUUID());
        long now = System.nanoTime();
        if (session == null || now - session.expiresAt() >= 0) {
            SESSIONS.remove(player.getUUID());
            player.displayClientMessage(Component.translatable("xiaoyu.dispatch.expired"), false);
            return;
        }
        if (now - session.nextApplyAt() < 0) {
            return;
        }
        SESSIONS.put(player.getUUID(), session.withNextApplyAt(now + SAVE_INTERVAL));

        if (json == null || json.isBlank()) {
            sendSnapshotLocked(player, false, "xiaoyu.dispatch.denied");
            return;
        }

        NoellesRolesConfig egg = NoellesRolesConfig.instance();
        int oldEggMin = egg.minPlayerForEggRoles;
        int oldEggChance = egg.chanceOfEggRoles;
        int eggMin;
        int eggChance;
        List<SpawnChange> changes = new ArrayList<>();
        try {
            JsonElement parsedRoot = JsonParser.parseString(json);
            if (!parsedRoot.isJsonObject()) {
                throw new IllegalArgumentException("Dispatch payload must be a JSON object");
            }
            JsonObject request = parsedRoot.getAsJsonObject();
            if (!REQUEST_KEYS.containsAll(request.keySet())) {
                throw new IllegalArgumentException("Unexpected dispatch fields");
            }
            String reqToken = requireString(request, "session");
            if (!session.token().equals(reqToken)) {
                throw new EditConflict();
            }
            if (!request.has("revision")) {
                throw new IllegalArgumentException("Missing dispatch revision");
            }
            long reqRevision = readLongStrict(request.get("revision"));
            if (reqRevision != session.revision()) {
                throw new EditConflict();
            }
            JsonArray roles = rows(request, "roles");
            JsonArray modifiers = rows(request, "modifiers");
            if (roles.size() + modifiers.size() > MAX_ROWS) {
                throw new IllegalArgumentException("Too many dispatch rows");
            }
            eggMin = readChange(request, session.snapshot(), "eggMin", oldEggMin, 1, 64);
            eggChance = readChange(request, session.snapshot(), "eggChance", oldEggChance, 0, 100);
            if ((request.has("eggMin") || request.has("eggChance"))
                    && (session.snapshot().get("eggMin").getAsInt() != oldEggMin
                    || session.snapshot().get("eggChance").getAsInt() != oldEggChance)) {
                // 另一位管理员修改了全局彩蛋门参数：避免在过时基线上做耦合编辑
                throw new EditConflict();
            }
            collectChanges(roles, session.roles(), false, changes);
            collectChanges(modifiers, session.modifiers(), true, changes);
        } catch (EditConflict ignored) {
            sendSnapshotLocked(player, false, "xiaoyu.dispatch.conflict");
            return;
        } catch (RuntimeException invalid) {
            sendSnapshotLocked(player, false, "xiaoyu.dispatch.denied");
            return;
        }

        boolean eggChanged = eggMin != oldEggMin || eggChance != oldEggChance;
        if (changes.isEmpty() && !eggChanged) {
            sendSnapshotLocked(player, false, "xiaoyu.dispatch.no_changes");
            return;
        }
        long nextRevision = CONFIG_REVISION.get() + 1L;
        try {
            egg.minPlayerForEggRoles = eggMin;
            egg.chanceOfEggRoles = eggChance;
            changes.forEach(SpawnChange::apply);
            AddonSpawnInfoConfig.saveDispatchChanges(!changes.isEmpty(), eggChanged, nextRevision);
            CONFIG_REVISION.set(nextRevision);
        } catch (Exception failure) {
            egg.minPlayerForEggRoles = oldEggMin;
            egg.chanceOfEggRoles = oldEggChance;
            changes.forEach(SpawnChange::undo);
            XiaoyuAddon.LOGGER.error("[xiaoyu] 无法保存调度终端提交", failure);
            sendSnapshotLocked(player, false, "xiaoyu.dispatch.save_failed");
            return;
        }
        if (eggChanged && player.getServer() != null) {
            NoellesRolesConfig.HANDLER.syncToClient(player.getServer());
        }
        XiaoyuAddon.LOGGER.info("[xiaoyu] 调度配置已由 {} 保存（rev={}, {} 个生成条目，彩蛋配置变动={}）",
                player.getName().getString(), nextRevision, changes.size(), eggChanged);
        sendSnapshotLocked(player, false, "xiaoyu.dispatch.applied");
    }

    private static JsonArray rows(JsonObject request, String key) {
        if (!request.has(key)) {
            return new JsonArray();
        }
        JsonElement el = request.get(key);
        if (el == null || !el.isJsonArray()) {
            throw new IllegalArgumentException("Dispatch field must be array: " + key);
        }
        return el.getAsJsonArray();
    }

    private static String requireString(JsonObject obj, String key) {
        JsonElement el = obj.get(key);
        if (el == null || !el.isJsonPrimitive() || !el.getAsJsonPrimitive().isString()) {
            throw new IllegalArgumentException("Expected string field: " + key);
        }
        return el.getAsString();
    }

    private static void collectChanges(JsonArray rows, Map<String, JsonObject> baseline, boolean modifiers,
                                       List<SpawnChange> changes) {
        SpawnInfoConfig config = SpawnInfoConfig.instance();
        Map<ResourceLocation, SpawnInfo> entries = modifiers ? config.modifierDetails.maps : config.roleDetails.maps;
        Set<ResourceLocation> seen = new HashSet<>();
        for (JsonElement row : rows) {
            if (row == null || !row.isJsonObject()) {
                throw new IllegalArgumentException("Invalid dispatch row element");
            }
            JsonObject edit = row.getAsJsonObject();
            if (!ROW_KEYS.containsAll(edit.keySet())) {
                throw new IllegalArgumentException("Unexpected dispatch row fields");
            }
            String name = requireString(edit, "id");
            ResourceLocation id = ResourceLocation.tryParse(name);
            JsonObject original = baseline.get(name);
            if (id == null || original == null || !seen.add(id) || !original.get("editable").getAsBoolean()) {
                throw new IllegalArgumentException("Invalid dispatch row: " + name);
            }
            if (modifiers) {
                SREModifier modifier = HMLModifiers.getModifier(id);
                if (modifier == null || !modifier.canSetSpawnInfoInConfig()) {
                    throw new EditConflict();
                }
                addChange(changes, entries, id, original, edit, modifier.spawnInfo, modifier::setSpawnInfo);
            } else {
                SRERole role = TMMRoles.ROLES.get(id);
                if (role == null || !role.canSetSpawnInfoInConfig()) {
                    throw new EditConflict();
                }
                addChange(changes, entries, id, original, edit, role.spawnInfo, role::setSpawnInfo);
            }
        }
    }

    private static void addChange(List<SpawnChange> changes, Map<ResourceLocation, SpawnInfo> entries,
                                  ResourceLocation id, JsonObject baseline, JsonObject edit, SpawnInfo bound,
                                  java.util.function.Consumer<SpawnInfo> bind) {
        SpawnInfo previous = entries.get(id);
        SpawnInfo live = Objects.requireNonNullElse(previous, bound);
        int chance = readChange(edit, baseline, "chance", live.enableChance, -1, 10000);
        int max = readChange(edit, baseline, "max", live.maxSpawn, -1, 64);
        int min = readChange(edit, baseline, "min", live.minEnabledPlayer, -1, 100);
        int maxPlayer = readChange(edit, baseline, "maxPlayer", live.maxEnabledPlayer, -1, 100);
        if (chance == live.enableChance && max == live.maxSpawn && min == live.minEnabledPlayer
                && maxPlayer == live.maxEnabledPlayer) {
            return;
        }
        int baseMin = baseline.get("min").getAsInt();
        int baseMaxPlayer = baseline.get("maxPlayer").getAsInt();
        if (min >= 0 && maxPlayer > 0 && min > maxPlayer) {
            // 若是并发编辑把另一端人数边界改窄导致的交错，返回 EditConflict 提示刷新重编而非直接 denied
            if (live.minEnabledPlayer != baseMin || live.maxEnabledPlayer != baseMaxPlayer) {
                throw new EditConflict();
            }
            throw new IllegalArgumentException("Minimum players exceeds maximum players");
        }
        SpawnInfo replacement = new SpawnInfo(min, maxPlayer, chance, max, live.map);
        changes.add(new SpawnChange(entries, id, previous, bound, replacement, bind));
    }

    private static int readChange(JsonObject edit, JsonObject baseline, String key, int live, int min, int max) {
        if (!edit.has(key)) {
            return live;
        }
        int parsed = readIntStrict(edit.get(key));
        if (parsed < min || parsed > max) {
            throw new IllegalArgumentException("Dispatch value outside accepted range: " + key);
        }
        if (parsed != live && baseline.get(key).getAsInt() != live) {
            throw new EditConflict();
        }
        return parsed;
    }

    private static int readIntStrict(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("Dispatch values must be integers");
        }
        BigDecimal bd = new BigDecimal(value.getAsString());
        return bd.intValueExact();
    }

    private static long readLongStrict(JsonElement value) {
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("Dispatch revision must be integer");
        }
        BigDecimal bd = new BigDecimal(value.getAsString());
        return bd.longValueExact();
    }

    private record EditSession(String token, long revision, long expiresAt, long nextApplyAt, JsonObject snapshot,
                               Map<String, JsonObject> roles, Map<String, JsonObject> modifiers) {
        EditSession withNextApplyAt(long time) {
            return new EditSession(token, revision, expiresAt, time, snapshot, roles, modifiers);
        }
    }

    private record SpawnChange(Map<ResourceLocation, SpawnInfo> entries, ResourceLocation id, SpawnInfo previous,
                               SpawnInfo bound, SpawnInfo replacement, java.util.function.Consumer<SpawnInfo> bind) {
        void apply() {
            entries.put(id, replacement);
            bind.accept(replacement);
        }

        void undo() {
            if (previous == null) {
                entries.remove(id);
            } else {
                entries.put(id, previous);
            }
            bind.accept(bound);
        }
    }

    private static final class EditConflict extends RuntimeException {
    }

    /** 命令 {@code /xiaoyu terminal} 用：给执行者一个终端。 */
    public static void giveTerminal(ServerPlayer player) {
        if (player != null) {
            player.getInventory().add(new ItemStack(AddonItems.DISPATCH_TERMINAL));
        }
    }
}
