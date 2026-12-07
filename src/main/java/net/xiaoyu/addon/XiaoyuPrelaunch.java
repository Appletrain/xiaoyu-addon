package net.xiaoyu.addon;

import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import net.xiaoyu.addon.role.config.AddonSpawnInfoConfig;
/**
 * {@code preLaunch} 入口点：在所有模组初始化**之前**把官方的刷新配置原样备份一份。
 *
 * <p>为什么要这么早（2026-10-29 实机定位）：源 Mod 在初始化早期会把
 * {@code config/starrailexpress-spawninfo.json} 反序列化一遍，而它的反序列化器只保留
 * 「默认表里已存在的 key」，第三方模组的角色条目全部被丢弃；更糟的是随后还有一次
 * {@code HANDLER.save()}，把「丢了第三方条目的内存表」写回磁盘 —— 文件里的数据在
 * 我们任何代码跑起来之前就已经消失了（日志实证：56626 字节 / 212 条 → 55722 字节 / 208 条）。
 *
 * <p>所以备份必须早于那一步，只有 {@code preLaunch} 够早。启动后由
 * {@code role\AddonSpawnInfoConfig#restoreMissingFromBackup} 把条目按「缺谁补谁」放回内存。
 *
 * <p>⚠️ 本类在 preLaunch 阶段执行，那时 Minecraft / 源 Mod 的类**还没准备好**，
 * 所以这里刻意只用 FabricLoader + SLF4J + NIO，不引用 {@link XiaoyuAddon}（它的静态初始化
 * 会碰游戏类）。文件名与 {@code AddonSpawnInfoConfig.PRELAUNCH_BACKUP_FILE_NAME} 必须一致。
 */
public final class XiaoyuPrelaunch implements PreLaunchEntrypoint {

    private static final Logger LOGGER = LoggerFactory.getLogger("xiaoyu");

    /** 源 Mod 的刷新配置文件（AutoConfig 落盘名）。 */
    private static final String SOURCE_FILE_NAME = "starrailexpress-spawninfo.json";

    /** 备份文件名：必须与 AddonSpawnInfoConfig.PRELAUNCH_BACKUP_FILE_NAME 一致。 */
    private static final String BACKUP_FILE_NAME = "xiaoyu-spawninfo-prelaunch.json";

    @Override
    public void onPreLaunch() {
        try {
            Path source = FabricLoader.getInstance().getConfigDir().resolve(SOURCE_FILE_NAME);
            if (!Files.isRegularFile(source)) {
                return;
            }
            long sourceSize = Files.size(source);
            if (sourceSize < 256L) {
                LOGGER.warn("[xiaoyu] preLaunch 跳过空/过小的刷新配置（{} 字节），保留既有备份", sourceSize);
                return;
            }
            Path target = FabricLoader.getInstance().getConfigDir().resolve(BACKUP_FILE_NAME);
            if (Files.isRegularFile(target) && sourceSize + 512L < Files.size(target)) {
                LOGGER.warn("[xiaoyu] preLaunch 检测到官方配置体积异常缩小（{} -> {}），保留现有有效备份",
                        Files.size(target), sourceSize);
                return;
            }
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
            LOGGER.info("[xiaoyu] preLaunch 已备份官方刷新配置：{}（{} 字节）", target, sourceSize);
        } catch (Throwable t) {
            LOGGER.warn("[xiaoyu] preLaunch 备份刷新配置失败（不影响游戏运行）: {}", t.toString());
        }
    }
}
