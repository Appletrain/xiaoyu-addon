package net.xiaoyu.addon.admin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.TMMRoles;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.agmas.harpymodloader.Harpymodloader;
import org.agmas.noellesroles.config.NoellesRolesConfig;
import org.agmas.noellesroles.config.SpawnInfoConfig;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * {@code /xiaoyu spawn <角色>} 与 {@code /xiaoyu spawn reload}：刷新概率的诊断与重读入口。
 *
 * <p>为什么需要它：概率真正生效的链路有三层（配置文件 → 内存 {@link SpawnInfoConfig} → 每局开局
 * {@code GameInitializeEvent} 重摇出的 {@code Harpymodloader.ROLE_MAX}），任何一层没对上，
 * 表现都是「改了没反应」且游戏里没有任何提示。2026-12-03 用户遇到「改完看不出生效没有」，
 * 所以这里一次把四份值都打印出来：内存、磁盘、旁路存档、本局已摇出的上限。
 *
 * <p>语义（源码与字节码双重确认，别再猜）：
 * <ul>
 *   <li>{@code InitModRolesMax.registerDynamic()} 注册的是 {@code GameInitializeEvent}，**每局开局**都会
 *       {@code applyRoleChanceFromConfig()} 把 {@code role.spawnInfo} 指回内存配置，再
 *       {@code autoRoleMaxCount()} 重摇 {@code enableChance}；</li>
 *   <li>所以改内存配置 = **下一局**生效，本局已摇出的不变；</li>
 *   <li>直接改磁盘 JSON **不会**自动回读，必须 {@code /tmm:config noellesroles reload} 或本命令；</li>
 *   <li>{@code /noellesroles setmax} 只写 {@code ROLE_MAX}，下一局会被重算覆盖，只对当前局有意义。</li>
 * </ul>
 */
public final class SpawnDiagCommand {

    private static final String[] SNAPSHOT_FILES = {
            "xiaoyu-spawn-values.json",      // 旁路存档：我们自己四条
            "xiaoyu-spawninfo-full.json",    // 整表快照：所有 addon
            "xiaoyu-spawninfo-prelaunch.json" // preLaunch 备份：启动瞬间的官方文件
    };

    private SpawnDiagCommand() {
    }

    public static LiteralArgumentBuilder<CommandSourceStack> build() {
        return Commands.literal("spawn")
                .requires(source -> source.hasPermission(2))
                .then(Commands.literal("reload")
                        .executes(context -> reload(context)))
                .then(Commands.argument("role", StringArgumentType.string())
                        .executes(context -> diagnose(context, StringArgumentType.getString(context, "role"))));
    }

    /**
     * 重读磁盘配置。等价于官方的 {@code /tmm:config noellesroles reload}，只是把两条命令合成一条，
     * 省得记「到底是哪个 mod 的 config」。
     */
    private static int reload(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context) {
        try {
            SpawnInfoConfig.HANDLER.load();
            NoellesRolesConfig.HANDLER.load();
        } catch (Throwable t) {
            context.getSource().sendFailure(Component.literal("重读失败：" + t));
            return 0;
        }
        context.getSource().sendSuccess(() -> Component.literal(
                "已从磁盘重读 spawninfo 与 noellesroles 配置。注意：本局已摇出的上限不变，改动在下一局开局生效。"), false);
        return 1;
    }

    private static int diagnose(com.mojang.brigadier.context.CommandContext<CommandSourceStack> context, String raw) {
        ResourceLocation id = ResourceLocation.tryParse(raw);
        if (id == null) {
            context.getSource().sendFailure(Component.literal("角色 id 不合法：" + raw));
            return 0;
        }
        SRERole role = TMMRoles.ROLES.get(id);
        if (role == null) {
            context.getSource().sendFailure(Component.literal("没有注册这个角色：" + id));
            return 0;
        }

        CommandSourceStack source = context.getSource();
        send(source, "── 刷新概率诊断：" + id + " ──");

        SpawnInfoConfig cfg = SpawnInfoConfig.instance();
        SpawnInfoConfig.SpawnInfo memory = cfg == null || cfg.roleDetails == null || cfg.roleDetails.maps == null
                ? null
                : cfg.roleDetails.maps.get(id);
        send(source, "内存（本局开局用的就是这份）：" + describe(memory));

        SRERole roleInfo = role;
        send(source, "角色 spawnInfo 引用："
                + describe(roleInfo.spawnInfo)
                + "（每局开工会被重新指向内存那份）");

        Integer maximum = Harpymodloader.ROLE_MAX.get(id);
        send(source, "本局已摇出的上限 ROLE_MAX：" + (maximum == null ? "未设置（默认 1）" : maximum)
                + "（下一局开局会按内存配置重摇）");

        Path official = FabricLoader.getInstance().getConfigDir().resolve("starrailexpress-spawninfo.json");
        send(source, "磁盘：" + fileOf(official, id));
        for (String name : SNAPSHOT_FILES) {
            send(source, name + "：" + fileOf(FabricLoader.getInstance().getConfigDir().resolve(name), id));
        }

        send(source, "提示：改内存 = 下一局生效；改文件需 /xiaoyu spawn reload；"
                + "setmax 只影响本局。彩蛋角色还要过 16% 彩蛋局门。");
        return 1;
    }

    private static void send(CommandSourceStack source, String text) {
        source.sendSuccess(() -> Component.literal(text), false);
    }

    private static String describe(SpawnInfoConfig.SpawnInfo info) {
        if (info == null) {
            return "（无条目）";
        }
        return "maxSpawn=" + info.maxSpawn
                + ", enableChance=" + info.enableChance
                + ", minPlayer=" + info.minEnabledPlayer
                + ", maxPlayer=" + info.maxEnabledPlayer
                + ", map=" + info.map;
    }

    /**
     * 从一份配置里挖出某个角色 id 的条目，原样打印。
     *
     * <p>三种文件格式都不一样（官方是 {@code roleDetails} 下直接以 id 为键；我们自己写的两份是
     * {@code roleDetails.entries[]}，每项 {@code {key, value}}），所以这里做兼容查找，
     * 而不是假设某一种。读失败只返回原因，不影响命令本身。
     */
    private static String fileOf(Path file, ResourceLocation id) {
        if (file == null || !Files.isRegularFile(file)) {
            return "文件不存在";
        }
        try {
            JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8))
                    .getAsJsonObject();
            JsonObject entry = find(root, "roleDetails", id.toString());
            return entry == null ? "（没有这个角色）" : entry.toString();
        } catch (Throwable t) {
            return "读取失败：" + t;
        }
    }

    private static JsonObject find(JsonObject root, String section, String id) {
        JsonObject node = asObject(root.get(section));
        if (node == null) {
            return null;
        }
        JsonObject direct = asObject(node.get(id));
        if (direct != null) {
            return direct;
        }
        JsonElement entries = node.get("entries");
        JsonObject byKey = asObject(entries);
        if (byKey != null) {
            JsonObject hit = asObject(byKey.get(id));
            if (hit != null) {
                return hit;
            }
        }
        if (entries != null && entries.isJsonArray()) {
            JsonArray array = entries.getAsJsonArray();
            for (JsonElement element : array) {
                JsonObject item = asObject(element);
                if (item == null) {
                    continue;
                }
                JsonElement key = item.get("key");
                if (key != null && key.isJsonPrimitive() && id.equals(key.getAsString())) {
                    JsonObject value = asObject(item.get("value"));
                    return value != null ? value : item;
                }
            }
        }
        return null;
    }

    private static JsonObject asObject(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }
}
