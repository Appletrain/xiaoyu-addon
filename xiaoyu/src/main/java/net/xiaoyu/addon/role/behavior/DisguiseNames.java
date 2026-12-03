package net.xiaoyu.addon.role.behavior;

import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.network.DisguiseNameS2C;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 「假名」—— 夺舍之后让**所有人**在准星 HUD 里看到宿主的名字，并且对局结束**必定复原**。
 *
 * <h2>为什么不能像变形者那样在客户端自己算</h2>
 * 变形者读的是它自己的组件，客户端能独立还原。我们夺舍的「皮肤」确实也同步到了客户端
 * （{@code SkinSplitPersonalityComponent}），但那是和「双重人格」修饰符共用的组件，
 * 按它改名会连带影响那个修饰符的玩家。所以名字由服务端算好、用
 * {@link DisguiseNameS2C} 推给每个人，只对我们记录过的人生效。
 *
 * <h2>为什么必须逐人发包</h2>
 * 改名发生时其他玩家早就开始追踪你了，只同步给「新加入的人」不会生效；
 * 而且客户端的假名表要能**清空**（官方组件把 null 编码成空 tag 的坑在
 * {@code SkinClearS2C} 里踩过一次），所以清除也走同一个包的「空串 = 清除」语义。
 *
 * <h2>复原时机</h2>
 * 用户 2026-10-24 明确要求「对局结束要变回来」。复原有两条路：
 * <ul>
 *   <li>{@link #restoreIfRoundOver}：每 tick 调，对局一结束就清；</li>
 *   <li>{@code AddonRoundCleanup} 的全量清扫里也会调一次（结束那一 tick 之前就离线的人靠它）。</li>
 * </ul>
 */
public final class DisguiseNames {

    /** 被我们改过名字（且尚未复原）的玩家 → 假名。 */
    private static final Map<UUID, String> BORROWED = new ConcurrentHashMap<>();

    private DisguiseNames() {
    }

    /** 把 {@code hostName} 作为 {@code player} 的显示名推给**所有在线玩家**（含本人）。 */
    public static void apply(ServerPlayer player, String hostName) {
        if (player == null || hostName == null) {
            return;
        }
        String name = hostName.trim();
        if (name.isEmpty()) {
            return;
        }
        BORROWED.put(player.getUUID(), name);
        broadcast(player.getServer(), player.getUUID(), name);
        XiaoyuAddon.LOGGER.info("[太渊上卿] 夺舍假名: {} → {}（已推送给全体玩家）",
                player.getName().getString(), name);
    }

    /** 清掉假名并推给所有在线玩家。 */
    public static void restore(ServerPlayer player) {
        if (player == null) {
            return;
        }
        if (BORROWED.remove(player.getUUID()) == null) {
            return;
        }
        broadcast(player.getServer(), player.getUUID(), "");
        XiaoyuAddon.LOGGER.info("[太渊上卿] 假名复原: {}", player.getName().getString());
    }

    /**
     * 对局结束后的兜底复原（每 tick 调一次，只在「己方改过名字 + 对局未运行」时动手）。
     */
    public static void restoreIfRoundOver(MinecraftServer server, boolean gameRunning) {
        if (server == null || gameRunning || BORROWED.isEmpty()) {
            return;
        }
        for (UUID id : Set.copyOf(BORROWED.keySet())) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p == null) {
                BORROWED.remove(id);   // 已经离线，客户端那边下次进服会自己清
                continue;
            }
            restore(p);
        }
    }

    /** 给每个在线玩家发一条「{@code target} 的名字是 {@code name}」（空串 = 清除）。 */
    private static void broadcast(MinecraftServer server, UUID target, String name) {
        if (server == null) {
            return;
        }
        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            try {
                ServerPlayNetworking.send(viewer, new DisguiseNameS2C(target, name));
            } catch (Throwable t) {
                XiaoyuAddon.LOGGER.warn("[太渊上卿] 假名包发送失败: {}", t.toString());
            }
        }
    }
}
