package net.xiaoyu.addon.role.config;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;
import org.agmas.noellesroles.config.SpawnInfoConfig;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;

import net.xiaoyu.addon.role.catalog.AddonRoles;
import net.xiaoyu.addon.role.catalog.GaoxiaodiRoles;
import net.xiaoyu.addon.role.catalog.HuangRoles;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;
import net.xiaoyu.addon.role.catalog.TaiyuanRoles;
import net.xiaoyu.addon.role.catalog.YaqiRoles;
import net.xiaoyu.addon.role.catalog.YouhunRoles;
/**
 * 把长虹仙按**源 Mod 原生格式**写进 {@code config/starrailexpress-spawninfo.json}。
 *
 * 背景（一手核对）：
 * <ul>
 * <li>该文件由 {@code org.agmas.noellesroles.config.SpawnInfoConfig} 用 Cloth Config 管理，
 * 结构是 {@code roleDetails.maps: HashMap<ResourceLocation, SpawnInfo>}，每一项形如
 * <pre>
 * { "key": "noellesroles:attendant",
 *   "value": { "minEnabledPlayer": -1, "enableChance": -1, "maxEnabledPlayer": -1, "maxSpawn": 1, "map": [] } }
 * </pre></li>
 * <li>默认表由 {@code RoleSpawnInfoEntries.createDefaultRoleInfo()} 从**实时注册表**生成，
 * 只跳过 {@code canSetSpawnInfoInConfig()==false} 的角色 —— 我们的角色默认就在允许名单里；</li>
 * <li>但**源 Mod 从不调用 {@code HANDLER.save()}**：文件已存在时 Cloth 只读不写，
 * 所以第三方新角色永远等不到自己出现在文件里（实测：文件里没有 {@code xiaoyu:changhong_xian}）。</li>
 * </ul>
 *
 * 本类做的就是把这条"缺的写盘"补上：注册完角色后把条目塞进内存表并 save 一次。
 * <ul>
 * <li><b>幂等</b>：条目已存在就直接返回，绝不覆盖玩家手改过的 maxSpawn / enableChance 等值；
 * 唯一的例外是 {@link #upgradeLegacyChance}：只有当条目仍然**完全是上一版自动写入的样子**
 * （7000 / maxSpawn=1 / 无人数门槛 / 无地图限制）时，才把刷新概率升级为当前默认值；</li>
 * <li><b>不破坏其它角色</b>：save() 序列化的是"文件值 + 默认值"合并后的完整内存表，
 * 其它角色的设置与顺序都不受影响；</li>
 * <li><b>失败不影响游戏</b>：整体 try/catch，最坏情况只是这一条没落盘（日志里有 warn）。</li>
 * </ul>
 */
public final class AddonSpawnInfoConfig {

    /** 源 Mod 的刷新配置文件（AutoConfig 落盘名）。 */
    private static final String SPAWNINFO_FILE_NAME = "starrailexpress-spawninfo.json";

    /** 本模组自己的旁路存档文件名（见 {@link #snapshotOwnEntries()} 的注释）。 */
    private static final String OWN_SNAPSHOT_FILE_NAME = "xiaoyu-spawn-values.json";

    /**
     * preLaunch 备份文件名（由 {@link net.xiaoyu.addon.XiaoyuPrelaunch} 在官方读取前写入）。
     *
     * <p>官方在初始化早期先反序列化、再 {@code HANDLER.save()} 回写，第三方条目在那一步就没了。
     * 唯一来得及的时机是 {@code preLaunch}，所以这里再存一份「启动瞬间的原始文件」。
     */
    private static final String PRELAUNCH_BACKUP_FILE_NAME = "xiaoyu-spawninfo-prelaunch.json";

    /**
     * 整表快照文件名（终端每次保存后写入）：**所有**模组的刷新条目，不只我们四个。
     *
     * <p>与 {@link #OWN_SNAPSHOT_FILE_NAME} 的区别：那份只保我们自己的角色，这份连别的 addon
     * 的角色与修饰符一起保，重启后谁被官方适配器丢了就补谁。
     */
    private static final String FULL_SNAPSHOT_FILE_NAME = "xiaoyu-spawninfo-full.json";

    /**
     * 本模组自己的「旁路存档」：只存我们四个角色的刷新数值。
     *
     * <p>为什么还要这么一份（2026-10-29 实机踩到）：官方那份 spawninfo 会在启动过程中被
     * {@code HANDLER.save()} 用「内存表」重写一遍，而内存表在反序列化时已经把第三方角色丢了，
     * 于是文件里我们的四条连同服主改过的数字一起消失 —— 等我们再去读盘时已经读不到。
     * 独立文件不经过官方的适配器，谁也别想覆盖它。
     */
    /** 磁盘 JSON 的解析结果缓存（一次启动只读一次盘，缺失/失败时也是 null 且不再重试）。 */
    private static JsonObject diskRootCache;
    private static boolean diskRootLoaded;

    private AddonSpawnInfoConfig() {
    }

    /** 在角色注册之后、以及服务器/客户端启动时各调一次（幂等）。 */
    public static void ensureEntry() {
        // ⚠️ 顺序（2026-10-29 定）：先旁路存档（我们自己的文件，绝对可信）→ 再两份整表备份
        //    → 再官方文件补回 → 最后逐个补写缺失项。官方文件这一层可能已经被别人 save 过
        //    （内容已丢），所以它只能当「没有备份时的兜底」，不能当权威。
        applyOwnSnapshot();
        // 2026-10-29 追加：官方适配器只保留「默认表里已存在」的 key，**别的 addon 的角色也一并被丢**。
        // 所以除了我们自己的四条，还要按「终端保存时的整表快照」和「preLaunch 原始文件」把
        // 所有第三方条目补回内存 —— 只补缺失项，官方角色与已存在的条目一个字节都不动。
        restoreMissingFromBackup(FULL_SNAPSHOT_FILE_NAME, "整表快照");
        restoreMissingFromBackup(PRELAUNCH_BACKUP_FILE_NAME, "preLaunch 备份");
        // 官方的 RoleSpawnInfoEntriesAdapter.deserialize() 只覆盖「默认表里已存在的 key」，
        // 而默认表是 createDefaultRoleInfo() 按**当时**的 TMMRoles.ROLES 现造的。
        // 配置文件在角色注册之前就被读进来了，所以第三方角色（我们 + 别的 addon）写在文件里的
        // 数值会被整条丢弃 —— 若不补回，光看内存就会以为「没有条目」，
        // 随后的补写会用角色默认值覆盖服主刚在终端里改好的概率（重启即还原）。
        restoreDroppedEntriesFromDisk();
        // 每个本模组的角色都要有自己的一条 —— 否则源 Mod 的 applyRoleChanceFromConfig()
        // 因为 getSpawnInfo() 返回 null 而跳过覆盖，角色就**永远不会出现在配置文件里**，
        // 服主既看不到也改不了刷新概率（只能改代码常量）。
        ensureEntry(AddonRoles.CHANGHONG_XIAN_ID, AddonRoles.CHANGHONG_XIAN);
        ensureEntry(YaqiRoles.YAQI_ID, YaqiRoles.YAQI);
        // 2026-10-22 补：太渊 / 游魂 之前漏了，服主在配置文件与 Cloth 界面里根本看不到这两个角色
        //   · 太渊：enableChance=-1、maxSpawn=1（每局必进杀手池，最终由杀手池等权抽取）
        //   · 游魂：maxSpawn=0（永远不随机生成，只能由太渊转化）
        ensureEntry(TaiyuanRoles.TAIYUAN_ID, TaiyuanRoles.TAIYUAN);
        ensureEntry(YouhunRoles.YOUHUN_ID, YouhunRoles.YOUHUN);
        // 2026-10-31 补：荒（彩蛋杀手，阿蒙同参数）+ 高小弟（概率 0，只由荒绑定带出）
        ensureEntry(HuangRoles.HUANG_ID, HuangRoles.HUANG);
        ensureEntry(GaoxiaodiRoles.GAOXIAODI_ID, GaoxiaodiRoles.GAOXIAODI);
        // 2026-11-29：酒狐（平民，max 1 / ≥8 人 / enableChance 5000）
        ensureEntry(JiuhuRoles.JIUHU_ID, JiuhuRoles.JIUHU);
    }

    /**
     * 把「文件里有、内存里没有」的刷新条目补回内存（角色 + 修饰符两份）。
     *
     * <p>为什么需要（2026-10-29 实机踩到）：官方 {@code RoleSpawnInfoEntriesAdapter#deserialize}
     * 第 108 行只在 {@code resultMap.containsKey(rl)} 时才采用文件里的值，否则**直接忽略**；
     * 而 {@code resultMap} 的底子是 {@code createDefaultRoleInfo()} —— 它遍历的是**那一刻**的
     * {@code TMMRoles.ROLES}。配置在角色注册之前就被读入，于是所有第三方角色（本模组 + 其它 addon）
     * 在文件里的数值全被丢掉：重启后内存里没有条目 → 本类的补写逻辑判定"缺失"→ 用角色默认值写回
     * → 服主在终端里改的概率被静默还原。官方角色不受影响（它们的 key 在默认表里）。
     *
     * <p>所以这里绕开适配器，自己解析一遍磁盘上的 JSON，把「文件有、内存没有」的条目塞回内存，
     * 顺序上必须早于本类任何一次 {@code save()}（否则写盘就把文件里的值也抹掉了）。
     *
     * <p>只补缺失项：内存里已有的（官方角色等）一律不动。
     */
    private static void restoreDroppedEntriesFromDisk() {
        try {
            SpawnInfoConfig cfg = SpawnInfoConfig.instance();
            if (cfg == null || cfg.roleDetails == null || cfg.roleDetails.maps == null) {
                // 诊断（2026-10-29）：这里曾静默 return，导致「补回」到底跑没跑完全看不出来。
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
            // 2026-10-29 第三道保险：上面「只补缺失」的理论在实机上没生效（日志显示补回 0 条、
            // 随后又用默认值补写了 4 条）。原因没查清之前，先让**磁盘值对我们自己的角色绝对优先**：
            // 文件里有这条就覆盖内存（也顺手把适配器留下的默认值改回磁盘值），文件里没有才保留默认。
            syncOwnEntriesFromDisk(root);
            XiaoyuAddon.LOGGER.info(
                    "[xiaoyu] spawninfo 磁盘回读完成：角色补回 {} 条 / 修饰符补回 {} 条（内存角色条目共 {} 条）",
                    restored, restoredMods, cfg.roleDetails.maps.size());
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 补回 spawninfo 条目失败（不影响游戏运行）: {}", t.toString());
        }
    }

    /**
     * 读一次磁盘上的 spawninfo JSON 并缓存（读不到就缓存 null，本局不再重试）。
     *
     * <p>缓存的意义：补写逻辑会按角色逐个问「磁盘上有没有这一条」，逐个读盘没必要。
     */
    private static JsonObject diskRoot() {
        if (diskRootLoaded) {
            return diskRootCache;
        }
        diskRootLoaded = true;
        Path file = resolveSpawnInfoFile();
        if (file == null) {
            XiaoyuAddon.LOGGER.info(
                    "[xiaoyu] spawninfo 找不到磁盘文件（configDir={} / gameDir/config）",
                    FabricLoader.getInstance().getConfigDir());
            return null;
        }
        try {
            diskRootCache = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
            // 诊断（2026-10-29）：实机上出现过「文件里明明有我们四条、补回却报 0 条」的矛盾，
            // 所以把「到底读的哪个文件、多大、两段各多少条」一次性打出来，一条日志就能对齐现场。
            XiaoyuAddon.LOGGER.info(
                    "[xiaoyu] spawninfo 磁盘文件已读取：{} ({} 字节, roleDetails {} 条, modifierDetails {} 条)",
                    file.toAbsolutePath(), Files.size(file),
                    countEntries(diskRootCache, "roleDetails"), countEntries(diskRootCache, "modifierDetails"));
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] spawninfo 磁盘文件解析失败 {}: {}", file, t.toString());
        }
        return diskRootCache;
    }

    /** 数一数某一段 {@code entries} 有多少条（只用于日志诊断）。 */
    private static int countEntries(JsonObject root, String sectionName) {
        if (root == null) {
            return 0;
        }
        JsonElement section = root.get(sectionName);
        if (section == null || !section.isJsonObject()) {
            return 0;
        }
        JsonElement entries = section.getAsJsonObject().get("entries");
        return entries != null && entries.isJsonArray() ? entries.getAsJsonArray().size() : 0;
    }

    /**
     * 从磁盘 JSON 里取某一个 id 的条目（角色用 {@code roleDetails}，修饰符用 {@code modifierDetails}）。
     *
     * <p>这是「补回」的第二道保险：即便整批补回因为时序问题没跑成，单个角色补写时也优先沿用
     * 磁盘上的数值，而不是用角色默认值把它盖掉。
     *
     * @return 磁盘上的条目；没有/解析不出来返回 {@code null}
     */
    private static SpawnInfoConfig.SpawnInfo findOnDisk(JsonObject root, String sectionName, ResourceLocation id) {
        if (root == null) {
            return null;
        }
        JsonElement sectionElement = root.get(sectionName);
        if (sectionElement == null || !sectionElement.isJsonObject()) {
            return null;
        }
        JsonElement entriesElement = sectionElement.getAsJsonObject().get("entries");
        if (entriesElement == null || !entriesElement.isJsonArray()) {
            return null;
        }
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
            if (!id.toString().equals(keyElement.getAsString())) {
                continue;
            }
            JsonObject value = valueElement.getAsJsonObject();
            return new SpawnInfoConfig.SpawnInfo(
                    intField(value, "minEnabledPlayer", -1),
                    intField(value, "maxEnabledPlayer", -1),
                    intField(value, "enableChance", -1),
                    intField(value, "maxSpawn", 1),
                    stringListField(value.get("map")));
        }
        return null;
    }

    /**
     * 找到磁盘上的 `starrailexpress-spawninfo.json`：优先 Fabric 的 config 目录，
     * 退而求其次用「游戏根目录 /config」。
     *
     * <p>为什么要两个候选：专用服的启动参数有时会把 config 目录指到别处，
     * 而 AutoConfig 实际落盘的位置可能就跟 FabricLoader 报的不一致（2026-10-29 排查用）。
     *
     * @return 存在的文件路径；都不存在返回 {@code null}
     */
    private static Path resolveSpawnInfoFile() {
        Path byConfigDir = FabricLoader.getInstance().getConfigDir().resolve(SPAWNINFO_FILE_NAME);
        if (Files.isRegularFile(byConfigDir)) {
            return byConfigDir;
        }
        Path byGameDir = FabricLoader.getInstance().getGameDir().resolve("config").resolve(SPAWNINFO_FILE_NAME);
        return Files.isRegularFile(byGameDir) ? byGameDir : null;
    }

    /** 本模组四个角色的 id（补回 / 强制同步 / 旁路存档都只动这几条）。 */
    private static ResourceLocation[] ownIds() {
        return new ResourceLocation[] {
                AddonRoles.CHANGHONG_XIAN_ID,
                YaqiRoles.YAQI_ID,
                TaiyuanRoles.TAIYUAN_ID,
                YouhunRoles.YOUHUN_ID
        };
    }

    /** 旁路存档的路径（Fabric 的 config 目录）。 */
    private static Path ownSnapshotFile() {
        return FabricLoader.getInstance().getConfigDir().resolve(OWN_SNAPSHOT_FILE_NAME);
    }

    /**
     * {@code preLaunch} 阶段会把官方文件复制到 {@code PRELAUNCH_BACKUP_FILE_NAME}（实现见
     * {@link net.xiaoyu.addon.XiaoyuPrelaunch}：那个类在 preLaunch 执行，只能碰 FabricLoader，
     * 不能引用本类或 {@link XiaoyuAddon}，所以复制逻辑写在它那边、文件名两边各留一份常量）。
     */

    /**
     * 把当前内存里的**整张**刷新表快照到独立文件（终端保存成功后调用）。
     *
     * <p>为什么要整表：官方的适配器丢的是「所有第三方 addon 的条目」，只保我们四个的话，
     * 别人做的角色在重启后照样回到默认值。存整表之后，启动时按「缺谁补谁」恢复即可。
     */
    public static void snapshotAllEntries() {
        try {
            SpawnInfoConfig cfg = SpawnInfoConfig.instance();
            if (cfg == null) {
                return;
            }
            JsonObject root = new JsonObject();
            root.addProperty("version", 1);
            root.add("roleDetails", dumpSection(cfg.roleDetails));
            root.add("modifierDetails", dumpSection(cfg.modifierDetails));
            Path file = FabricLoader.getInstance().getConfigDir().resolve(FULL_SNAPSHOT_FILE_NAME);
            Files.writeString(file, new GsonBuilder().setPrettyPrinting().create().toJson(root),
                    StandardCharsets.UTF_8);
            XiaoyuAddon.LOGGER.info("[xiaoyu] spawninfo 整表快照已写入：{}（角色 {} 条 / 修饰符 {} 条）",
                    file, cfg.roleDetails == null || cfg.roleDetails.maps == null ? 0 : cfg.roleDetails.maps.size(),
                    cfg.modifierDetails == null || cfg.modifierDetails.maps == null ? 0 : cfg.modifierDetails.maps.size());
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 写 spawninfo 整表快照失败（不影响游戏运行）: {}", t.toString());
        }
    }

    /** 把一段 {@code roleDetails}/{@code modifierDetails} 内存表导成官方文件里的同款结构。 */
    private static JsonObject dumpSection(SpawnInfoConfig.RoleSpawnInfoEntries section) {
        JsonObject out = new JsonObject();
        out.addProperty("type", 1);
        JsonArray entries = new JsonArray();
        if (section != null && section.maps != null) {
            for (java.util.Map.Entry<ResourceLocation, SpawnInfoConfig.SpawnInfo> e : section.maps.entrySet()) {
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

    /**
     * 从一份备份文件里补回「内存里没有」的条目（角色 + 修饰符），补完 save 一次。
     *
     * @param fileName 备份文件名（config 目录下）
     * @param label    日志里显示的备份名
     */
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
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                    .getAsJsonObject();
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

    /**
     * 把本模组四条当前内存值写进旁路存档（终端保存成功后调用）。
     *
     * <p>写的是一个**独立文件**，格式与官方一致（{@code roleDetails.entries}），
     * 这样读回来可以直接复用 {@link #findOnDisk}。它不经过官方适配器，所以不会被丢掉。
     */
    public static void snapshotOwnEntries() {
        try {
            SpawnInfoConfig cfg = SpawnInfoConfig.instance();
            if (cfg == null || cfg.roleDetails == null || cfg.roleDetails.maps == null) {
                return;
            }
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
            root.add("roleDetails", section);

            Path file = ownSnapshotFile();
            Files.createDirectories(file.getParent());
            Files.writeString(file,
                    new GsonBuilder().setPrettyPrinting().create().toJson(root),
                    StandardCharsets.UTF_8);
            XiaoyuAddon.LOGGER.info("[xiaoyu] spawninfo 旁路存档已写入：{}（{} 条）", file, entries.size());
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 写 spawninfo 旁路存档失败（不影响游戏运行）: {}", t.toString());
        }
    }

    /**
     * 用旁路存档里的值覆盖内存里我们自己那四条（启动时最先执行）。
     *
     * <p>这是「重启后概率变回默认」的最终兜底：官方那份 spawninfo 可能在启动早期就被
     * {@code HANDLER.save()} 用（已丢失第三方条目的）内存表重写，而旁路存档不在这条链路上，
     * 只要它存在，服主改过的数字就一定找得回来。
     */
    private static void applyOwnSnapshot() {
        try {
            Path file = ownSnapshotFile();
            if (!Files.isRegularFile(file)) {
                return;
            }
            SpawnInfoConfig cfg = SpawnInfoConfig.instance();
            if (cfg == null || cfg.roleDetails == null || cfg.roleDetails.maps == null) {
                return;
            }
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            boolean changed = false;
            for (ResourceLocation id : ownIds()) {
                SpawnInfoConfig.SpawnInfo saved = findOnDisk(root, "roleDetails", id);
                if (saved == null) {
                    continue;
                }
                cfg.roleDetails.maps.put(id, new SpawnInfoConfig.SpawnInfo(
                        saved.minEnabledPlayer,
                        saved.maxEnabledPlayer,
                        saved.enableChance,
                        saved.maxSpawn,
                        new ArrayList<>(saved.map)));
                changed = true;
                XiaoyuAddon.LOGGER.info(
                        "[xiaoyu] spawninfo 旁路存档生效：{} (maxSpawn={}, enableChance={}, minPlayer={}, maxPlayer={}, map={})",
                        id, saved.maxSpawn, saved.enableChance,
                        saved.minEnabledPlayer, saved.maxEnabledPlayer, saved.map);
            }
            if (changed) {
                SpawnInfoConfig.HANDLER.save();
            }
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 读 spawninfo 旁路存档失败（不影响游戏运行）: {}", t.toString());
        }
    }

    /**
     * 让我们自己四个角色的刷新条目**无条件采用磁盘上的值**（文件里有这条就算数）。
     *
     * <p>为什么不用 {@link #restoreSection} 那套「只补缺失」：2026-10-29 实测它报了「补回 0 条」，
     * 紧接着 {@code ensureEntry(id, role)} 又判定条目缺失、用角色默认值把服主改过的数字盖了回去。
     * 也就是说「内存里有 / 没有」这件事在实机上和文件对不上，与其继续猜时序，不如直接以文件为准。
     *
     * <p>安全性：只动本模组自己的四条，官方角色与其它 addon 的条目一个字节都不碰。
     */
    private static void syncOwnEntriesFromDisk(JsonObject root) {
        try {
            SpawnInfoConfig cfg = SpawnInfoConfig.instance();
            if (cfg == null || cfg.roleDetails == null || cfg.roleDetails.maps == null) {
                return;
            }
            ResourceLocation[] ids = {
                    AddonRoles.CHANGHONG_XIAN_ID,
                    YaqiRoles.YAQI_ID,
                    TaiyuanRoles.TAIYUAN_ID,
                    YouhunRoles.YOUHUN_ID
            };
            boolean changed = false;
            for (ResourceLocation id : ids) {
                boolean memHas = cfg.roleDetails.maps.containsKey(id);
                SpawnInfoConfig.SpawnInfo fromDisk = findOnDisk(root, "roleDetails", id);
                if (fromDisk == null) {
                    XiaoyuAddon.LOGGER.info("[xiaoyu] spawninfo 强制同步: {} 磁盘上没有这条（内存原有={}）", id, memHas);
                    continue;
                }
                cfg.roleDetails.maps.put(id, new SpawnInfoConfig.SpawnInfo(
                        fromDisk.minEnabledPlayer,
                        fromDisk.maxEnabledPlayer,
                        fromDisk.enableChance,
                        fromDisk.maxSpawn,
                        new ArrayList<>(fromDisk.map)));
                changed = true;
                XiaoyuAddon.LOGGER.info(
                        "[xiaoyu] spawninfo 强制同步: {} 采用磁盘值 (maxSpawn={}, enableChance={}, minPlayer={}, maxPlayer={}, map={}) 内存原有={}",
                        id, fromDisk.maxSpawn, fromDisk.enableChance,
                        fromDisk.minEnabledPlayer, fromDisk.maxEnabledPlayer, fromDisk.map, memHas);
            }
            if (changed) {
                SpawnInfoConfig.HANDLER.save();
            }
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 强制同步 spawninfo 条目失败（不影响游戏运行）: {}", t.toString());
        }
    }

    /**
     * 解析 JSON 里的一组 {@code {type, entries:[{key,value}]}}，把内存表缺失的 key 补进去。
     *
     * @return 补回的条数
     */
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
        JsonArray entries = entriesElement.getAsJsonArray();
        for (JsonElement element : entries) {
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
                continue;   // 解析不出来 / 内存里已经有（官方角色：适配器已处理）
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

    /** 读一个 int 字段，缺字段/类型不对时退回 {@code fallback}。 */
    private static int intField(JsonObject obj, String name, int fallback) {
        JsonElement element = obj.get(name);
        return element != null && element.isJsonPrimitive() ? element.getAsInt() : fallback;
    }

    /** 读 {@code map} 字段（字符串数组），缺字段/类型不对时返回空表（= 不限地图）。 */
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

    /**
     * 为单个角色补写 spawninfo 条目（幂等，绝不覆盖已存在的值）。
     *
     * @param id   角色 id
     * @param role 角色实例（为 null 表示尚未注册，直接跳过）
     */
    private static void ensureEntry(ResourceLocation id, io.wifi.starrailexpress.api.SRERole role) {
        try {
            SpawnInfoConfig cfg = SpawnInfoConfig.instance();
            if (cfg == null || cfg.roleDetails == null || cfg.roleDetails.maps == null) {
                return;   // 配置尚未就绪：下次 SERVER_STARTED / CLIENT_STARTED 再试
            }
            if (role == null) {
                return;   // 角色未注册（理论上不会发生）
            }

            SpawnInfoConfig.SpawnInfo existing = cfg.roleDetails.maps.get(id);
            if (existing != null) {
                // 条目已存在：**绝不覆盖玩家改过的值**，但要把「上一版自动写入的默认值」
                // 升级到当前默认值 —— 否则改了代码默认值却始终不生效（反复踩过的坑）。
                upgradeAutoWrittenDefaults(id, existing);
                // 人数门槛统一成 -1（= 不设门槛）。源 Mod 自己写进去的是 0，
                // 而 -1 才是它自己的"未设置"语义（SRERole.java:177-178 默认就是 -1）。
                normalizePlayerCount(existing);
                return;
            }

            // 新条目：**先问磁盘**。官方适配器把第三方条目丢了，但文件里的值是服主真正在用的值，
            // 比角色默认值优先（第二道保险，见 findOnDisk 注释）。
            SpawnInfoConfig.SpawnInfo fromDisk = findOnDisk(diskRoot(), "roleDetails", id);
            if (fromDisk != null) {
                cfg.roleDetails.maps.put(id, fromDisk);
                SpawnInfoConfig.HANDLER.save();
                XiaoyuAddon.LOGGER.info(
                        "[xiaoyu] spawninfo 沿用磁盘上的条目: {} (maxSpawn={}, enableChance={}, minPlayer={}, maxPlayer={}, map={})",
                        id, fromDisk.maxSpawn, fromDisk.enableChance,
                        fromDisk.minEnabledPlayer, fromDisk.maxEnabledPlayer, fromDisk.map);
                return;
            }

            // 磁盘上也没有：人数门槛取角色声明的值；源 Mod 用 0 表示"没设"，
            // 但 getRoundMaxCount 对 >=0 会真的当门槛判定，所以把 0 归成 -1。
            // （长虹仙声明了 8，就照写 8 —— 对齐鬼眼杨间的人数门槛。）
            int needPlayer = unsetToMinusOne(role.defaultEnableNeedPlayerCount);
            int maxPlayer = unsetToMinusOne(role.defaultEnableMaxPlayerCount);
            cfg.roleDetails.maps.put(id, new SpawnInfoConfig.SpawnInfo(
                    needPlayer,
                    maxPlayer,
                    role.defaultEnableChance,
                    role.defaultMaxCount,
                    role.defaultSpawnMaps));
            SpawnInfoConfig.HANDLER.save();

            XiaoyuAddon.LOGGER.info(
                    "[xiaoyu] spawninfo 已补写条目: {} (maxSpawn={}, enableChance={}, minPlayer={}, maxPlayer={}, map={})",
                    id, role.defaultMaxCount, role.defaultEnableChance,
                    needPlayer, maxPlayer, role.defaultSpawnMaps);
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 补写 spawninfo 失败（不影响游戏运行）: {}", t.toString());
        }
    }

    /** 源 Mod 的 {@code 0} 表示"未设置门槛"；对外统一成 {@code -1}（它的原生语义）。 */
    private static int unsetToMinusOne(int count) {
        return count == 0 ? -1 : count;
    }

    /**
     * 把人数门槛里那个「语义不对但等价」的 {@code 0} 统一成 {@code -1}。
     *
     * <p>为什么：{@code SRERole#getRoundMaxCount}（SRERole.java:1368-1381）对
     * {@code >= 0} 的值会**真的当门槛判定**，{@code -1} 才表示"不设门槛、整段跳过"。
     * 而源 Mod 的 {@code defaultEnableNeedPlayerCount} 默认是 {@code -1}
     * （SRERole.java:177-178），我们首次补写时却把 {@code 0} 写了进去 ——
     * 行为上等价（"至少 0 人"永远成立），但**语义上骗人**，服主会以为设了门槛。
     *
     * <p>只动 {@code 0 → -1} 这一种情况：
     * <ul>
     * <li>真正设过门槛的正数（例如写 8 表示至少 8 人）**原样保留**；</li>
     * <li>已经是 {@code -1} 的不动，不产生无谓的写盘。</li>
     * </ul>
     */
    private static void normalizePlayerCount(SpawnInfoConfig.SpawnInfo info) {
        boolean changed = false;
        if (info.minEnabledPlayer == 0) {
            info.minEnabledPlayer = -1;
            changed = true;
        }
        if (info.maxEnabledPlayer == 0) {
            info.maxEnabledPlayer = -1;
            changed = true;
        }
        if (changed) {
            SpawnInfoConfig.HANDLER.save();
            XiaoyuAddon.LOGGER.info(
                    "[xiaoyu] spawninfo 人数门槛归一化为 -1（不设门槛）：min={}, max={}",
                    info.minEnabledPlayer, info.maxEnabledPlayer);
        }
    }

    /**
     * 每个角色「曾经由本模组自动写入过」的 enableChance 历史值 → 升级目标。
     *
     * <p>为什么需要：源 Mod 只在文件里**没有**该条目时才写默认值
     * （{@code getSpawnInfo} 返回 null 就跳过覆盖），所以一旦我们写过一次，
     * 之后**改代码里的默认概率永远不会生效** —— 必须由本模组主动迁移。
     *
     * <p>key = 角色 id；value = {旧的自动值 → 新的默认值}。只在条目
     * **仍然是那次自动写入的样子**（人数门槛未设、地图未设、maxSpawn 未改）时才迁移，
     * 因此服主手改过的条目不会被碰。
     *
     * <p>⚠️ 新增一次默认值变更时，在这里补一行即可（保留旧键，方便跨版本升级）。
     */
    private static final java.util.Map<ResourceLocation, java.util.Map<Integer, Integer>>
            AUTO_WRITTEN_CHANCE_UPGRADES = java.util.Map.of(
            // 长虹仙：7000（对齐游侠 70%）→ 200（彩蛋期）→ 5000（2026-10-17 对齐鬼眼杨间）
            AddonRoles.CHANGHONG_XIAN_ID, java.util.Map.of(7000, 3000, 5000, 3000, 4080, 3000, 200, 3000),
            // 妖姬：200（2%）→ 5000（50%）→ -1（不设概率门）
            YaqiRoles.YAQI_ID, java.util.Map.of(200, 5000, 5000, -1));

    /**
     * 各角色「人数门槛」的自动迁移目标。
     *
     * <p>长虹仙 2026-10-17 对齐鬼眼杨间，新增了「至少 8 人」的门槛；但老配置里
     * {@code minEnabledPlayer} 是 {@code 0}（首次补写时写的）或 {@code -1}（归一化后的），
     * 光改代码里的 {@code needPlayerCount(8)} **不会**覆盖已有条目 —— 所以在这里补一条迁移。
     *
     * <p>只覆盖 {@code -1/0}（"未设门槛"）与目标值本身，**服主手改过的其它数值一律不动**。
     */
    private static final java.util.Map<ResourceLocation, Integer> AUTO_WRITTEN_NEED_PLAYER_TARGETS =
            java.util.Map.of(
                    AddonRoles.CHANGHONG_XIAN_ID, AddonRoles.NEED_PLAYER_COUNT);

    /**
     * 把「仍然是上一版自动写入的样子」的条目升级到当前默认值
     * （刷新概率 + 人数门槛两件事一起做）。
     *
     * <p>判定「仍然自动写入」的条件（**全部**满足才动，任何一条不同都视为玩家手改过，原样保留）：
     * <ul>
     * <li>{@code maxSpawn == 1}（我们自动写入时的值）；</li>
     * <li>{@code map} 为空（没设地图限制）；</li>
     * <li>{@code maxEnabledPlayer} ∈ {-1, 0} —— 上界没设；</li>
     * <li>{@code minEnabledPlayer} ∈ {-1, 0}，或者**已经等于**该角色的迁移目标值
     *     （后者是为了让"人数已对、只有概率还是旧值"的条目也能升级）。</li>
     * </ul>
     */
    private static void upgradeAutoWrittenDefaults(ResourceLocation id, SpawnInfoConfig.SpawnInfo info) {
        java.util.Map<Integer, Integer> chanceTable = AUTO_WRITTEN_CHANCE_UPGRADES.get(id);
        Integer needPlayerTarget = AUTO_WRITTEN_NEED_PLAYER_TARGETS.get(id);
        if (chanceTable == null && needPlayerTarget == null) {
            return;   // 该角色没有需要迁移的东西
        }

        boolean minLooksUnset = info.minEnabledPlayer == -1 || info.minEnabledPlayer == 0
                || (needPlayerTarget != null && info.minEnabledPlayer == needPlayerTarget);
        boolean stillUntouched = info.maxSpawn == 1
                && minLooksUnset
                && (info.maxEnabledPlayer == -1 || info.maxEnabledPlayer == 0)
                && (info.map == null || info.map.isEmpty());
        if (!stillUntouched) {
            return;   // 玩家改过（人数门槛 / 地图 / 上限），不碰
        }

        int oldChance = info.enableChance;
        Integer newChance = chanceTable == null ? null : chanceTable.get(oldChance);
        boolean chanceChanged = newChance != null && newChance != oldChance;
        boolean playerChanged = needPlayerTarget != null && info.minEnabledPlayer != needPlayerTarget;

        if (!chanceChanged && !playerChanged) {
            return;   // 已经是最新值
        }
        if (chanceChanged) {
            info.enableChance = newChance;
        }
        if (playerChanged) {
            info.minEnabledPlayer = needPlayerTarget;
        }
        SpawnInfoConfig.HANDLER.save();
        XiaoyuAddon.LOGGER.info(
                "[xiaoyu] spawninfo 自动升级 {}: enableChance {} -> {}, minEnabledPlayer -> {}"
                        + "（旧值是本模组上一版自动写入的默认值；想保留旧值请手动改回，之后不会再被自动覆盖）",
                id, oldChance, info.enableChance, info.minEnabledPlayer);
    }
}
