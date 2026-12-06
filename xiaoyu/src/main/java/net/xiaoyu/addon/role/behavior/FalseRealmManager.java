package net.xiaoyu.addon.role.behavior;

import com.habitrain.core.api.EffectOwnershipApi;
import com.habitrain.core.api.MatchRestStateApi;
import com.habitrain.core.api.match.MatchRollbackEvents;
import io.wifi.starrailexpress.SRE;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.data.RoleData;
import io.wifi.starrailexpress.api.replay.GameReplayData;
import io.wifi.starrailexpress.cca.AreasWorldComponent;
import io.wifi.starrailexpress.cca.ExtraSlotComponent;
import io.wifi.starrailexpress.cca.SREAbilityPlayerComponent;
import io.wifi.starrailexpress.cca.SREArmorPlayerComponent;
import io.wifi.starrailexpress.cca.SREGameTimeComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerMoodComponent;
import io.wifi.starrailexpress.cca.SREPlayerPoisonComponent;
import io.wifi.starrailexpress.cca.SREPlayerPsychoComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.cca.SREWeakArmorPlayerComponent;
import io.wifi.starrailexpress.content.entity.PlayerBodyEntity;
import io.wifi.starrailexpress.event.AllowGameEnd;
import io.wifi.starrailexpress.event.AllowPlayerDeath;
import io.wifi.starrailexpress.event.AllowPlayerDeathWithKiller;
import io.wifi.starrailexpress.event.OnPlayerDeath;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.game.data.PlayerStatsData;
import io.wifi.starrailexpress.stats.PlayerStats;
import io.wifi.starrailexpress.stats.PlayerStatsManager;
import net.exmo.sre.meeting.MeetingManager;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.network.FalseRealmFxS2C;
import org.agmas.noellesroles.game.roles.innocence.fool.FoolPlayerComponent;
import org.agmas.noellesroles.game.roles.innocence.fool.TarotAssemblyManager;
import org.agmas.noellesroles.init.ModEffects;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.xiaoyu.addon.role.catalog.GaoxiaodiRoles;
import net.xiaoyu.addon.role.state.GaoxiaodiRoleData;
/**
 * 假世真界（高小弟）—— 帧级快照 + 全场回溯（真人倒带）+ 世界资产/统计/流水检查点回滚。
 */
public final class FalseRealmManager {

    private static final int REWIND_TICKS = 100;
    private static final int REWIND_STRIDE_SLOW = 2;
    private static final int REWIND_STRIDE_FAST = 9;
    private static final Field PER_PLAYER_KILLS_FIELD = resolvePerPlayerKillsField();

    private static final Map<UUID, Cast> ACTIVE = new LinkedHashMap<>();
    private static final Map<UUID, PendingRestore> PENDING_RESTORES = new ConcurrentHashMap<>();

    private static Rewind rewind;
    private static boolean registered;

    private FalseRealmManager() {
    }

    private static Field resolvePerPlayerKillsField() {
        try {
            Field f = SREGameWorldComponent.class.getDeclaredField("perPlayerKills");
            f.setAccessible(true);
            return f;
        } catch (Throwable ignored) {
            return null;
        }
    }

    static record Frame(long tick, double x, double y, double z, float yaw, float pitch) {
        boolean samePose(double ox, double oy, double oz, float oyaw, float opitch) {
            return Math.abs(x - ox) <= 1e-4 && Math.abs(y - oy) <= 1e-4 && Math.abs(z - oz) <= 1e-4
                    && Math.abs(yaw - oyaw) <= 0.1f && Math.abs(pitch - opitch) <= 0.1f;
        }
    }

    private record WorldItemSnapshot(Vec3 pos, Vec3 vel, ItemStack stack, boolean hasPickupDelay) {
    }

    private record KillInfoCopy(List<GameUtils.PlayerKillResultInfo> deaths,
                                List<GameUtils.PlayerKillResultInfo> kills) {
    }

    private record PendingRestore(ResourceKey<Level> dimension, UUID roundId, Snapshot snapshot) {
    }

    private record Snapshot(
            Vec3 pos,
            Vec2 rotation,
            ListTag inventory,
            Map<ResourceLocation, ItemStack> extraSlots,
            float health,
            int money,
            float mood,
            int shield,
            int shieldTimedTicks,
            int weakArmor,
            int weakArmorTicks,
            Set<ResourceLocation> weakBlockedReasons,
            boolean weakBlockAll,
            int psychoTicks,
            int psychoArmour,
            int psychoType,
            int poisonTicks,
            boolean poisonFake,
            UUID poisoner,
            boolean alive,
            GameType gameMode) {
    }

    private record Cast(
            UUID windowId,
            UUID casterId,
            ServerLevel level,
            UUID roundId,
            long startTick,
            long endTick,
            AABB playArea,
            int gameTimeSnapshot,
            int replayTimelineSize,
            Map<UUID, Snapshot> snapshots,
            Map<UUID, List<Frame>> tracks,
            Map<UUID, Long> lastAliveTicks,
            List<WorldItemSnapshot> worldItems,
            Map<BlockPos, List<ItemStack>> containerSnapshots,
            Map<UUID, Integer> playerKillsSnapshot,
            Map<UUID, KillInfoCopy> killInfoSnapshot,
            Map<UUID, PlayerStatsData> statsSnapshot) {
    }

    private static final class Rewind {
        private final Cast cast;
        private final long startedGameTime;
        private long cursor;
        private int step;
        private final Set<UUID> participants = new LinkedHashSet<>();
        private final Set<UUID> tarotExcluded = new LinkedHashSet<>();
        private final Set<UUID> frozenPlayers = new LinkedHashSet<>();
        private final Map<UUID, Map<Holder<MobEffect>, MobEffectInstance>> savedUntrackedEffects = new HashMap<>();

        private Rewind(Cast cast, long startTick) {
            this.cast = cast;
            this.startedGameTime = cast.level() == null ? startTick : cast.level().getGameTime();
            this.cursor = startTick;
        }
    }

    /** 过滤掉受塔罗排除的玩家，得出参与本次经济/统计回滚的目标玩家集合。 */
    static Set<UUID> computeRestoredPlayers(Set<UUID> snapshotIds, Set<UUID> tarotExcluded) {
        Set<UUID> out = new LinkedHashSet<>();
        if (snapshotIds == null) {
            return out;
        }
        for (UUID id : snapshotIds) {
            if (id != null && (tarotExcluded == null || !tarotExcluded.contains(id))) {
                out.add(id);
            }
        }
        return out;
    }

    /** 在无顺序帧序列中按二分查找取 {@code <= cursor} 的最近一帧；全晚于 cursor 时退回首帧。 */
    static Frame findFrame(List<Frame> track, long cursor) {
        if (track == null || track.isEmpty()) {
            return null;
        }
        int lo = 0;
        int hi = track.size() - 1;
        int found = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (track.get(mid).tick() <= cursor) {
                found = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return found < 0 ? track.get(0) : track.get(found);
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        OnPlayerDeath.EVENT.register((victim, deathReason) -> {
            if (rewind != null) {
                XiaoyuAddon.LOGGER.info("[假世真界] 倒带中又有死亡（不追加触发）: {} reason={}",
                        victim.getName().getString(), deathReason);
                return;
            }
            if (victim instanceof ServerPlayer serverVictim) {
                onPlayerDeath(serverVictim, deathReason);
            }
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (rewind == null || !(entity instanceof ServerPlayer player)) {
                return true;
            }
            return !rewind.participants.contains(player.getUUID());
        });
        ServerTickEvents.END_SERVER_TICK.register(FalseRealmManager::tick);
        AllowGameEnd.EVENT.register((level, winStatus, looseEndsMode) ->
                isPlaying() ? GameUtils.WinStatus.NONE : GameUtils.WinStatus.NOT_MODIFY);
        AllowPlayerDeath.EVENT.register((player, reason) ->
                !(rewind != null && GameConstants.DeathReasons.FELL_OUT_OF_TRAIN.equals(reason)));
        AllowPlayerDeathWithKiller.EVENT.register((player, killer, reason) ->
                !(rewind != null && GameConstants.DeathReasons.FELL_OUT_OF_TRAIN.equals(reason)));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer joined = handler.getPlayer();
            if (joined == null) {
                return;
            }
            PendingRestore pr = PENDING_RESTORES.remove(joined.getUUID());
            if (pr == null) {
                return;
            }
            server.execute(() -> {
                ServerPlayer live = server.getPlayerList().getPlayer(joined.getUUID());
                if (live == null || live.hasDisconnected()) {
                    return;
                }
                ServerLevel targetLevel = server.getLevel(pr.dimension());
                if (targetLevel == null) {
                    return;
                }
                UUID liveRound = AddonRoundCleanup.roundId(targetLevel);
                if (liveRound == null || !Objects.equals(pr.roundId(), liveRound)) {
                    return;
                }
                Set<UUID> single = Set.of(live.getUUID());
                discardBodiesForPlayers(targetLevel, safePlayArea(targetLevel), single);
                int replaySizeBefore = currentReplayTimelineSize();
                restore(live, targetLevel, pr.snapshot());
                restoreReplayTimeline(replaySizeBefore);
                XiaoyuAddon.LOGGER.info("[假世真界] 断线玩家重连后补完快照还原: {}", live.getGameProfile().getName());
            });
        });
    }

    public static boolean isPlaying() {
        return rewind != null;
    }

    public static boolean start(ServerPlayer caster) {
        if (caster == null) {
            return false;
        }
        ServerLevel level = caster.serverLevel();
        if (SRE.isLobby || level == null) {
            return false;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
        UUID roundId = AddonRoundCleanup.roundId(level);
        if (gameWorld == null || !gameWorld.isRunning() || roundId == null) {
            XiaoyuAddon.LOGGER.info("[假世真界] 施放被拒(回合未运行): caster={}", caster.getName().getString());
            return false;
        }
        if (MeetingManager.isActive()) {
            caster.displayClientMessage(
                    Component.translatable("message.xiaoyu.gao_xiaodi.false_realm_meeting"), true);
            XiaoyuAddon.LOGGER.info("[假世真界] 施放被拒(会议中): caster={}", caster.getName().getString());
            return false;
        }
        GaoxiaodiRoleData data = RoleData.getNullable(GaoxiaodiRoleData.class, caster);
        if (data == null) {
            XiaoyuAddon.LOGGER.warn("[假世真界] 施放被拒(没有角色数据): caster={}", caster.getName().getString());
            return false;
        }
        long now = level.getGameTime();
        if (data.isOnTriggerCooldown(now)) {
            long left = (data.getCooldownUntil() - now) / 20L;
            caster.displayClientMessage(Component.translatable("message.xiaoyu.gao_xiaodi.false_realm_cooldown", left), true);
            return false;
        }
        if (ACTIVE.containsKey(caster.getUUID())) {
            caster.displayClientMessage(
                    Component.translatable("message.xiaoyu.gao_xiaodi.false_realm_already"), true);
            return false;
        }

        UUID windowId = UUID.randomUUID();
        AABB playArea = safePlayArea(level);

        Map<UUID, Snapshot> snapshots = new LinkedHashMap<>();
        Map<UUID, Long> lastAliveTicks = new LinkedHashMap<>();
        for (ServerPlayer player : level.players()) {
            Snapshot snap = snapshot(player);
            snapshots.put(player.getUUID(), snap);
            if (snap.alive()) {
                lastAliveTicks.put(player.getUUID(), now);
            }
        }
        // 也囊括本局已处于核心休息区的参与者，确保快照覆盖同局所有相关玩家
        if (level.getServer() != null) {
            for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
                if (!snapshots.containsKey(player.getUUID())
                        && MatchRestStateApi.isResting(player)
                        && gameWorld.getRole(player) != null) {
                    snapshots.put(player.getUUID(), snapshot(player));
                }
            }
        }

        List<WorldItemSnapshot> worldItems = captureWorldItems(level, playArea);
        Map<BlockPos, List<ItemStack>> containers = captureContainers(level, playArea);
        Map<UUID, Integer> playerKillsSnap = capturePlayerKills(level, gameWorld, snapshots.keySet());
        Map<UUID, KillInfoCopy> killInfoSnap = captureKillInfo(snapshots.keySet());
        Map<UUID, PlayerStatsData> statsSnap = capturePlayerStats(snapshots.keySet());

        SREGameTimeComponent timeComp = SREGameTimeComponent.KEY.get(level);
        int gameTimeSnapshot = timeComp == null ? -1 : timeComp.getTime();
        int replayTimelineSize = currentReplayTimelineSize();

        long endTick = now + GaoxiaodiRoleData.FALSE_REALM_WINDOW_TICKS;
        Cast cast = new Cast(
                windowId,
                caster.getUUID(),
                level,
                roundId,
                now,
                endTick,
                playArea,
                gameTimeSnapshot,
                replayTimelineSize,
                snapshots,
                new LinkedHashMap<>(),
                lastAliveTicks,
                worldItems,
                containers,
                playerKillsSnap,
                killInfoSnap,
                statsSnap);

        ACTIVE.put(caster.getUUID(), cast);
        recordFrames(cast, now);
        MatchRollbackEvents.SNAPSHOT.invoker().onRollbackSnapshot(windowId, level);

        data.setWindowTicks(GaoxiaodiRoleData.FALSE_REALM_WINDOW_TICKS);
        data.sync();
        caster.displayClientMessage(Component.translatable("message.xiaoyu.gao_xiaodi.false_realm_start"), true);
        XiaoyuAddon.LOGGER.info("[假世真界] 开窗: window={} caster={} 快照人数={} 物品={} 容器={}",
                windowId, caster.getName().getString(), snapshots.size(), worldItems.size(), containers.size());
        return true;
    }

    private static AABB safePlayArea(ServerLevel level) {
        AreasWorldComponent areas = AreasWorldComponent.KEY.get(level);
        AABB box = areas == null ? null : areas.getPlayArea();
        if (box != null) {
            return box;
        }
        return new AABB(-256, -64, -256, 256, 320, 256);
    }

    private static Snapshot snapshot(ServerPlayer player) {
        ListTag inventory = new ListTag();
        player.getInventory().save(inventory);
        Map<ResourceLocation, ItemStack> extraSlots = new LinkedHashMap<>();
        ExtraSlotComponent extra = ExtraSlotComponent.KEY.maybeGet(player).orElse(null);
        if (extra != null && extra.SLOTS != null) {
            for (Map.Entry<ResourceLocation, ItemStack> e : extra.SLOTS.entrySet()) {
                if (e.getKey() != null && e.getValue() != null && !e.getValue().isEmpty()) {
                    extraSlots.put(e.getKey(), e.getValue().copy());
                }
            }
        }
        SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(player);
        SREPlayerMoodComponent mood = SREPlayerMoodComponent.KEY.get(player);
        SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.get(player);
        SREWeakArmorPlayerComponent weakArmor = SREWeakArmorPlayerComponent.KEY.maybeGet(player).orElse(null);
        SREPlayerPsychoComponent psycho = SREPlayerPsychoComponent.KEY.maybeGet(player).orElse(null);
        SREPlayerPoisonComponent poison = SREPlayerPoisonComponent.KEY.maybeGet(player).orElse(null);
        return new Snapshot(
                player.position(),
                player.getRotationVector(),
                inventory.copy(),
                extraSlots,
                player.getHealth(),
                shop == null ? 0 : shop.balance,
                mood == null ? 0f : mood.getMood(),
                armor == null ? 0 : armor.getArmor(),
                armor == null ? 0 : armor.timedArmorTicks,
                weakArmor == null ? 0 : weakArmor.getWeakArmor(),
                weakArmor == null ? 0 : weakArmor.weakArmorTicks,
                weakArmor == null || weakArmor.blockedDeathReasons == null
                        ? Set.of() : Set.copyOf(weakArmor.blockedDeathReasons),
                weakArmor != null && weakArmor.blockAllDeathReasons,
                psycho == null ? 0 : psycho.getPsychoTicks(),
                psycho == null ? 0 : psycho.getArmour(),
                psycho == null ? 0 : psycho.type,
                poison == null ? 0 : poison.getPoisonTicks(),
                poison != null && poison.fakePoison,
                poison == null ? null : poison.poisoner,
                GameUtils.isPlayerAliveAndSurvival(player),
                player.gameMode.getGameModeForPlayer());
    }

    private static List<WorldItemSnapshot> captureWorldItems(ServerLevel level, AABB area) {
        List<WorldItemSnapshot> out = new ArrayList<>();
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, area)) {
            if (!item.isRemoved() && !item.getItem().isEmpty()) {
                out.add(new WorldItemSnapshot(
                        item.position(),
                        item.getDeltaMovement(),
                        item.getItem().copy(),
                        item.hasPickUpDelay()));
            }
        }
        return out;
    }

    private static Map<BlockPos, List<ItemStack>> captureContainers(ServerLevel level, AABB area) {
        Map<BlockPos, List<ItemStack>> out = new LinkedHashMap<>();
        int minCX = SectionPos.blockToSectionCoord(Mth.floor(area.minX));
        int maxCX = SectionPos.blockToSectionCoord(Mth.floor(area.maxX));
        int minCZ = SectionPos.blockToSectionCoord(Mth.floor(area.minZ));
        int maxCZ = SectionPos.blockToSectionCoord(Mth.floor(area.maxZ));
        for (int cx = minCX; cx <= maxCX; cx++) {
            for (int cz = minCZ; cz <= maxCZ; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (Map.Entry<BlockPos, BlockEntity> entry : chunk.getBlockEntities().entrySet()) {
                    BlockPos pos = entry.getKey();
                    if (!area.contains(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5)) {
                        continue;
                    }
                    if (entry.getValue() instanceof Container container) {
                        int size = container.getContainerSize();
                        List<ItemStack> items = new ArrayList<>(size);
                        for (int i = 0; i < size; i++) {
                            items.add(container.getItem(i).copy());
                        }
                        out.put(pos.immutable(), items);
                    }
                }
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    private static Map<UUID, Integer> capturePlayerKills(ServerLevel level, SREGameWorldComponent gameWorld,
                                                          Set<UUID> snapshotIds) {
        Map<UUID, Integer> out = new LinkedHashMap<>();
        if (PER_PLAYER_KILLS_FIELD != null) {
            try {
                Object raw = PER_PLAYER_KILLS_FIELD.get(gameWorld);
                if (raw instanceof Map<?, ?> map) {
                    for (Map.Entry<?, ?> e : map.entrySet()) {
                        if (e.getKey() instanceof UUID id && e.getValue() instanceof Integer count) {
                            out.put(id, count);
                        }
                    }
                    return out;
                }
            } catch (Throwable ignored) {
            }
        }
        for (UUID id : snapshotIds) {
            int kills = gameWorld.getPlayerKills(id);
            if (kills > 0) {
                out.put(id, kills);
            }
        }
        for (ServerPlayer player : level.players()) {
            int kills = gameWorld.getPlayerKills(player.getUUID());
            if (kills > 0) {
                out.put(player.getUUID(), kills);
            }
        }
        return out;
    }

    private static Map<UUID, KillInfoCopy> captureKillInfo(Set<UUID> participantIds) {
        Map<UUID, KillInfoCopy> out = new LinkedHashMap<>();
        for (UUID id : participantIds) {
            GameUtils.PlayerKillInfo info = GameUtils.serverCacheKillState.get(id);
            if (info != null) {
                out.put(id, new KillInfoCopy(new ArrayList<>(info.deaths), new ArrayList<>(info.kills)));
            }
        }
        for (Map.Entry<UUID, GameUtils.PlayerKillInfo> e : GameUtils.serverCacheKillState.entrySet()) {
            if (e.getKey() != null && e.getValue() != null && !out.containsKey(e.getKey())) {
                out.put(e.getKey(), new KillInfoCopy(
                        new ArrayList<>(e.getValue().deaths), new ArrayList<>(e.getValue().kills)));
            }
        }
        return out;
    }

    private static Map<UUID, PlayerStatsData> capturePlayerStats(Set<UUID> playerIds) {
        Map<UUID, PlayerStatsData> out = new LinkedHashMap<>();
        for (UUID id : playerIds) {
            PlayerStats stats = PlayerStatsManager.get(id);
            if (stats != null) {
                out.put(id, copyStatsToData(stats));
            }
        }
        return out;
    }

    private static PlayerStatsData copyStatsToData(PlayerStats src) {
        PlayerStatsData dst = new PlayerStatsData();
        dst.setUuid(src.getPlayerUuid() == null ? null : src.getPlayerUuid().toString());
        dst.setTotalPlayTime(src.getTotalPlayTime());
        dst.setTotalGamesPlayed(src.getTotalGamesPlayed());
        dst.setTotalKills(src.getTotalKills());
        dst.setTotalDeaths(src.getTotalDeaths());
        dst.setTotalWins(src.getTotalWins());
        dst.setTotalLosses(src.getTotalLosses());
        dst.setTotalTeamKills(src.getTotalTeamKills());
        dst.setTotalLoversWins(src.getTotalLoversWins());
        dst.setTotalCivilianGames(src.getTotalCivilianGames());
        dst.setTotalCivilianWins(src.getTotalCivilianWins());
        dst.setTotalCivilianKills(src.getTotalCivilianKills());
        dst.setTotalCivilianDeaths(src.getTotalCivilianDeaths());
        dst.setTotalKillerGames(src.getTotalKillerGames());
        dst.setTotalKillerWins(src.getTotalKillerWins());
        dst.setTotalKillerKills(src.getTotalKillerKills());
        dst.setTotalKillerDeaths(src.getTotalKillerDeaths());
        dst.setTotalNeutralGames(src.getTotalNeutralGames());
        dst.setTotalNeutralWins(src.getTotalNeutralWins());
        dst.setTotalNeutralKills(src.getTotalNeutralKills());
        dst.setTotalNeutralDeaths(src.getTotalNeutralDeaths());
        dst.setTotalSheriffGames(src.getTotalSheriffGames());
        dst.setTotalSheriffWins(src.getTotalSheriffWins());
        dst.setTotalSheriffKills(src.getTotalSheriffKills());
        dst.setTotalSheriffDeaths(src.getTotalSheriffDeaths());
        Map<String, PlayerStatsData.RoleStatsData> roleMap = new LinkedHashMap<>();
        for (Map.Entry<ResourceLocation, PlayerStats.RoleStats> e : src.getRoleStats().entrySet()) {
            PlayerStats.RoleStats rs = e.getValue();
            if (e.getKey() == null || rs == null) {
                continue;
            }
            PlayerStatsData.RoleStatsData data = new PlayerStatsData.RoleStatsData();
            data.setTimesPlayed(rs.getTimesPlayed());
            data.setKillsAsRole(rs.getKillsAsRole());
            data.setDeathsAsRole(rs.getDeathsAsRole());
            data.setWinsAsRole(rs.getWinsAsRole());
            data.setLossesAsRole(rs.getLossesAsRole());
            data.setTeamKillsAsRole(rs.getTeamKillsAsRole());
            roleMap.put(e.getKey().toString(), data);
        }
        dst.setRoleStats(roleMap);
        return dst;
    }

    private static int currentReplayTimelineSize() {
        GameReplayData data = SRE.REPLAY_MANAGER != null ? SRE.REPLAY_MANAGER.currentReplayData : null;
        if (data == null || data.getTimeline() == null) {
            return -1;
        }
        return data.getTimeline().size();
    }

    private static void onPlayerDeath(ServerPlayer victim, ResourceLocation deathReason) {
        if (GameConstants.DeathReasons.SHOT_INNOCENT.equals(deathReason)) {
            return;
        }
        if (ACTIVE.isEmpty()) {
            return;
        }
        for (Cast cast : List.copyOf(ACTIVE.values())) {
            if (!cast.snapshots().containsKey(victim.getUUID())) {
                continue;
            }
            ServerLevel level = cast.level();
            if (level == null || !level.getServer().isRunning()) {
                continue;
            }
            if (!isWindowValid(cast)) {
                abort(cast.casterId(), "invalid_before_trigger");
                continue;
            }
            trigger(cast);
        }
    }

    private static void tick(MinecraftServer server) {
        if (rewind != null) {
            tickRewind(server);
            return;
        }
        if (ACTIVE.isEmpty()) {
            return;
        }
        for (Cast cast : List.copyOf(ACTIVE.values())) {
            ServerPlayer caster = server.getPlayerList().getPlayer(cast.casterId());
            if (!isWindowValid(cast)) {
                abort(cast.casterId(), "window_invalid");
                continue;
            }
            long now = cast.level().getGameTime();
            recordFrames(cast, now);
            if (now >= cast.endTick()) {
                abort(cast.casterId(), "window_expired");
                if (caster != null) {
                    caster.displayClientMessage(
                            Component.translatable("message.xiaoyu.gao_xiaodi.false_realm_done"), true);
                }
                continue;
            }
            if (caster != null) {
                GaoxiaodiRoleData data = RoleData.getNullable(GaoxiaodiRoleData.class, caster);
                if (data != null) {
                    int left = (int) Math.max(0, cast.endTick() - now);
                    if (data.getWindowTicks() - left >= 10 || left == 0) {
                        data.setWindowTicks(left);
                        data.sync();
                    }
                }
            }
        }
    }

    private static void recordFrames(Cast cast, long now) {
        ServerLevel level = cast.level();
        if (level == null) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            UUID id = player.getUUID();
            if (!cast.snapshots().containsKey(id) || !GameUtils.isPlayerAliveAndSurvival(player)) {
                continue;
            }
            cast.lastAliveTicks().put(id, now);
            List<Frame> track = cast.tracks().computeIfAbsent(id, k -> new ArrayList<>());
            double x = player.getX();
            double y = player.getY();
            double z = player.getZ();
            float yaw = player.getYRot();
            float pitch = player.getXRot();
            if (!track.isEmpty() && track.getLast().samePose(x, y, z, yaw, pitch)) {
                continue;
            }
            track.add(new Frame(now, x, y, z, yaw, pitch));
        }
    }

    private static void tickRewind(MinecraftServer server) {
        Rewind playing = rewind;
        if (playing == null) {
            return;
        }
        Cast cast = playing.cast;
        ServerLevel level = cast.level();
        if (level == null || !server.isRunning()) {
            finishRewind("server_stop", false);
            return;
        }
        if (!isWindowValid(cast)) {
            finishRewind("interrupted", false);
            return;
        }
        if (playing.step >= REWIND_TICKS) {
            finishRewind("done", true);
            return;
        }

        int stride = playing.step < 20 ? REWIND_STRIDE_SLOW
                : (playing.step < 80 ? REWIND_STRIDE_FAST : REWIND_STRIDE_SLOW);
        playing.cursor = Math.max(cast.startTick(), playing.cursor - stride);
        long cursor = playing.cursor;
        playing.tarotExcluded.addAll(tarotMeetingMembers(level));

        for (Map.Entry<UUID, Snapshot> entry : cast.snapshots().entrySet()) {
            UUID id = entry.getKey();
            ServerPlayer player = server.getPlayerList().getPlayer(id);
            if (player == null) {
                continue;
            }
            boolean inLevelOrRest = player.level() == level || MatchRestStateApi.isResting(player);
            if (!inLevelOrRest || playing.tarotExcluded.contains(id)) {
                continue;
            }
            Snapshot snap = entry.getValue();
            if (!snap.alive()) {
                continue;
            }
            boolean aliveNow = GameUtils.isPlayerAliveAndSurvival(player);
            if (aliveNow) {
                playing.participants.add(id);
            } else if (!playing.participants.contains(id)) {
                Long aliveUntil = cast.lastAliveTicks().get(id);
                Frame death = lastFrame(cast, id);
                long deathTick = aliveUntil != null ? aliveUntil : (death == null ? Long.MIN_VALUE : death.tick());
                if (death == null || cursor > deathTick) {
                    continue;
                }
                if (!reviveForRewind(playing, player, level, cast.playArea(), death)) {
                    continue;
                }
                playing.participants.add(id);
                playing.frozenPlayers.add(id);
            }
            moveToFrame(player, cast, id, cursor);
        }
        playing.step++;
    }

    private static void moveToFrame(ServerPlayer player, Cast cast, UUID id, long cursor) {
        Frame frame = frameAt(cast, id, cursor);
        if (frame == null) {
            return;
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.teleportTo(cast.level(), frame.x(), frame.y(), frame.z(), Set.of(), frame.yaw(), frame.pitch());
        player.setYHeadRot(frame.yaw());
    }

    private static boolean reviveForRewind(Rewind playing, ServerPlayer player, ServerLevel level,
                                           AABB playArea, Frame death) {
        discardBodiesForPlayers(level, playArea, Set.of(player.getUUID()));
        // GameUtils.revivePlayer 内部会通过 Core 休息区 Mixin 迁出休息区并调用一次 recordPlayerRevival，不再重复记档
        GameUtils.revivePlayer(player, death.x(), death.y(), death.z());
        player.setHealth(player.getMaxHealth());
        player.setGameMode(GameType.ADVENTURE);
        player.setDeltaMovement(Vec3.ZERO);
        freeze(playing, player);
        return true;
    }

    private static Frame frameAt(Cast cast, UUID id, long cursor) {
        return findFrame(cast.tracks().get(id), cursor);
    }

    private static Frame lastFrame(Cast cast, UUID id) {
        List<Frame> track = cast.tracks().get(id);
        return track == null || track.isEmpty() ? null : track.get(track.size() - 1);
    }

    private static Set<UUID> tarotMeetingMembers(ServerLevel level) {
        try {
            SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
            if (gameWorld == null) {
                return Set.of();
            }
            ServerPlayer fool = TarotAssemblyManager.findFoolPlayer(level, gameWorld);
            if (fool == null) {
                return Set.of();
            }
            FoolPlayerComponent comp = FoolPlayerComponent.KEY.get(fool);
            if (comp == null || !comp.inMeeting) {
                return Set.of();
            }
            Set<UUID> members = new LinkedHashSet<>(comp.meetingOriginalPositions.keySet());
            members.add(fool.getUUID());
            return members;
        } catch (Throwable t) {
            return Set.of();
        }
    }

    private static boolean isWindowValid(Cast cast) {
        ServerLevel level = cast.level();
        if (level == null) {
            return false;
        }
        UUID liveRound = AddonRoundCleanup.roundId(level);
        if (liveRound == null || !Objects.equals(cast.roundId(), liveRound)) {
            return false;
        }
        return !MeetingManager.isActive();
    }

    private static void abort(UUID casterId, String reason) {
        Cast cast = ACTIVE.remove(casterId);
        if (cast == null) {
            return;
        }
        MatchRollbackEvents.DISCARD.invoker().onRollbackDiscard(cast.windowId(), cast.level());
        MinecraftServer server = cast.level() == null ? null : cast.level().getServer();
        ServerPlayer caster = server == null ? null : server.getPlayerList().getPlayer(casterId);
        if (caster != null) {
            GaoxiaodiRoleData data = RoleData.getNullable(GaoxiaodiRoleData.class, caster);
            if (data != null) {
                data.clearWindow();
                data.sync();
            }
        }
        XiaoyuAddon.LOGGER.info("[假世真界] 撤窗({}): window={} caster={}", reason, cast.windowId(), casterId);
    }

    private static void trigger(Cast cast) {
        if (rewind != null) {
            return;
        }
        if (ACTIVE.remove(cast.casterId()) == null) {
            return;
        }
        // 作废同一对局下的其余并发观测窗，防止回溯后它们继续触发或留下陈旧检查点
        for (Map.Entry<UUID, Cast> other : List.copyOf(ACTIVE.entrySet())) {
            Cast otherCast = other.getValue();
            if (otherCast != null && Objects.equals(otherCast.roundId(), cast.roundId())
                    && otherCast.level() == cast.level()) {
                abort(other.getKey(), "superseded_by_rewind");
            }
        }
        net.xiaoyu.addon.item.WanfaChatCast.clear();
        ServerLevel level = cast.level();
        if (level == null) {
            MatchRollbackEvents.DISCARD.invoker().onRollbackDiscard(cast.windowId(), null);
            return;
        }
        recordFrames(cast, level.getGameTime());

        rewind = new Rewind(cast, level.getGameTime());
        rewind.tarotExcluded.addAll(tarotMeetingMembers(level));
        broadcastFx(level, FalseRealmFxS2C.START, REWIND_TICKS);

        for (Map.Entry<UUID, Snapshot> entry : cast.snapshots().entrySet()) {
            UUID id = entry.getKey();
            if (!entry.getValue().alive() || rewind.tarotExcluded.contains(id)) {
                continue;
            }
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
            if (player == null || player.level() != level) {
                continue;
            }
            freeze(rewind, player);
            rewind.frozenPlayers.add(id);
        }
        XiaoyuAddon.LOGGER.info("[假世真界] 开始倒带: window={} caster={} 时长={}tick",
                cast.windowId(), cast.casterId(), REWIND_TICKS);
    }

    private static void finishRewind(String reason, boolean restoreState) {
        Rewind playing = rewind;
        rewind = null;
        if (playing == null) {
            return;
        }
        Cast cast = playing.cast;
        ServerLevel level = cast.level();
        MinecraftServer server = level == null ? null : level.getServer();

        if (!restoreState) {
            MatchRollbackEvents.DISCARD.invoker().onRollbackDiscard(cast.windowId(), level);
            if (server != null) {
                for (UUID id : playing.frozenPlayers) {
                    thaw(playing, server.getPlayerList().getPlayer(id));
                }
            }
            if (level != null) {
                broadcastFx(level, FalseRealmFxS2C.STOP, 0);
            }
            XiaoyuAddon.LOGGER.info("[假世真界] 倒带中断({}): caster={}", reason, cast.casterId());
            return;
        }

        net.xiaoyu.addon.item.WanfaChatCast.clear();
        // 先恢复容器/掉落/时钟/击杀统计与抽奖经济检查点，再还原玩家余额，避免 shop.sync() 写出虚假收支流水
        if (level != null) {
            restoreWorldState(level, cast);
        }
        Set<UUID> restoredPlayers = computeRestoredPlayers(cast.snapshots().keySet(), playing.tarotExcluded);
        // 注意：MatchDetailRecorder 将空集合视为“全员回滚”，全部被塔罗排除时必须发送 DISCARD 而非 RESTORE
        if (!restoredPlayers.isEmpty()) {
            MatchRollbackEvents.RESTORE.invoker().onRollbackRestore(cast.windowId(), level, restoredPlayers);
        } else {
            MatchRollbackEvents.DISCARD.invoker().onRollbackDiscard(cast.windowId(), level);
        }

        Set<UUID> aliveToClearBodies = new HashSet<>();
        for (Map.Entry<UUID, Snapshot> e : cast.snapshots().entrySet()) {
            if (e.getValue().alive() && !playing.tarotExcluded.contains(e.getKey())) {
                aliveToClearBodies.add(e.getKey());
            }
        }
        if (level != null && !aliveToClearBodies.isEmpty()) {
            discardBodiesForPlayers(level, cast.playArea(), aliveToClearBodies);
        }

        int restored = 0;
        if (server != null && level != null) {
            for (Map.Entry<UUID, Snapshot> entry : cast.snapshots().entrySet()) {
                UUID id = entry.getKey();
                if (playing.tarotExcluded.contains(id)) {
                    ServerPlayer excluded = server.getPlayerList().getPlayer(id);
                    if (excluded != null) {
                        thaw(playing, excluded);
                    }
                    continue;
                }
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                if (player == null) {
                    PENDING_RESTORES.put(id, new PendingRestore(level.dimension(), cast.roundId(), entry.getValue()));
                    continue;
                }
                // 所有未受塔罗排除的在线玩家（含已切维度/休息区玩家）一律当场传送并完整还原
                thaw(playing, player);
                restore(player, level, entry.getValue());
                restored++;
            }
        }
        // 在所有 revivePlayer 调用结束后再统一截断时间线，消除还原阶段产生的多余复活回放条目
        restoreReplayTimeline(cast.replayTimelineSize());

        if (level != null) {
            broadcastFx(level, FalseRealmFxS2C.DONE, 0);
            long now = level.getGameTime();
            ServerPlayer caster = server == null ? null : server.getPlayerList().getPlayer(cast.casterId());
            if (caster != null) {
                GaoxiaodiRoleData data = RoleData.getNullable(GaoxiaodiRoleData.class, caster);
                if (data != null) {
                    data.clearWindow();
                    int extraTicks = GaoxiaodiRoleData.COOLDOWN_AFTER_TRIGGER_SECONDS * 20;
                    if (extraTicks > 0) {
                        data.setCooldownUntil(now + extraTicks);
                        SREAbilityPlayerComponent ability = SREAbilityPlayerComponent.KEY.get(caster);
                        ability.setSkillCooldown(GaoxiaodiRoles.FALSE_REALM_ID, extraTicks);
                        ability.sync();
                    }
                    data.sync();
                }
                caster.displayClientMessage(
                        Component.translatable("message.xiaoyu.gao_xiaodi.false_realm_rewind"), true);
            }
            for (ServerPlayer player : level.players()) {
                player.displayClientMessage(
                        Component.translatable("message.xiaoyu.gao_xiaodi.false_realm_rewind_all"), false);
            }
        }
        XiaoyuAddon.LOGGER.info("[假世真界] 倒带结束({}): window={} caster={} 还原在线={} 挂起离线={}",
                reason, cast.windowId(), cast.casterId(), restored, PENDING_RESTORES.size());
    }

    private static void restoreWorldState(ServerLevel level, Cast cast) {
        // 先关闭该世界玩家正在打开的容器界面，防止读写并发复制
        for (ServerPlayer p : level.players()) {
            if (p.containerMenu != p.inventoryMenu) {
                p.closeContainer();
            }
        }
        restoreContainers(level, cast.containerSnapshots());
        restoreWorldItems(level, cast.playArea(), cast.worldItems());
        restoreGameTime(level, cast.gameTimeSnapshot());
        restoreKillTracking(level, cast);
    }

    private static void restoreContainers(ServerLevel level, Map<BlockPos, List<ItemStack>> snapshots) {
        for (Map.Entry<BlockPos, List<ItemStack>> entry : snapshots.entrySet()) {
            BlockPos pos = entry.getKey();
            if (!level.isLoaded(pos)) {
                continue;
            }
            BlockEntity be = level.getBlockEntity(pos);
            if (!(be instanceof Container container)) {
                continue;
            }
            List<ItemStack> saved = entry.getValue();
            int size = container.getContainerSize();
            for (int i = 0; i < size; i++) {
                ItemStack stack = i < saved.size() ? saved.get(i).copy() : ItemStack.EMPTY;
                container.setItem(i, stack);
            }
            container.setChanged();
        }
    }

    private static void restoreWorldItems(ServerLevel level, AABB area, List<WorldItemSnapshot> savedItems) {
        for (ItemEntity current : level.getEntitiesOfClass(ItemEntity.class, area)) {
            current.discard();
        }
        for (WorldItemSnapshot snap : savedItems) {
            ItemEntity entity = new ItemEntity(level, snap.pos().x, snap.pos().y, snap.pos().z, snap.stack().copy());
            entity.setDeltaMovement(snap.vel());
            if (snap.hasPickupDelay()) {
                entity.setDefaultPickUpDelay();
            } else {
                entity.setNoPickUpDelay();
            }
            level.addFreshEntity(entity);
        }
    }

    private static void restoreGameTime(ServerLevel level, int gameTimeSnapshot) {
        if (gameTimeSnapshot < 0) {
            return;
        }
        SREGameTimeComponent timeComp = SREGameTimeComponent.KEY.get(level);
        if (timeComp != null) {
            timeComp.setTime(gameTimeSnapshot);
            timeComp.sync();
        }
    }

    @SuppressWarnings("unchecked")
    private static void restoreKillTracking(ServerLevel level, Cast cast) {
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
        if (gameWorld != null) {
            boolean restoredMap = false;
            if (PER_PLAYER_KILLS_FIELD != null) {
                try {
                    Object raw = PER_PLAYER_KILLS_FIELD.get(gameWorld);
                    if (raw instanceof Map<?, ?> map) {
                        Map<UUID, Integer> mutable = (Map<UUID, Integer>) map;
                        mutable.clear();
                        mutable.putAll(cast.playerKillsSnapshot());
                        restoredMap = true;
                    }
                } catch (Throwable ignored) {
                }
            }
            if (!restoredMap) {
                gameWorld.resetPerPlayerKills();
                for (Map.Entry<UUID, Integer> e : cast.playerKillsSnapshot().entrySet()) {
                    for (int i = 0; i < e.getValue(); i++) {
                        gameWorld.addPlayerKill(e.getKey());
                    }
                }
            }
            gameWorld.sync();
        }

        // 全量还原 GameUtils.serverCacheKillState（消除窗口期间非快照玩家新增的击杀缓存）
        GameUtils.serverCacheKillState.clear();
        for (Map.Entry<UUID, KillInfoCopy> e : cast.killInfoSnapshot().entrySet()) {
            GameUtils.PlayerKillInfo info = new GameUtils.PlayerKillInfo();
            info.deaths.addAll(e.getValue().deaths());
            info.kills.addAll(e.getValue().kills());
            GameUtils.serverCacheKillState.put(e.getKey(), info);
        }

        // 还原 PlayerStats
        for (Map.Entry<UUID, PlayerStatsData> e : cast.statsSnapshot().entrySet()) {
            PlayerStats stats = PlayerStatsManager.get(e.getKey());
            if (stats != null && e.getValue() != null) {
                stats.replaceWith(e.getValue());
            }
        }
    }

    private static void restoreReplayTimeline(int savedSize) {
        if (savedSize < 0 || SRE.REPLAY_MANAGER == null || SRE.REPLAY_MANAGER.currentReplayData == null) {
            return;
        }
        List<GameReplayData.ReplayEvent> timeline = SRE.REPLAY_MANAGER.currentReplayData.getTimeline();
        if (timeline != null && timeline.size() > savedSize) {
            timeline.subList(savedSize, timeline.size()).clear();
        }
    }

    private static void discardBodiesForPlayers(ServerLevel level, AABB area, Set<UUID> playerIds) {
        if (playerIds.isEmpty()) {
            return;
        }
        for (PlayerBodyEntity body : level.getEntitiesOfClass(PlayerBodyEntity.class, area)) {
            if (playerIds.contains(body.getPlayerUuid())) {
                body.discard();
            }
        }
    }

    private static void freeze(Rewind playing, ServerPlayer player) {
        int ticks = REWIND_TICKS + 20;
        UUID id = player.getUUID();
        Holder<MobEffect>[] banEffects = new Holder[] {
                ModEffects.MOVE_BANED, ModEffects.SKILL_BANED, ModEffects.USED_BANED
        };
        if (playing != null) {
            Map<Holder<MobEffect>, MobEffectInstance> saved =
                    playing.savedUntrackedEffects.computeIfAbsent(id, k -> new LinkedHashMap<>());
            for (Holder<MobEffect> eff : banEffects) {
                if (!saved.containsKey(eff)) {
                    MobEffectInstance existing = player.getEffect(eff);
                    if (existing != null && EffectOwnershipApi.getSources(id, eff).isEmpty()) {
                        saved.put(eff, new MobEffectInstance(existing));
                    }
                }
            }
        }
        for (Holder<MobEffect> eff : banEffects) {
            EffectOwnershipApi.claim(id, eff, AddonRoundCleanup.OWNER_FALSE_REALM);
            player.addEffect(new MobEffectInstance(eff, ticks, 0, true, false, false));
        }
    }

    private static void thaw(Rewind playing, ServerPlayer player) {
        if (player == null) {
            return;
        }
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.MOVE_BANED, AddonRoundCleanup.OWNER_FALSE_REALM);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.SKILL_BANED, AddonRoundCleanup.OWNER_FALSE_REALM);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.USED_BANED, AddonRoundCleanup.OWNER_FALSE_REALM);
        if (playing == null) {
            return;
        }
        Map<Holder<MobEffect>, MobEffectInstance> saved = playing.savedUntrackedEffects.remove(player.getUUID());
        if (saved == null || saved.isEmpty()) {
            return;
        }
        int elapsed = playing.cast.level() == null
                ? 0
                : (int) Math.max(0L, playing.cast.level().getGameTime() - playing.startedGameTime);
        for (Map.Entry<Holder<MobEffect>, MobEffectInstance> entry : saved.entrySet()) {
            if (player.hasEffect(entry.getKey())) {
                continue;
            }
            MobEffectInstance prior = entry.getValue();
            int remaining = prior.isInfiniteDuration() ? -1 : prior.getDuration() - elapsed;
            if (remaining == -1 || remaining > 0) {
                player.addEffect(new MobEffectInstance(
                        prior.getEffect(), remaining, prior.getAmplifier(),
                        prior.isAmbient(), prior.isVisible(), prior.showIcon()));
            }
        }
    }

    private static void broadcastFx(ServerLevel level, int phase, int ticks) {
        for (ServerPlayer player : level.players()) {
            ServerPlayNetworking.send(player, new FalseRealmFxS2C(phase, ticks));
        }
    }

    private static void restore(ServerPlayer player, ServerLevel level, Snapshot snap) {
        if (player.containerMenu != player.inventoryMenu) {
            player.closeContainer();
        }
        if (snap.alive() && (!GameUtils.isPlayerAliveAndSurvival(player) || MatchRestStateApi.isResting(player))) {
            // GameUtils.revivePlayer 通过 Core 休息区 Mixin 清理 /rest 暂存并恢复生命身份；不重复记录回放复活
            GameUtils.revivePlayer(player, snap.pos().x, snap.pos().y, snap.pos().z);
        }

        player.getInventory().clearContent();
        player.getInventory().load(snap.inventory());
        ExtraSlotComponent extra = ExtraSlotComponent.KEY.maybeGet(player).orElse(null);
        if (extra != null) {
            extra.clear();
            for (Map.Entry<ResourceLocation, ItemStack> e : snap.extraSlots().entrySet()) {
                extra.setItem(e.getKey(), e.getValue().copy());
            }
            extra.sync();
        }
        player.getInventory().setChanged();
        player.containerMenu.broadcastChanges();

        player.setSwimming(false);
        player.stopRiding();
        player.stopFallFlying();
        player.stopSleeping();
        player.stopUsingItem();
        player.setShiftKeyDown(false);
        player.setCamera(player);
        player.clearFire();

        SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.get(player);
        if (armor != null) {
            armor.armor = snap.shield();
            armor.timedArmorTicks = snap.shieldTimedTicks();
            armor.sync();
        }
        SREWeakArmorPlayerComponent weakArmor = SREWeakArmorPlayerComponent.KEY.maybeGet(player).orElse(null);
        if (weakArmor != null) {
            weakArmor.setWeakArmor(snap.weakArmor(), snap.weakArmorTicks(),
                    new HashSet<>(snap.weakBlockedReasons()), snap.weakBlockAll());
            weakArmor.sync();
        }
        SREPlayerPsychoComponent psycho = SREPlayerPsychoComponent.KEY.maybeGet(player).orElse(null);
        if (psycho != null) {
            psycho.type = snap.psychoType();
            psycho.setArmour(snap.psychoArmour());
            psycho.setPsychoTicks(snap.psychoTicks());
            psycho.sync();
        }
        SREPlayerPoisonComponent poison = SREPlayerPoisonComponent.KEY.maybeGet(player).orElse(null);
        if (poison != null) {
            poison.poisonTicks = snap.poisonTicks();
            poison.fakePoison = snap.poisonFake();
            poison.poisoner = snap.poisoner();
            poison.sync();
        }

        if (snap.alive()) {
            player.setGameMode(snap.gameMode() != null ? snap.gameMode() : GameType.ADVENTURE);
            player.setHealth(Math.max(1.0F, Math.min(player.getMaxHealth(), snap.health())));
        } else {
            player.setGameMode(GameType.SPECTATOR);
        }

        // 单次传送定位（支持跨维度从休息区回到对局世界）
        player.teleportTo(level, snap.pos().x, snap.pos().y, snap.pos().z,
                Set.of(), snap.rotation().y, snap.rotation().x);
        player.setDeltaMovement(Vec3.ZERO);
        player.addEffect(new MobEffectInstance(ModEffects.SAFE_TIME, 20, 0, true, false, true));

        net.xiaoyu.addon.compat.VoiceGroupCompat.leaveGroup(player);
        SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(player);
        if (shop != null) {
            shop.balance = snap.money();
            shop.sync();
        }
        SREPlayerMoodComponent mood = SREPlayerMoodComponent.KEY.get(player);
        if (mood != null) {
            mood.setMood(snap.mood());
            mood.sync();
        }
    }

    public static void clearAll() {
        PENDING_RESTORES.clear();
        Rewind playing = rewind;
        if (playing != null) {
            rewind = null;
            MatchRollbackEvents.DISCARD.invoker().onRollbackDiscard(playing.cast.windowId(), playing.cast.level());
            ServerLevel level = playing.cast.level();
            if (level != null) {
                for (UUID id : playing.frozenPlayers) {
                    thaw(playing, level.getServer().getPlayerList().getPlayer(id));
                }
                broadcastFx(level, FalseRealmFxS2C.STOP, 0);
            }
            XiaoyuAddon.LOGGER.info("[假世真界] 倒带被回合清扫打断: caster={}", playing.cast.casterId());
        }
        if (ACTIVE.isEmpty()) {
            return;
        }
        for (UUID id : new ArrayList<>(ACTIVE.keySet())) {
            abort(id, "round_cleanup");
        }
    }
}
