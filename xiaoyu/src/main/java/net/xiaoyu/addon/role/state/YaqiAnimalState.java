package net.xiaoyu.addon.role.state;

import com.habitrain.core.api.MatchRestStateApi;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
/**
 * 被妖姬变形的**受害者**身上的动物状态（服务端权威表）。
 *
 * <h2>为什么不能用 {@code RoleData}</h2>
 * {@code RoleData} 是「**某个角色自己的**数据」，一个玩家同时只有一份，且取自
 * {@code SRERoleDataPlayerComponent}（按该玩家当前职业解析）。受害者不是妖姬，
 * 所以他的 {@code RoleData} 是**他自己职业**的那一份，塞不进动物状态。
 * 因此这里用一张按 UUID 索引的服务端表。
 *
 * <h2>状态语义（用户定案 2026-10-16）</h2>
 * <ul>
 * <li>变形持续 {@link YaqiRoleData#ANIMAL_DURATION_TICKS}（20 秒）；**只挡阵亡**，不是原版血量；</li>
 * <li>被**其他妖姬再变一次**：重新随机物种 + **倒计时重置为 20 秒**（用户定案）。</li>
 * </ul>
 *
 * <p>「只挡阵亡」由 {@code YaqiEvents} 挂的 {@code AllowPlayerDeathWithKiller} /
 * {@code AllowPlayerDeath} 实现：处于本状态的玩家，其阵亡被取消。
 *
 * <p>⚠️ 本表只在服务端权威维护；客户端的渲染状态走
 * {@link net.xiaoyu.addon.network.YaqiAnimalSyncPayload} 同步，不要直接读这张表。
 */
public final class YaqiAnimalState {

    /** 受害者 UUID -> 当前变形状态。 */
    private static final Map<UUID, Entry> ACTIVE = new ConcurrentHashMap<>();

    /** 单条变形状态。 */
    public static final class Entry {
        private final AnimalForm form;
        private final ResourceKey<Level> dimension;
        private final UUID roundId;
        private int ticks;

        Entry(AnimalForm form, ResourceKey<Level> dimension, UUID roundId, int ticks) {
            this.form = form;
            this.dimension = dimension;
            this.roundId = roundId;
            this.ticks = ticks;
        }

        public AnimalForm form() {
            return form;
        }

        public ResourceKey<Level> dimension() {
            return dimension;
        }

        public UUID roundId() {
            return roundId;
        }

        public int ticks() {
            return ticks;
        }
    }

    private YaqiAnimalState() {
    }

    /**
     * 施加 / 刷新一次变形。
     *
     * @return 本次抽中的物种
     */
    public static AnimalForm apply(ServerPlayer victim, RandomSource random) {
        AnimalForm form = AnimalForm.random(random);
        ResourceKey<Level> dim = victim.serverLevel().dimension();
        UUID roundId = AddonRoundCleanup.roundId(victim.serverLevel());
        ACTIVE.put(victim.getUUID(), new Entry(form, dim, roundId, YaqiRoleData.ANIMAL_DURATION_TICKS));
        return form;
    }

    public static boolean isAnimal(UUID uuid) {
        return ACTIVE.containsKey(uuid);
    }

    public static Entry get(UUID uuid) {
        return ACTIVE.get(uuid);
    }

    /**
     * 是否正处于变形状态（用于免死判定）。
     *
     * <p>参数取 {@code Player} 而不是 {@code ServerPlayer}：源 Mod 的阵亡事件
     * （{@code AllowPlayerDeath} / {@code AllowPlayerDeathWithKiller}）回调里给的就是
     * {@code Player}，用宽类型可以省掉两侧的强制转换。
     */
    public static boolean isTransformed(net.minecraft.world.entity.player.Player player) {
        return player != null && ACTIVE.containsKey(player.getUUID());
    }

    /** 主动结束（阵亡、对局结束、玩家退出）。 */
    public static boolean clear(UUID uuid) {
        return ACTIVE.remove(uuid) != null;
    }

    /**
     * 服务端每 tick 推进一次所有变形状态。
     *
     * @param server 服务端（用来按 UUID 找回在线玩家；离线的直接清理）
     * @return 本 tick **结束**了变形的受害者 UUID 集合（调用方据此发解除包 + 清效果）
     */
    public static java.util.Set<UUID> tick(net.minecraft.server.MinecraftServer server) {
        java.util.Set<UUID> ended = new java.util.HashSet<>();
        for (Map.Entry<UUID, Entry> e : ACTIVE.entrySet()) {
            Entry entry = e.getValue();
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (!isEligibleTarget(player)
                    || !player.level().dimension().equals(entry.dimension())
                    || !Objects.equals(entry.roundId(), AddonRoundCleanup.roundId(player.serverLevel()))) {
                // 离线 / 阵亡 / 进入休息区 / 跨维度 / 跨局：立刻结束变形并触发撤除与清障同步
                ACTIVE.remove(e.getKey());
                ended.add(e.getKey());
                continue;
            }
            if (--entry.ticks <= 0) {
                ACTIVE.remove(e.getKey());
                ended.add(e.getKey());
            }
        }
        return ended;
    }

    /** 对局结束时清空整张表。 */
    public static void clearAll() {
        ACTIVE.clear();
    }

    /** 当前所有变形者的 UUID 快照（对局结束要逐个撤效果 + 广播解除）。 */
    public static java.util.Set<UUID> activeIds() {
        return java.util.Set.copyOf(ACTIVE.keySet());
    }

    /** 当前处于变形状态的人数（日志 / 调试用）。 */
    public static int size() {
        return ACTIVE.size();
    }

    /** 便捷：该玩家是否还是"本局进行中"的存活且非休息区玩家（变形只对这类人生效）。 */
    public static boolean isEligibleTarget(ServerPlayer target) {
        if (target == null || !GameUtils.isPlayerAliveAndSurvival(target) || MatchRestStateApi.isResting(target)) {
            return false;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(target.level());
        return game != null && game.isRunning();
    }
}
