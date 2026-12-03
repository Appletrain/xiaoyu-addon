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
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.item.AddonItems;
import net.xiaoyu.addon.network.DispatchApplyC2S;
import net.xiaoyu.addon.network.DispatchSnapshotS2C;
import net.xiaoyu.addon.role.config.AddonSpawnInfoConfig;
import org.agmas.harpymodloader.config.HarpyModLoaderConfig;
import org.agmas.harpymodloader.modifiers.HMLModifiers;
import org.agmas.harpymodloader.modifiers.SREModifier;
import org.agmas.noellesroles.config.NoellesRolesConfig;
import org.agmas.noellesroles.config.SpawnInfoConfig;
import org.agmas.noellesroles.config.SpawnInfoConfig.SpawnInfo;

import java.util.ArrayList;
import java.util.Comparator;

/**
 * 「角色概率生成修改终端」的服务端逻辑：把**全部已注册角色**（本模组 + 别的 addon + JSON 自定义角色）
 * 的刷新参数打包给客户端，并把客户端改完的结果写回官方配置。
 *
 * <p>热更新的原理（官方源码，别自己发明）：
 * <ul>
 * <li>{@code SRERole#getRoundMaxCount} 每局都读 {@code role.spawnInfo}；</li>
 * <li>{@code InitModRolesMax#applyRoleChanceFromConfig} 每局把 {@code role.spawnInfo} 指回
 * {@code SpawnInfoConfig.instance().roleDetails.maps} 里的同一份对象；</li>
 * <li>所以「改配置里的 SpawnInfo」= 下一局立刻生效，本局已摇出的 {@code ROLE_MAX} 不受影响；</li>
 * <li>彩蛋角色的概率还要先过彩蛋局门：{@code minPlayerForEggRoles}（直接读配置，实时）与
 * {@code chanceOfEggRoles}（每局 {@code initModifiersCount} 时才转成 {@code EGGS_CHANCE}）。</li>
 * </ul>
 *
 * <p>为什么要显式 {@code HANDLER.save()}：这两个配置是 ConfigCompact 管理的，改内存不落盘，
 * 服务器重启就丢了。
 */
public final class DispatchTerminalAdmin {

    /**
     * 权限：**直接用习惯列车核心（habitrain_core）自己的菜单门禁**
     * {@code com.habitrain.core.api.menu.MenuGateApi#isBlocked(ServerPlayer)}。
     *
     * <p>为什么是它（用户 2026-10-27 明确要求「挂 habitrain_core 里的那道限制」）：
     * <ul>
     * <li>核心的配置菜单（{@code ConfigMenuScreen}）自己就走 {@code MenuAccessGuard} →
     * {@code MenuGatePayload} 这条门禁，我们跟着它走，行为天然一致，不会出现
     * 「核心的界面能开、我的终端开不了」的双标；</li>
     * <li>门禁状态由服主在**服务端后台**用 {@code /habi_api menugate enable|disable|add|remove|clear}
     * 控制，落盘在 {@code config/habitrain_menu_gate.json}，不依赖 OP 等级；</li>
     * <li>语义出自核心字节码 {@code MenuGateService#isBlockedOnDedicated(dedicated, allowed)}：
     * 只有**专用服**且门禁**已启用**、且玩家**不在允许名单**里才算被拦；单机/局域网永远不拦。</li>
     * </ul>
     *
     * <p>⚠️ 也就是说：门禁没启用时（默认）谁都拦不住 —— 这是核心自己的设计。
     * 要把终端锁死，就在后台跑 {@code /habi_api menugate enable}，再用
     * {@code /habi_api menugate add <玩家>} 一个个放行。
     */
    public static boolean isUnlocked(ServerPlayer player) {
        return !MenuGateApi.isBlocked(player);
    }

    private static final Gson GSON = new Gson();

    private DispatchTerminalAdmin() {
    }

    /** 右键终端：有权限就把全量快照发下去并让客户端弹窗。 */
    public static void openFor(ServerPlayer player) {
        if (!isUnlocked(player)) {
            player.displayClientMessage(Component.translatable("xiaoyu.dispatch.no_permission"), false);
            return;
        }
        ServerPlayNetworking.send(player, new DispatchSnapshotS2C(buildSnapshot(), true));
    }

    /**
     * 构造快照 JSON。
     *
     * <p>字段：{@code eggMin}/{@code eggChance} 是彩蛋局门；{@code roles[]} 与 {@code modifiers[]}
     * 每项 {@code id, chance, max, min, maxPlayer, defChance, defMax, defMin, editable, enabled}
     * （角色多一个 {@code egg}）。名字不在包里传：客户端按
     * {@code announcement.star.role.<path>} / 修饰符的官方 getName 取，别的 addon 也一样。
     *
     * <p>{@code enabled} 取自 {@code HarpyModLoaderConfig} 的禁用名单 —— 与官方
     * {@code /setEnabledRole}、{@code /setEnabledModifier}、{@code RoleManageConfigUI} 同一份数据，
     * 所以「在终端里禁用」和「在官方界面里禁用」完全等价。
     */
    public static String buildSnapshot() {
        NoellesRolesConfig serverConfig = NoellesRolesConfig.instance();
        HarpyModLoaderConfig hp = HarpyModLoaderConfig.HANDLER.instance();
        JsonObject root = new JsonObject();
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
        return GSON.toJson(root);
    }

    private static JsonObject roleToJson(SRERole role, HarpyModLoaderConfig hp) {
        SpawnInfo info = spawnInfoOf(role, false);
        JsonObject json = new JsonObject();
        json.addProperty("id", role.identifier().toString());
        json.addProperty("chance", info.enableChance);
        json.addProperty("max", info.maxSpawn);
        json.addProperty("min", info.minEnabledPlayer);
        json.addProperty("maxPlayer", info.maxEnabledPlayer);
        json.addProperty("defChance", role.defaultEnableChance);
        json.addProperty("defMax", role.defaultMaxCount);
        json.addProperty("defMin", role.defaultEnableNeedPlayerCount);
        json.addProperty("egg", role instanceof EggRole);
        json.addProperty("editable", role.canSetSpawnInfoInConfig());
        json.addProperty("enabled", !isRoleDisabled(role, hp));
        return json;
    }

    private static JsonObject modifierToJson(SREModifier modifier, HarpyModLoaderConfig hp) {
        SpawnInfo info = modifierSpawnInfoOf(modifier, false);
        JsonObject json = new JsonObject();
        json.addProperty("id", modifier.identifier().toString());
        json.addProperty("chance", info.enableChance);
        json.addProperty("max", info.maxSpawn);
        json.addProperty("min", info.minEnabledPlayer);
        json.addProperty("maxPlayer", info.maxEnabledPlayer);
        json.addProperty("defChance", modifier.defaultEnableChance);
        json.addProperty("defMax", modifier.defaultMaxCount);
        json.addProperty("defMin", modifier.defaultNeedPlayerCount);
        json.addProperty("editable", modifier.canSetSpawnInfoInConfig());
        json.addProperty("enabled", !isModifierDisabled(modifier, hp));
        return json;
    }

    /** 官方 {@code getDisabled()} 返回的是**副本**，所以这里直接读名单本体（只读，不写）。 */
    private static boolean isRoleDisabled(SRERole role, HarpyModLoaderConfig hp) {
        return hp.disabled != null && hp.disabled.contains(role.identifier().toString());
    }

    private static boolean isModifierDisabled(SREModifier modifier, HarpyModLoaderConfig hp) {
        return hp.disabledModifiers != null && hp.disabledModifiers.contains(modifier.identifier().toString());
    }

    /**
     * 取角色在官方配置里的 SpawnInfo。
     *
     * @param create true 时缺失条目就地创建（并绑回 {@code role.spawnInfo}），false 时只读取现有值
     *               （缺失就退回 {@code role.spawnInfo}，绝不因为「看一眼」就改配置）
     */
    private static SpawnInfo spawnInfoOf(SRERole role, boolean create) {
        SpawnInfoConfig config = SpawnInfoConfig.instance();
        SpawnInfo info = config.roleDetails.maps.get(role.identifier());
        if (info != null) {
            return info;
        }
        if (!create) {
            return role.spawnInfo;
        }
        // 必须带上 defaultSpawnMaps：只传四个数字会丢掉地图限制（空 map = 「所有地图都能刷」），
        // 那会让本来就限定地图的角色（如 CAN_JUMP 图专属）突然全图可见。
        info = new SpawnInfo(role.defaultEnableNeedPlayerCount, role.defaultEnableMaxPlayerCount,
                role.defaultEnableChance, role.defaultMaxCount, role.defaultSpawnMaps);
        config.roleDetails.maps.put(role.identifier(), info);
        role.setSpawnInfo(info);
        return info;
    }

    /**
     * 取修饰符在官方配置里的 SpawnInfo（{@code SpawnInfoConfig#modifierDetails}）。
     *
     * <p>与角色那份是**两个独立的表**：{@code InitModRolesMax#applyRoleChanceFromConfig} 每局分别把
     * 它们绑回 {@code role.spawnInfo} / {@code modifier.spawnInfo}，所以同样「改完下一局生效」。
     *
     * @param create true 时缺失条目就地创建（并绑回 {@code modifier.spawnInfo}）
     */
    private static SpawnInfo modifierSpawnInfoOf(SREModifier modifier, boolean create) {
        SpawnInfoConfig config = SpawnInfoConfig.instance();
        SpawnInfo info = config.modifierDetails.maps.get(modifier.identifier());
        if (info != null) {
            return info;
        }
        if (!create) {
            return modifier.spawnInfo;
        }
        info = new SpawnInfo(modifier.defaultNeedPlayerCount, modifier.defaultMaxPlayerCount,
                modifier.defaultEnableChance, modifier.defaultMaxCount, modifier.defaultSpawnMaps);
        config.modifierDetails.maps.put(modifier.identifier(), info);
        modifier.setSpawnInfo(info);
        return info;
    }

    /** 客户端按下「保存」：校验权限 → 逐项写回 → 落盘 → 回发新快照。 */
    public static void apply(ServerPlayer player, String json) {
        if (!isUnlocked(player)) {
            player.displayClientMessage(Component.translatable("xiaoyu.dispatch.denied"), false);
            return;
        }
        int changed = 0;
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();

            NoellesRolesConfig serverConfig = NoellesRolesConfig.instance();
            if (root.has("eggMin")) {
                serverConfig.minPlayerForEggRoles = clamp(root.get("eggMin").getAsInt(), 1, 64);
                changed++;
            }
            if (root.has("eggChance")) {
                serverConfig.chanceOfEggRoles = clamp(root.get("eggChance").getAsInt(), 0, 100);
                changed++;
            }

            JsonArray roles = root.has("roles") ? root.getAsJsonArray("roles") : new JsonArray();
            for (JsonElement element : roles) {
                if (applyRole(element.getAsJsonObject())) {
                    changed++;
                }
            }

            JsonArray modifiers = root.has("modifiers") ? root.getAsJsonArray("modifiers") : new JsonArray();
            for (JsonElement element : modifiers) {
                if (applyModifier(element.getAsJsonObject())) {
                    changed++;
                }
            }

            // 先把我们四条写进旁路存档，再落官方文件：官方文件在下次启动时可能被它自己的
            // save() 用（丢了第三方条目的）内存表覆盖，旁路存档不受影响（2026-10-29 根因）。
            AddonSpawnInfoConfig.snapshotOwnEntries();
            // 2026-10-29 追加：整表快照。官方适配器丢的是**所有**第三方 addon 的条目，
            // 只保我们四条的话别人做的角色重启后照样回默认值；整表快照才能把它们的值一起留住。
            AddonSpawnInfoConfig.snapshotAllEntries();
            SpawnInfoConfig.HANDLER.save();
            NoellesRolesConfig.HANDLER.save();
            // 启用/禁用归官方界面管（2026-10-29 移除本终端的开关），所以这里既不改
            // HarpyModLoaderConfig、也不再 syncToClient —— 少一份并发的写者，两个界面不会打架。
            NoellesRolesConfig.HANDLER.syncToClient(player.server);
            XiaoyuAddon.LOGGER.info("[xiaoyu] 角色概率生成修改终端：{} 写回 {} 项刷新配置", player.getName().getString(), changed);
        } catch (Exception e) {
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 角色概率生成修改终端：解析客户端配置失败", e);
            player.displayClientMessage(Component.translatable("xiaoyu.dispatch.denied"), false);
            return;
        }
        player.displayClientMessage(Component.translatable("xiaoyu.dispatch.saved", changed), false);
        ServerPlayNetworking.send(player, new DispatchSnapshotS2C(buildSnapshot(), false));
    }

    /**
     * 写回一个角色：只处理四项刷新参数（只有 {@code canSetSpawnInfoInConfig()} 为真的角色能改）。
     *
     * <p>启用/禁用**不在这里**做（2026-10-29 移除）：官方 ESC → Mod 设置 → 角色管理 /
     * {@code /setEnabledRole} 已经能做，而且官方界面是即时的，我们改名单会显得「按了没反应」——
     * 小鱼的要求是不做重复功能，所以本终端只读禁用名单（用于红色显示），从不写它。
     */
    private static boolean applyRole(JsonObject element) {
        ResourceLocation id = ResourceLocation.tryParse(element.has("id") ? element.get("id").getAsString() : "");
        if (id == null) {
            return false;
        }
        SRERole role = TMMRoles.ROLES.get(id);
        if (role == null) {
            return false;
        }
        // 别的模组可以把自己的角色声明成「不在配置里生效」（canSetSpawnInfoInConfig=false），
        // 那种角色界面里刷新参数是只读的，这里再挡一次，避免客户端绕过界面直接改。
        if (!role.canSetSpawnInfoInConfig()) {
            return false;
        }
        SpawnInfo info = spawnInfoOf(role, true);
        if (element.has("chance")) {
            info.setEnableChance(clamp(element.get("chance").getAsInt(), -1, 10000));
        }
        if (element.has("max")) {
            info.setMax(clamp(element.get("max").getAsInt(), -1, 64));
        }
        if (element.has("min")) {
            info.setMinEnabledPlayer(clamp(element.get("min").getAsInt(), -1, 100));
        }
        if (element.has("maxPlayer")) {
            info.setMaxEnabledPlayer(clamp(element.get("maxPlayer").getAsInt(), -1, 100));
        }
        // 立刻绑回去：本局剩余时间不会再摇号，但下一局的 applyRoleChanceFromConfig 也会做同一件事，
        // 这里手动绑一次是为了「改完马上用调试命令看到」的直觉一致。
        role.setSpawnInfo(info);
        return true;
    }

    /** 写回一个修饰符：语义与 {@link #applyRole} 完全对应，只是数据在 {@code modifierDetails} 里。 */
    private static boolean applyModifier(JsonObject element) {
        ResourceLocation id = ResourceLocation.tryParse(element.has("id") ? element.get("id").getAsString() : "");
        if (id == null) {
            return false;
        }
        SREModifier modifier = HMLModifiers.getModifier(id);
        if (modifier == null) {
            return false;
        }
        if (!modifier.canSetSpawnInfoInConfig()) {
            return false;
        }
        SpawnInfo info = modifierSpawnInfoOf(modifier, true);
        if (element.has("chance")) {
            info.setEnableChance(clamp(element.get("chance").getAsInt(), -1, 10000));
        }
        if (element.has("max")) {
            info.setMax(clamp(element.get("max").getAsInt(), -1, 64));
        }
        if (element.has("min")) {
            info.setMinEnabledPlayer(clamp(element.get("min").getAsInt(), -1, 100));
        }
        if (element.has("maxPlayer")) {
            info.setMaxEnabledPlayer(clamp(element.get("maxPlayer").getAsInt(), -1, 100));
        }
        modifier.setSpawnInfo(info);
        return true;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** 命令 {@code /xiaoyu terminal} 用：给执行者一个终端。 */
    public static void giveTerminal(ServerPlayer player) {
        player.getInventory().add(new ItemStack(AddonItems.DISPATCH_TERMINAL));
    }
}
