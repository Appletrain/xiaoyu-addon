package net.xiaoyu.addon.role.action;

import io.wifi.starrailexpress.event.OnGameTrueStarted;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.sound.AddonSounds;

import java.util.List;

import net.xiaoyu.addon.role.catalog.TaiyuanRoles;
/**
 * 太渊上卿的**开局音乐**（2026-10-21 用户要求）。
 *
 * <h2>照抄源 Mod 的 DIO 写法</h2>
 * {@code NRGameStateEvents:269-275}：
 * <pre>
 * if (hasDio) {
 *     GameUtils.serverAsynTaskLists.add(new SchedulerTask(20 * 8, () ->
 *         all_players.forEach(p -> p.playNotifySound(NRSounds.DIO_SPAWN, SoundSource.PLAYERS, 0.5F, 1.0F))));
 * }
 * </pre>
 * 也就是：**回合真正开始时**判定"本局有没有这个角色"，有就**延迟 8 秒**，
 * 然后给**全体玩家**播放一次。
 *
 * <p>我们用 {@link OnGameTrueStarted}（安全时间结束、正式开局）作为触发点，
 * 自己用 tick 计数做 8 秒延迟（不依赖源 Mod 的异步任务队列）。
 */
public final class TaiyuanSpawnMusic {

    /** 延迟 = 8 秒（与 DIO 的 {@code 20 * 8} 一致）。 */
    private static final int DELAY_TICKS = 20 * 8;

    /** 距离播放还剩多少 tick；0 = 空闲。 */
    private static int countdown = 0;

    private TaiyuanSpawnMusic() {
    }

    public static void register() {
        OnGameTrueStarted.EVENT.register(level -> {
            if (level == null || level.getServer() == null) {
                return;
            }
            // 本局没有太渊就不用放
            List<ServerPlayer> taiyuans = TaiyuanRoles.allTaiyuan(level.getServer());
            if (taiyuans.isEmpty()) {
                return;
            }
            countdown = DELAY_TICKS;
            XiaoyuAddon.LOGGER.info("[太渊上卿] 本局有太渊，{} 秒后播放开局音乐", DELAY_TICKS / 20);
        });

        ServerTickEvents.END_SERVER_TICK.register(TaiyuanSpawnMusic::tick);
    }

    private static void tick(MinecraftServer server) {
        if (countdown <= 0) {
            return;
        }
        if (--countdown > 0) {
            return;
        }
        // 到点：给全体玩家播放（与 DIO 完全一致：0.5 音量、1.0 音调、PLAYERS 声道）
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            p.playNotifySound(AddonSounds.TAIYUAN_SPAWN_MUSIC, SoundSource.PLAYERS, 0.5F, 1.0F);
        }
        XiaoyuAddon.LOGGER.info("[太渊上卿] 已播放开局音乐给 {} 名玩家",
                server.getPlayerList().getPlayers().size());
    }
}
