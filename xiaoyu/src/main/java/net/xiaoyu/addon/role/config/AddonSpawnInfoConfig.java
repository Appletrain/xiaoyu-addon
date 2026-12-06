package net.xiaoyu.addon.role.config;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.wifi.starrailexpress.api.SRERole;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.admin.DispatchTerminalAdmin;
import org.agmas.noellesroles.config.NoellesRolesConfig;
import org.agmas.noellesroles.config.SpawnInfoConfig;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import net.xiaoyu.addon.role.catalog.AddonRoles;
import net.xiaoyu.addon.role.catalog.GaoxiaodiRoles;
import net.xiaoyu.addon.role.catalog.HuangRoles;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;
import net.xiaoyu.addon.role.catalog.TaiyuanRoles;
import net.xiaoyu.addon.role.catalog.YaqiRoles;
import net.xiaoyu.addon.role.catalog.YouhunRoles;
/**
 * 持久化并同步 {@code config/starrailexpress-spawninfo.json} 中本模组与第三方角色的生成参数。
 *
 * <p>显式维护版本化快照（{@code xiaoyu-spawninfo-full.json}、{@code xiaoyu-spawn-values.json}）
 * 与迁移元数据（{@code xiaoyu-spawn-meta.json}），保留合法的 {@code 0} 与 {@code -1} 语义，
 * 避免无条件归一化覆盖人工配置，并按修订号 / 更新时间决定恢复优先级。</p>
 */
public final class AddonSpawnInfoConfig {

    private static final int SCHEMA_VERSION = 2;
    private static final String SPAWNINFO_FILE_NAME = "starrailexpress-spawninfo.json";
    private static final String OWN_SNAPSHOT_FILE_NAME = "xiaoyu-spawn-values.json";
    private static final String PRELAUNCH_BACKUP_FILE_NAME = "xiaoyu-spawninfo-prelaunch.json";
    private static final String FULL_SNAPSHOT_FILE_NAME = "xiaoyu-spawninfo-full.json";
    private static final String META_FILE_NAME = "xiaoyu-spawn-meta.json";

    /** 若离线人工改过官方文件且其修改时间明显晚于终端快照（>2s），则优先采纳 preLaunch 备份。 */
    private static final long OFFLINE_MANUAL_EDIT_GRACE_MS = 2000L;

    private static JsonObject diskRootCache;
    private static boolean diskRootLoaded;

    private AddonSpawnInfoConfig() {
    }

    /** 在角色注册提交之后、以及服务器/客户端启动时调用（幂等）。 */
    public static void ensureEntry() {
        diskRootLoaded = false;
        diskRootCache = null;

        SpawnMeta meta = loadMeta();
        syncRevisionFromFiles(meta);

        // 先恢复当前权威磁盘条目，再按“离线手改 preLaunch vs 更高修订号版本化快照”有序补缺。
        restoreDroppedEntriesFromDisk();
        for (BackupSource source : orderedBackupSources()) {
            restoreMissingFromBackup(source.fileName(), source.label());
        }

        ensureEntry(AddonRoles.CHANGHONG_XIAN_ID, AddonRoles.CHANGHONG_XIAN, meta);
        ensureEntry(YaqiRoles.YAQI_ID, YaqiRoles.YAQI, meta);
        ensureEntry(TaiyuanRoles.TAIYUAN_ID, TaiyuanRoles.TAIYUAN, meta);
        ensureEntry(YouhunRoles.YOUHUN_ID, YouhunRoles.YOUHUN, meta);
        ensureEntry(HuangRoles.HUANG_ID, HuangRoles.HUANG, meta);
        ensureEntry(HuangRoles.THRALL_ID, HuangRoles.THRALL, meta);
        ensureEntry(GaoxiaodiRoles.GAOXIAODI_ID, GaoxiaodiRoles.GAOXIAODI, meta);
        ensureEntry(JiuhuRoles.JIUHU_ID, JiuhuRoles.JIUHU, meta);

        if (meta.dirty) {
            saveMetaQuietly(meta);
        }
    }

    record BackupSource(String fileName, String label, int schemaVersion, long revision, long timestampMs) {
    }

    private static List<BackupSource> orderedBackupSources() {
        return orderedBackupSources(FabricLoader.getInstance().getConfigDir());
    }

    static List<BackupSource> orderedBackupSources(Path configDir) {
        BackupSource full = inspectBackup(configDir.resolve(FULL_SNAPSHOT_FILE_NAME), FULL_SNAPSHOT_FILE_NAME, "整表快照");
        BackupSource own = inspectBackup(configDir.resolve(OWN_SNAPSHOT_FILE_NAME), OWN_SNAPSHOT_FILE_NAME, "旁路存档");
        BackupSource prelaunch = inspectBackup(configDir.resolve(PRELAUNCH_BACKUP_FILE_NAME), PRELAUNCH_BACKUP_FILE_NAME, "preLaunch 备份");

        long latestSnapshotTs = Math.max(full.timestampMs(), own.timestampMs());
        boolean preferPrelaunch = Files.isRegularFile(configDir.resolve(PRELAUNCH_BACKUP_FILE_NAME))
                && (latestSnapshotTs <= 0L || prelaunch.timestampMs() > latestSnapshotTs + OFFLINE_MANUAL_EDIT_GRACE_MS);

        List<BackupSource> snapshots = new ArrayList<>();
        snapshots.add(full);
        snapshots.add(own);
        snapshots.sort(Comparator.comparingInt(BackupSource::schemaVersion).reversed()
                .thenComparing(Comparator.comparingLong(BackupSource::revision).reversed())
                .thenComparing(Comparator.comparingLong(BackupSource::timestampMs).reversed()));

        List<BackupSource> ordered = new ArrayList<>(3);
        if (preferPrelaunch) {
            ordered.add(prelaunch);
            ordered.addAll(snapshots);
        } else {
            ordered.addAll(snapshots);
            ordered.add(prelaunch);
        }
        return ordered;
    }

    private static BackupSource inspectBackup(Path file, String fileName, String label) {
        int schema = 0;
        long revision = 0L;
        long timestampMs = 0L;
        if (Files.isRegularFile(file)) {
            try {
                timestampMs = Files.getLastModifiedTime(file).toMillis();
            } catch (IOException ignored) {
            }
            try {
                JsonElement el = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
                if (el.isJsonObject()) {
                    JsonObject obj = el.getAsJsonObject();
                    if (obj.has("schemaVersion")) {
                        schema = obj.get("schemaVersion").getAsInt();
                    } else if (obj.has("version")) {
                        schema = obj.get("version").getAsInt();
                    }
                    if (obj.has("revision")) {
                        revision = obj.get("revision").getAsLong();
                    }
                    if (obj.has("savedAtMillis")) {
                        timestampMs = Math.max(timestampMs, obj.get("savedAtMillis").getAsLong());
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return new BackupSource(fileName, label, schema, revision, timestampMs);
    }

    private static void syncRevisionFromFiles(SpawnMeta meta) {
        long maxRev = Math.max(1L, meta.revision);
        Path dir = FabricLoader.getInstance().getConfigDir();
        maxRev = Math.max(maxRev, inspectBackup(dir.resolve(FULL_SNAPSHOT_FILE_NAME), FULL_SNAPSHOT_FILE_NAME, "").revision());
        maxRev = Math.max(maxRev, inspectBackup(dir.resolve(OWN_SNAPSHOT_FILE_NAME), OWN_SNAPSHOT_FILE_NAME, "").revision());
        meta.revision = maxRev;
        DispatchTerminalAdmin.ensureRevisionAtLeast(maxRev);
    }

    private static void restoreDroppedEntriesFromDisk() {
        try {
            SpawnInfoConfig cfg = SpawnInfoConfig.instance();
            if (cfg == null || cfg.roleDetails == null || cfg.roleDetails.maps == null) {
                XiaoyuAddon.LOGGER.info("[xiaoyu] spawninfo 磁盘回读跳过：配置实例尚未就绪");
                return;
            }
            JsonObject root = diskRoot();
            if (root == null) {
                XiaoyuAddon.LOGGER.info("[xiaoyu] spawninfo 磁盘回读跳过：读不到配置文件");
                return;
            }
            int restored = restoreSection(root, "roleDetails", cfg.roleDetails.maps);
            int restoredMods = 0;
            if (cfg.modifierDetails != null && cfg.modifierDetails.maps != null) {
                restoredMods = restoreSection(root, "modifierDetails", cfg.modifierDetails.maps);
            }
            if (restored + restoredMods > 0) {
                SpawnInfoConfig.HANDLER.save();
            }
            XiaoyuAddon.LOGGER.info(
                    "[xiaoyu] spawninfo 磁盘回读完成：角色补回 {} 条 / 修饰符补回 {} 条（内存角色条目共 {} 条）",
                    restored, restoredMods, cfg.roleDetails.maps.size());
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 补回 spawninfo 条目失败（不影响游戏运行）: {}", t.toString());
        }
    }

    private static JsonObject diskRoot() {
        if (diskRootLoaded) {
            return diskRootCache;
        }
        diskRootLoaded = true;
        try {
            Path file = resolveSpawnInfoFile();
            if (file == null) {
                return null;
            }
            String text = Files.readString(file, StandardCharsets.UTF_8);
            JsonElement parsed = JsonParser.parseString(text);
            diskRootCache = parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
            return diskRootCache;
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.info("[xiaoyu] 读取 spawninfo 磁盘文件失败，退回默认值: {}", t.toString());
            return null;
        }
    }

    private static SpawnInfoConfig.SpawnInfo findOnDisk(JsonObject root, String sectionName, ResourceLocation id) {
        if (root == null) {
            return null;
        }
        try {
            JsonElement sectionEl = root.get(sectionName);
            if (sectionEl == null || !sectionEl.isJsonObject()) {
                return null;
            }
            JsonElement entriesEl = sectionEl.getAsJsonObject().get("entries");
            if (entriesEl == null || !entriesEl.isJsonArray()) {
                return null;
            }
            String target = id.toString();
            for (JsonElement element : entriesEl.getAsJsonArray()) {
                if (!element.isJsonObject()) {
                    continue;
                }
                JsonObject obj = element.getAsJsonObject();
                JsonElement key = obj.get("key");
                if (key == null || !key.isJsonPrimitive() || !target.equals(key.getAsString())) {
                    continue;
                }
                JsonElement valueEl = obj.get("value");
                if (valueEl == null || !valueEl.isJsonObject()) {
                    return null;
                }
                JsonObject value = valueEl.getAsJsonObject();
                return new SpawnInfoConfig.SpawnInfo(
                        intField(value, "minEnabledPlayer", -1),
                        intField(value, "maxEnabledPlayer", -1),
                        intField(value, "enableChance", -1),
                        intField(value, "maxSpawn", 1),
                        stringListField(value.get("map")));
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static Path resolveSpawnInfoFile() {
        Path byConfigDir = FabricLoader.getInstance().getConfigDir().resolve(SPAWNINFO_FILE_NAME);
        if (Files.isRegularFile(byConfigDir)) {
            return byConfigDir;
        }
        Path byGameDir = FabricLoader.getInstance().getGameDir().resolve("config").resolve(SPAWNINFO_FILE_NAME);
        return Files.isRegularFile(byGameDir) ? byGameDir : null;
    }

    /** 本模组全部 8 个角色的 id。 */
    private static ResourceLocation[] ownIds() {
        return new ResourceLocation[] {
                AddonRoles.CHANGHONG_XIAN_ID,
                YaqiRoles.YAQI_ID,
                TaiyuanRoles.TAIYUAN_ID,
                YouhunRoles.YOUHUN_ID,
                HuangRoles.HUANG_ID,
                HuangRoles.THRALL_ID,
                GaoxiaodiRoles.GAOXIAODI_ID,
                JiuhuRoles.JIUHU_ID
        };
    }

    private static Path ownSnapshotFile() {
        return FabricLoader.getInstance().getConfigDir().resolve(OWN_SNAPSHOT_FILE_NAME);
    }

    private static void snapshotAllEntries(Path file, long revision) throws IOException {
        SpawnInfoConfig cfg = SpawnInfoConfig.instance();
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", SCHEMA_VERSION);
        root.addProperty("revision", revision);
        root.addProperty("savedAtMillis", System.currentTimeMillis());
        root.add("roleDetails", dumpSection(cfg.roleDetails));
        root.add("modifierDetails", dumpSection(cfg.modifierDetails));
        writeSnapshot(file, root);
    }

    public static void saveDispatchChanges(boolean spawnChanged, boolean eggChanged) throws Exception {
        saveDispatchChanges(spawnChanged, eggChanged, DispatchTerminalAdmin.currentRevision());
    }

    /** 保存终端改动并同步修订号；序列化出错时原子回滚本次写入的所有文件。 */
    public static void saveDispatchChanges(boolean spawnChanged, boolean eggChanged, long revision) throws Exception {
        Path dir = FabricLoader.getInstance().getConfigDir();
        Path spawnFile = dir.resolve(SPAWNINFO_FILE_NAME);
        Path fullSnapshot = dir.resolve(FULL_SNAPSHOT_FILE_NAME);
        Path ownSnapshot = ownSnapshotFile();
        Path metaFile = dir.resolve(META_FILE_NAME);
        var eggHandler = NoellesRolesConfig.HANDLER.getHandler();
        Path eggFile = dir.resolve(eggHandler.getDefinition().name() + ".json");
        Map<Path, byte[]> previous = new LinkedHashMap<>();
        if (spawnChanged) {
            capture(previous, spawnFile);
            capture(previous, fullSnapshot);
            capture(previous, ownSnapshot);
            capture(previous, metaFile);
        }
        if (eggChanged) {
            capture(previous, eggFile);
        }
        try {
            if (spawnChanged) {
                var handler = SpawnInfoConfig.HANDLER.getHandler();
                handler.getSerializer().serialize(handler.getConfig());
                snapshotAllEntries(fullSnapshot, revision);
                snapshotOwnEntries(ownSnapshot, revision);
                SpawnMeta meta = loadMeta();
                meta.schemaVersion = SCHEMA_VERSION;
                meta.revision = revision;
                for (ResourceLocation id : ownIds()) {
                    meta.migratedRoles.put(id.toString(), SCHEMA_VERSION);
                }
                writeSnapshot(metaFile, meta.toJson());
            }
            if (eggChanged) {
                eggHandler.getSerializer().serialize(eggHandler.getConfig());
            }
        } catch (Exception failure) {
            for (Map.Entry<Path, byte[]> entry : previous.entrySet()) {
                try {
                    if (entry.getValue() == null) {
                        Files.deleteIfExists(entry.getKey());
                    } else {
                        writeAtomically(entry.getKey(), entry.getValue());
                    }
                } catch (IOException rollbackError) {
                    failure.addSuppressed(rollbackError);
                }
            }
            throw failure;
        }
    }

    private static void capture(Map<Path, byte[]> previous, Path file) throws IOException {
        previous.put(file, Files.notExists(file) ? null : Files.readAllBytes(file));
    }

    private static void writeSnapshot(Path file, JsonObject root) throws IOException {
        String json = new GsonBuilder().setPrettyPrinting().create().toJson(root);
        writeAtomically(file, json.getBytes(StandardCharsets.UTF_8));
    }

    private static void writeAtomically(Path file, byte[] bytes) throws IOException {
        Files.createDirectories(file.getParent());
        Path temporary = Files.createTempFile(file.getParent(), "xiaoyu-spawn-", ".tmp");
        try {
            Files.write(temporary, bytes);
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicFallback) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static JsonObject dumpSection(SpawnInfoConfig.RoleSpawnInfoEntries section) {
        JsonObject out = new JsonObject();
        out.addProperty("type", 1);
        JsonArray entries = new JsonArray();
        if (section != null && section.maps != null) {
            for (Map.Entry<ResourceLocation, SpawnInfoConfig.SpawnInfo> e : section.maps.entrySet()) {
                SpawnInfoConfig.SpawnInfo info = e.getValue();
                if (info == null) {
                    continue;
                }
                JsonObject entry = new JsonObject();
                entry.addProperty("key", e.getKey().toString());
                JsonObject value = new JsonObject();
                value.addProperty("minEnabledPlayer", info.minEnabledPlayer);
                value.addProperty("maxEnabledPlayer", info.maxEnabledPlayer);
                value.addProperty("enableChance", info.enableChance);
                value.addProperty("maxSpawn", info.maxSpawn);
                JsonArray maps = new JsonArray();
                for (String mapName : info.map) {
                    maps.add(mapName);
                }
                value.add("map", maps);
                entry.add("value", value);
                entries.add(entry);
            }
        }
        out.add("entries", entries);
        return out;
    }

    private static void restoreMissingFromBackup(String fileName, String label) {
        try {
            SpawnInfoConfig cfg = SpawnInfoConfig.instance();
            if (cfg == null || cfg.roleDetails == null || cfg.roleDetails.maps == null) {
                return;
            }
            Path file = FabricLoader.getInstance().getConfigDir().resolve(fileName);
            if (!Files.isRegularFile(file)) {
                XiaoyuAddon.LOGGER.info("[xiaoyu] {} 不存在，跳过补回：{}", label, file);
                return;
            }
            JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                return;
            }
            JsonObject root = parsed.getAsJsonObject();
            int roles = restoreSection(root, "roleDetails", cfg.roleDetails.maps);
            int mods = 0;
            if (cfg.modifierDetails != null && cfg.modifierDetails.maps != null) {
                mods = restoreSection(root, "modifierDetails", cfg.modifierDetails.maps);
            }
            if (roles + mods > 0) {
                SpawnInfoConfig.HANDLER.save();
            }
            XiaoyuAddon.LOGGER.info("[xiaoyu] {} 补回完成：角色 {} 条 / 修饰符 {} 条（引用文件 {}）",
                    label, roles, mods, file);
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 从 {} 补回 spawninfo 失败（不影响游戏运行）: {}", label, t.toString());
        }
    }

    private static void snapshotOwnEntries(Path file, long revision) throws IOException {
        SpawnInfoConfig cfg = SpawnInfoConfig.instance();
        JsonObject section = new JsonObject();
        section.addProperty("type", 1);
        JsonArray entries = new JsonArray();
        for (ResourceLocation id : ownIds()) {
            SpawnInfoConfig.SpawnInfo info = cfg.roleDetails.maps.get(id);
            if (info == null) {
                continue;
            }
            JsonObject entry = new JsonObject();
            entry.addProperty("key", id.toString());
            JsonObject value = new JsonObject();
            value.addProperty("minEnabledPlayer", info.minEnabledPlayer);
            value.addProperty("maxEnabledPlayer", info.maxEnabledPlayer);
            value.addProperty("enableChance", info.enableChance);
            value.addProperty("maxSpawn", info.maxSpawn);
            JsonArray maps = new JsonArray();
            for (String mapName : info.map) {
                maps.add(mapName);
            }
            value.add("map", maps);
            entry.add("value", value);
            entries.add(entry);
        }
        section.add("entries", entries);
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", SCHEMA_VERSION);
        root.addProperty("revision", revision);
        root.addProperty("savedAtMillis", System.currentTimeMillis());
        root.add("roleDetails", section);
        writeSnapshot(file, root);
    }

    private static int restoreSection(JsonObject root, String sectionName,
            java.util.HashMap<ResourceLocation, SpawnInfoConfig.SpawnInfo> target) {
        JsonElement sectionElement = root.get(sectionName);
        if (sectionElement == null || !sectionElement.isJsonObject()) {
            return 0;
        }
        JsonElement entriesElement = sectionElement.getAsJsonObject().get("entries");
        if (entriesElement == null || !entriesElement.isJsonArray()) {
            return 0;
        }
        int restored = 0;
        for (JsonElement element : entriesElement.getAsJsonArray()) {
            if (!element.isJsonObject()) {
                continue;
            }
            JsonObject obj = element.getAsJsonObject();
            JsonElement keyElement = obj.get("key");
            JsonElement valueElement = obj.get("value");
            if (keyElement == null || !keyElement.isJsonPrimitive() || valueElement == null
                    || !valueElement.isJsonObject()) {
                continue;
            }
            ResourceLocation id = ResourceLocation.tryParse(keyElement.getAsString());
            if (id == null || target.containsKey(id)) {
                continue;
            }
            JsonObject value = valueElement.getAsJsonObject();
            target.put(id, new SpawnInfoConfig.SpawnInfo(
                    intField(value, "minEnabledPlayer", -1),
                    intField(value, "maxEnabledPlayer", -1),
                    intField(value, "enableChance", -1),
                    intField(value, "maxSpawn", 1),
                    stringListField(value.get("map"))));
            restored++;
        }
        return restored;
    }

    private static int intField(JsonObject obj, String name, int fallback) {
        JsonElement element = obj.get(name);
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isNumber()
                ? element.getAsInt() : fallback;
    }

    private static ArrayList<String> stringListField(JsonElement element) {
        ArrayList<String> out = new ArrayList<>();
        if (element != null && element.isJsonArray()) {
            for (JsonElement item : element.getAsJsonArray()) {
                if (item.isJsonPrimitive()) {
                    out.add(item.getAsString());
                }
            }
        }
        return out;
    }

    private static void ensureEntry(ResourceLocation id, SRERole role, SpawnMeta meta) {
        try {
            SpawnInfoConfig cfg = SpawnInfoConfig.instance();
            if (cfg == null || cfg.roleDetails == null || cfg.roleDetails.maps == null || role == null) {
                return;
            }

            String key = id.toString();
            SpawnInfoConfig.SpawnInfo existing = cfg.roleDetails.maps.get(id);
            if (existing != null) {
                if (meta.migratedVersion(key) < SCHEMA_VERSION) {
                    migrateLegacyAutoWrittenOnce(id, existing, role);
                    meta.markMigrated(key, SCHEMA_VERSION);
                }
                return;
            }

            SpawnInfoConfig.SpawnInfo fromDisk = findOnDisk(diskRoot(), "roleDetails", id);
            if (fromDisk != null) {
                cfg.roleDetails.maps.put(id, fromDisk);
                SpawnInfoConfig.HANDLER.save();
                meta.markMigrated(key, SCHEMA_VERSION);
                XiaoyuAddon.LOGGER.info(
                        "[xiaoyu] spawninfo 沿用磁盘条目: {} (maxSpawn={}, enableChance={}, minPlayer={}, maxPlayer={})",
                        id, fromDisk.maxSpawn, fromDisk.enableChance,
                        fromDisk.minEnabledPlayer, fromDisk.maxEnabledPlayer);
                return;
            }

            // 保留角色声明中的 0 与 -1 语义（例如高小弟 enableChance=0，游魂 maxSpawn=0）
            cfg.roleDetails.maps.put(id, new SpawnInfoConfig.SpawnInfo(
                    role.defaultEnableNeedPlayerCount,
                    role.defaultEnableMaxPlayerCount,
                    role.defaultEnableChance,
                    role.defaultMaxCount,
                    role.defaultSpawnMaps));
            SpawnInfoConfig.HANDLER.save();
            meta.markMigrated(key, SCHEMA_VERSION);
            XiaoyuAddon.LOGGER.info(
                    "[xiaoyu] spawninfo 已补写条目: {} (maxSpawn={}, enableChance={}, minPlayer={}, maxPlayer={})",
                    id, role.defaultMaxCount, role.defaultEnableChance,
                    role.defaultEnableNeedPlayerCount, role.defaultEnableMaxPlayerCount);
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 补写 spawninfo 失败（不影响游戏运行）: {}", t.toString());
        }
    }

    private static final Map<ResourceLocation, Map<Integer, Integer>> LEGACY_CHANCE_UPGRADES = Map.of(
            AddonRoles.CHANGHONG_XIAN_ID, Map.of(7000, 3000, 5000, 3000, 4080, 3000, 200, 3000),
            YaqiRoles.YAQI_ID, Map.of(200, 5000, 5000, -1));

    /**
     * 仅针对 v1 未记入 {@code xiaoyu-spawn-meta.json} 的历史配置执行一次显式版本迁移；
     * 一旦升到 {@link #SCHEMA_VERSION}，后续重启永远保留管理员设置（包括合法的 {@code 0}）。
     */
    private static void migrateLegacyAutoWrittenOnce(ResourceLocation id, SpawnInfoConfig.SpawnInfo info, SRERole role) {
        boolean changed = false;
        Map<Integer, Integer> chanceTable = LEGACY_CHANCE_UPGRADES.get(id);
        if (chanceTable != null && info.maxSpawn == 1 && (info.map == null || info.map.isEmpty())
                && info.maxEnabledPlayer <= 0 && (info.minEnabledPlayer == -1 || info.minEnabledPlayer == 0
                || info.minEnabledPlayer == role.defaultEnableNeedPlayerCount)) {
            Integer upgraded = chanceTable.get(info.enableChance);
            if (upgraded != null && upgraded != info.enableChance) {
                info.enableChance = upgraded;
                changed = true;
            }
            if (role.defaultEnableNeedPlayerCount > 0 && (info.minEnabledPlayer == -1 || info.minEnabledPlayer == 0)) {
                info.minEnabledPlayer = role.defaultEnableNeedPlayerCount;
                changed = true;
            }
        }
        // v1 期遗留：若 v1 RoleSpawnProfile.Builder 未显式传 maxPlayerCount(-1) 导致自动写入了 0，
        // 在无地图/默认阈值特征下迁移至角色声明的 -1；迁移后标记 schemaVersion=2，不再重复猜测。
        if (role.defaultEnableMaxPlayerCount == -1 && info.maxEnabledPlayer == 0
                && info.minEnabledPlayer == role.defaultEnableNeedPlayerCount
                && (info.map == null || info.map.isEmpty())) {
            info.maxEnabledPlayer = -1;
            changed = true;
        }
        if (changed) {
            SpawnInfoConfig.HANDLER.save();
            XiaoyuAddon.LOGGER.info("[xiaoyu] spawninfo 已按 schemaVersion={} 一次性迁移 {}", SCHEMA_VERSION, id);
        }
    }

    private static SpawnMeta loadMeta() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve(META_FILE_NAME);
        SpawnMeta meta = new SpawnMeta();
        if (!Files.isRegularFile(file)) {
            return meta;
        }
        try {
            JsonElement parsed = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8));
            if (!parsed.isJsonObject()) {
                return meta;
            }
            JsonObject obj = parsed.getAsJsonObject();
            if (obj.has("schemaVersion")) {
                meta.schemaVersion = obj.get("schemaVersion").getAsInt();
            }
            if (obj.has("revision")) {
                meta.revision = obj.get("revision").getAsLong();
            }
            if (obj.has("migratedRoles") && obj.get("migratedRoles").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : obj.getAsJsonObject("migratedRoles").entrySet()) {
                    if (e.getValue().isJsonPrimitive() && e.getValue().getAsJsonPrimitive().isNumber()) {
                        meta.migratedRoles.put(e.getKey(), e.getValue().getAsInt());
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return meta;
    }

    private static void saveMetaQuietly(SpawnMeta meta) {
        try {
            Path file = FabricLoader.getInstance().getConfigDir().resolve(META_FILE_NAME);
            writeSnapshot(file, meta.toJson());
            meta.dirty = false;
        } catch (IOException e) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 写入 {} 失败: {}", META_FILE_NAME, e.toString());
        }
    }

    private static final class SpawnMeta {
        int schemaVersion = SCHEMA_VERSION;
        long revision = 1L;
        final Map<String, Integer> migratedRoles = new LinkedHashMap<>();
        boolean dirty = false;

        int migratedVersion(String roleId) {
            return migratedRoles.getOrDefault(roleId, 0);
        }

        void markMigrated(String roleId, int ver) {
            Integer prev = migratedRoles.get(roleId);
            if (prev == null || prev < ver) {
                migratedRoles.put(roleId, ver);
                dirty = true;
            }
        }

        JsonObject toJson() {
            JsonObject obj = new JsonObject();
            obj.addProperty("schemaVersion", schemaVersion);
            obj.addProperty("revision", revision);
            JsonObject migrated = new JsonObject();
            for (Map.Entry<String, Integer> e : migratedRoles.entrySet()) {
                migrated.addProperty(e.getKey(), e.getValue());
            }
            obj.add("migratedRoles", migrated);
            return obj;
        }
    }
}
