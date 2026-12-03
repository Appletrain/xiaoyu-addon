package net.xiaoyu.addon.role.behavior;

import io.wifi.starrailexpress.SRE;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.api.data.RoleData;
import io.wifi.starrailexpress.cca.AreasWorldComponent;
import io.wifi.starrailexpress.cca.SREArmorPlayerComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerMoodComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.compat.TrainVoicePlugin;
import io.wifi.starrailexpress.content.entity.PlayerBodyEntity;
import io.wifi.starrailexpress.event.AllowGameEnd;
import io.wifi.starrailexpress.event.AllowPlayerDeath;
import io.wifi.starrailexpress.event.AllowPlayerDeathWithKiller;
import io.wifi.starrailexpress.event.OnPlayerDeath;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import net.exmo.sre.meeting.MeetingManager;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.network.FalseRealmFxS2C;
import org.agmas.noellesroles.game.roles.innocence.fool.FoolPlayerComponent;
import org.agmas.noellesroles.game.roles.innocence.fool.TarotAssemblyManager;
import org.agmas.noellesroles.init.ModEffects;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import net.xiaoyu.addon.role.catalog.GaoxiaodiRoles;
import net.xiaoyu.addon.role.state.GaoxiaodiRoleData;
/**
 * 假世真界（高小弟）—— 帧级快照 + 全场回溯（真人倒带）。
 *
 * <h2>规则（2026-10-31 用户定案）</h2>
 * <ul>
 * <li>按下技能后进入 <b>30 秒观测窗</b>；窗内只要有玩家阵亡，就把<b>全体玩家</b>回溯到按技能那一刻。</li>
 * <li>窗内自己阵亡也算（= 自救）。</li>
 * <li><b>小脑不触发</b>：好人误杀好人导致凶手被判死（{@code shot_innocent}）不算「有人阵亡」。</li>
 * <li>窗内回合结束或进了会议 → 直接作废。</li>
 * <li>未触发冷却 60 秒（技能自身 CD），触发后 450 秒（{@link GaoxiaodiRoleData#COOLDOWN_AFTER_TRIGGER_SECONDS}）。</li>
 * </ul>
 *
 * <h2>倒带动效（2026-10-31 第二轮定案：真人倒带 + 灰色窗口）</h2>
 * <ul>
 * <li>触发后不再瞬移落地，而是先播 <b>5 秒（{@value #REWIND_TICKS} tick）</b>的倒带：
 *     窗内每 tick 录一帧（坐标 + 朝向），倒带时<b>把真人按帧倒着拉回去</b>，
 *     不给假人、不发轨迹包 —— 客户端只需要收一个灰窗遮罩的开关。</li>
 * <li>变速：前 20 tick 走 {@value #REWIND_STRIDE_SLOW} 帧/tick（慢，被拽住），
 *     中段 60 tick 走 {@value #REWIND_STRIDE_FAST} 帧/tick（快，糊成一条线），
 *     最后 20 tick 回到 {@value #REWIND_STRIDE_SLOW} 帧/tick（收尾，落位不突兀）。
 *     合计约 620 帧 ≈ 600 帧的窗口，正好把 30 秒压进 5 秒。</li>
 * <li>窗内死掉的人<b>不是</b>一开始就复活：等磁带回卷到「他死的那一帧」时才让他重新出现
 *     （见 {@link #reviveForRewind}）—— 这样画面是「死掉的人被时间倒着拉回来」，而不是
 *     「尸体突然站起来站在原地等」。</li>
 * <li>倒带期间全场禁移动/技能/道具（{@link ModEffects#MOVE_BANED} 等）且不受伤
 *     （挂在 {@code ALLOW_DAMAGE}，按 AGENTS §4 路径 B 处理，不在这里判死）。</li>
 * </ul>
 *
 * <h2>为什么快照放静态表而不是 RoleData</h2>
 * 每个玩家一份 {@code ListTag} 背包 + 坐标，几十人就是几十 KB；
 * {@code SimpleRoleData} 的 NBT 是**每次 sync 都整包发给客户端**的，塞进去会顶爆包上限。
 * 逐帧轨迹同理：只活在服务端内存里，窗口结束就丢，不落盘、不同步。
 *
 * <h2>为什么用 {@code OnPlayerDeath} 而不是 {@code ALLOW_DAMAGE}</h2>
 * 见 AGENTS §4：本游戏的「阵亡」是 {@code killPlayer} 的直接判死，
 * 只有官方死亡事件能可靠拿到「谁死了 + 死因」；伤害事件拿不到死因，也分不清致死与非致死。
 *
 * <p>贴图/文案：{@code message.xiaoyu.gao_xiaodi.false_realm_*}。
 */
public final class FalseRealmManager {

    /** 倒带总时长（tick）：用户定案 5 秒。 */
    private static final int REWIND_TICKS = 100;

    /** 变速倒带的慢/快步长（帧/tick）。合计 20*2 + 60*9 + 20*2 = 620 帧。 */
    private static final int REWIND_STRIDE_SLOW = 2;
    private static final int REWIND_STRIDE_FAST = 9;

    /** 活跃的观测窗（key = 高小弟 UUID）。同一时刻可能有多局/多个高小弟，所以用 Map 而不是单例。 */
    private static final Map<UUID, Cast> ACTIVE = new LinkedHashMap<>();

    /** 正在播放的倒带。触发即收（{@link #trigger} 会先把窗从 {@link #ACTIVE} 摘掉），所以只会有一个。 */
    private static Rewind rewind;

    private static boolean registered;

    private FalseRealmManager() {
    }

    /** 一个玩家在某一 tick 的位置与朝向（倒带的最小单位）。 */
    private record Frame(long tick, double x, double y, double z, float yaw, float pitch) {
    }

    /** 一个玩家在按下技能那一刻的样子。 */
    private record Snapshot(Vec3 pos, Vec2 rotation, ListTag inventory, int money, float mood,
                            int shield, boolean alive, GameType gameMode) {
    }

    /** 一次施放。 */
    private record Cast(UUID casterId, ServerLevel level, long startTick, long endTick,
                        Map<UUID, Snapshot> snapshots, Map<UUID, List<Frame>> tracks) {
    }

    /** 倒带进度（服务端内存态，不进 NBT）。 */
    private static final class Rewind {
        private final Cast cast;
        private long cursor;
        private int step;
        /** 这次倒带里要跟着被拽回去的人（= 快照活着的人，死掉的复活后才加入）。 */
        private final Set<UUID> participants = new LinkedHashSet<>();
        /**
         * 正在参加「愚者塔罗会」的人（见 {@link #tarotMeetingMembers(ServerLevel)}）。
         * 一旦被记进来就不再退出：会议可能在倒带中途结束，那之后他们仍不能按会议坐标被还原。
         */
        private final Set<UUID> tarotExcluded = new LinkedHashSet<>();

        private Rewind(Cast cast, long startTick) {
            this.cast = cast;
            this.cursor = startTick;
        }
    }

    public static void register() {
        if (registered) {
            return;
        }
        registered = true;
        // 死亡侧：只记录「窗内有人真死了」，真正的回溯放到 tick 里做 ——
        // 在死亡事件回调里再调 killPlayer/teleport 会把同一次死亡链打断（源 Mod 的排序也很脆弱）。
        OnPlayerDeath.EVENT.register((victim, deathReason) -> {
            // 倒带正在播：这一下要算进「已被撤销的死亡」，不能再触发一次回溯
            if (rewind != null) {
                XiaoyuAddon.LOGGER.info("[假世真界] 倒带中又有死亡（不追加触发）: {} reason={}",
                        victim.getName().getString(), deathReason);
                return;
            }
            // 官方事件给的是 Player；本模组的死亡链一律以 ServerPlayer 为准（客户端不会走到这）
            if (victim instanceof ServerPlayer serverVictim) {
                onPlayerDeath(serverVictim, deathReason);
            }
        });
        // 倒带期间谁都不掉血。走 ALLOW_DAMAGE（AGENTS §4 路径 B：免伤，不判死），
        // 这样即使有人拿着刀对倒地的人补刀，也不会在 5 秒里打出第二桩死亡。
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (rewind == null || !(entity instanceof ServerPlayer player)) {
                return true;
            }
            return !rewind.participants.contains(player.getUUID());
        });
        ServerTickEvents.END_SERVER_TICK.register(FalseRealmManager::tick);
        // 胜负判定必须让位给倒带（2026-10-31 小鱼问「最后一个杀手在窗内被刀，算结束还是回溯」）：
        // 官方的胜负是每 tick 在组件收尾回调里现算的（SREMurderGameMode#tickServerGameLoop），
        // 刀落下那一 tick 最后一个杀手已经是旁观态 → 会当场判 PASSENGERS 并 stopGame，
        // 倒带连第一帧都来不及播（下一 tick isWindowValid 就 false 了）。
        // 这里在倒带期间返回 NONE（= 本 tick 不结束）：等 5 秒倒带把死者拉回来，下一 tick 官方重算
        // 自然看到「杀手还活着」，回合继续。返回 NOT_MODIFY 才是默认的「不干预」。
        AllowGameEnd.EVENT.register((level, winStatus, looseEndsMode) ->
                isPlaying() ? GameUtils.WinStatus.NONE : GameUtils.WinStatus.NOT_MODIFY);
        // 兜底一道：倒带那 5 秒里没人该因为「坐标」被判死。
        // 愚者塔罗会把参与者放在 z=20000 的会议场景，官方靠 havingMeeting 免掉
        // 「掉出列车」（SREGameWorldComponent 里那一支）；会议一结束这个旗就落了，
        // 而我们若在收尾时把某人 setPos 回会议坐标（或没来得及跳开会中人），
        // 下一 tick 就会整批判死 —— 2026-11-07 玩家报的「回溯让塔罗会玩家全灭」。
        // 这里只拦 fell_out_of_train，不碰别的死因（真被刀杀的死亡仍然照常发生、照常被倒带撤销）。
        AllowPlayerDeath.EVENT.register((player, reason) ->
                !(rewind != null && GameConstants.DeathReasons.FELL_OUT_OF_TRAIN.equals(reason)));
        AllowPlayerDeathWithKiller.EVENT.register((player, killer, reason) ->
                !(rewind != null && GameConstants.DeathReasons.FELL_OUT_OF_TRAIN.equals(reason)));
    }

    /** 倒带正在播（含刚触发、还没跑第一帧的那一 tick）。 {@code AllowGameEnd} 用。 */
    public static boolean isPlaying() {
        return rewind != null;
    }

    /** 高小弟按 G：开始观测窗。返回 false 表示没开成（未在局内 / 已在窗内 / 冷却中）。 */
    public static boolean start(ServerPlayer caster) {
        if (caster == null) {
            return false;
        }
        ServerLevel level = caster.serverLevel();
        if (SRE.isLobby || level == null) {
            return false;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
        if (gameWorld == null || !gameWorld.isRunning()) {
            XiaoyuAddon.LOGGER.info("[假世真界] 施放被拒(回合未运行): caster={}", caster.getName().getString());
            return false;
        }
        // 会议中开窗毫无意义：tick 里 isWindowValid 会立刻把它作废，玩家只会看到"按了没反应"。
        // 2026-11-02 加：之前这条是静默失败，排查时完全看不出为什么没效果。
        if (MeetingManager.isActive()) {
            caster.displayClientMessage(
                    Component.translatable("message.xiaoyu.gao_xiaodi.false_realm_meeting"), true);
            XiaoyuAddon.LOGGER.info("[假世真界] 施放被拒(会议中): caster={}", caster.getName().getString());
            return false;
        }
        GaoxiaodiRoleData data = RoleData.getNullable(GaoxiaodiRoleData.class, caster);
        if (data == null) {
            // 角色数据没挂上（换职业/回放还原后可能出现）：技能放不出来，但场上没人知道原因
            XiaoyuAddon.LOGGER.warn("[假世真界] 施放被拒(没有角色数据): caster={}", caster.getName().getString());
            return false;
        }
        long now = level.getGameTime();
        if (data.isOnTriggerCooldown(now)) {
            long left = (data.getCooldownUntil() - now) / 20L;
            caster.displayClientMessage(Component.translatable("message.xiaoyu.gao_xiaodi.false_realm_cooldown", left), true);
            XiaoyuAddon.LOGGER.info("[假世真界] 施放被拒(额外冷却): caster={} 剩余={}s", caster.getName().getString(), left);
            return false;
        }
        if (ACTIVE.containsKey(caster.getUUID())) {
            caster.displayClientMessage(
                    Component.translatable("message.xiaoyu.gao_xiaodi.false_realm_already"), true);
            XiaoyuAddon.LOGGER.info("[假世真界] 施放被拒(观测窗已开): caster={}", caster.getName().getString());
            return false;
        }

        Map<UUID, Snapshot> snapshots = new LinkedHashMap<>();
        for (ServerPlayer player : level.players()) {
            snapshots.put(player.getUUID(), snapshot(player));
        }
        long endTick = now + GaoxiaodiRoleData.FALSE_REALM_WINDOW_TICKS;
        Map<UUID, List<Frame>> tracks = new LinkedHashMap<>();
        ACTIVE.put(caster.getUUID(), new Cast(caster.getUUID(), level, now, endTick, snapshots, tracks));
        data.setWindowTicks(GaoxiaodiRoleData.FALSE_REALM_WINDOW_TICKS);
        data.sync();
        caster.displayClientMessage(Component.translatable("message.xiaoyu.gao_xiaodi.false_realm_start"), true);
        XiaoyuAddon.LOGGER.info("[假世真界] 开窗: caster={} 快照人数={} 结束tick={}",
                caster.getName().getString(), snapshots.size(), endTick);
        return true;
    }

    private static Snapshot snapshot(ServerPlayer player) {
        ListTag inventory = new ListTag();
        player.getInventory().save(inventory);
        SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(player);
        SREPlayerMoodComponent mood = SREPlayerMoodComponent.KEY.get(player);
        SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.get(player);
        return new Snapshot(player.position(), player.getRotationVector(),
                inventory.copy(),
                shop == null ? 0 : shop.balance,
                mood == null ? 0f : mood.getMood(),
                armor == null ? 0 : armor.getArmor(),
                GameUtils.isPlayerAliveAndSurvival(player),
                player.gameMode.getGameModeForPlayer());
    }

    private static void onPlayerDeath(ServerPlayer victim, ResourceLocation deathReason) {
        // 小脑：好人误杀好人 → 凶手被判死，这一条不算「有人阵亡」，不触发回溯（用户 2026-10-31 定案）
        if (GameConstants.DeathReasons.SHOT_INNOCENT.equals(deathReason)) {
            return;
        }
        if (ACTIVE.isEmpty()) {
            return;
        }
        for (Cast cast : List.copyOf(ACTIVE.values())) {
            if (!cast.snapshots().containsKey(victim.getUUID())) {
                continue;   // 不是这一局的人（快照里没有）
            }
            ServerLevel level = cast.level();
            if (level == null || !level.getServer().isRunning()) {
                continue;
            }
            if (!isWindowValid(cast)) {
                abort(cast.casterId, "invalid_before_trigger");
                continue;
            }
            trigger(cast);
        }
    }

    private static void tick(MinecraftServer server) {
        // 倒带期间不推进任何窗口：5 秒内别的窗过期就等倒带播完再说（见 tickRewind 的收尾）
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
                abort(cast.casterId, "window_invalid");
                continue;
            }
            long now = cast.level().getGameTime();
            // 先录这一 tick 的轨迹（窗口有效才录，避免把作废后的走位也录进去）
            recordFrames(cast, now);
            if (now >= cast.endTick()) {
                abort(cast.casterId, "window_expired");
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
                    // 每 10 tick 同步一次就够 HUD 用了，别每 tick 发包
                    if (data.getWindowTicks() - left >= 10 || left == 0) {
                        data.setWindowTicks(left);
                        data.sync();
                    }
                }
            }
        }
    }

    /** 给窗口里的每个活人录一帧。死了的人不录 —— 旁观态的位置没有回放意义。 */
    private static void recordFrames(Cast cast, long now) {
        ServerLevel level = cast.level();
        if (level == null) {
            return;
        }
        for (ServerPlayer player : level.players()) {
            if (!cast.snapshots().containsKey(player.getUUID())) {
                continue;
            }
            if (!GameUtils.isPlayerAliveAndSurvival(player)) {
                continue;
            }
            cast.tracks().computeIfAbsent(player.getUUID(), key -> new ArrayList<>())
                    .add(new Frame(now, player.getX(), player.getY(), player.getZ(),
                            player.getYRot(), player.getXRot()));
        }
    }

    /**
     * 倒带的一帧：按变速步长把时间轴往回拨，再把每个参与者按「那个时间点的位置」拉过去。
     */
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
        // 中断路径：开会 / 回合结束 —— 不落位（那时落位会把人从会议里拽出来），只解冻收场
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
        // 会议可能在倒带途中开始/结束，每 tick 重新认一遍；认进来的人本局都不再参与
        playing.tarotExcluded.addAll(tarotMeetingMembers(level));

        for (Map.Entry<UUID, Snapshot> entry : cast.snapshots().entrySet()) {
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
            if (player == null || player.level() != level) {
                continue;
            }
            if (playing.tarotExcluded.contains(entry.getKey())) {
                continue;   // 塔罗会参与者：位置与状态交给会议系统，别拽
            }
            Snapshot snap = entry.getValue();
            if (!snap.alive()) {
                continue;   // 施放前就阵亡的人：保持旁观，不参与倒带
            }
            boolean aliveNow = GameUtils.isPlayerAliveAndSurvival(player);
            if (aliveNow) {
                playing.participants.add(entry.getKey());
            } else if (!playing.participants.contains(entry.getKey())) {
                // 窗内被杀的人：等磁带回卷到「他死的那一帧」才让他重新出现
                Frame death = lastFrame(cast, entry.getKey());
                if (death == null || cursor > death.tick()) {
                    continue;
                }
                if (!reviveForRewind(player, snap, death)) {
                    continue;
                }
                playing.participants.add(entry.getKey());
            }
            moveToFrame(player, cast, entry.getKey(), cursor);
        }
        playing.step++;
    }

    /** 把一个人拉到时间轴 {@code cursor} 对应的位置与朝向。 */
    private static void moveToFrame(ServerPlayer player, Cast cast, UUID id, long cursor) {
        Frame frame = frameAt(cast, id, cursor);
        if (frame == null) {
            return;
        }
        player.setDeltaMovement(Vec3.ZERO);
        player.setPos(frame.x(), frame.y(), frame.z());
        player.setYRot(frame.yaw());
        player.setXRot(frame.pitch());
        player.setYHeadRot(frame.yaw());
        // 用 connection.teleport 而不是 teleportTo：前者才带朝向，客户端才会立刻接受这次位移
        player.connection.teleport(frame.x(), frame.y(), frame.z(), frame.yaw(), frame.pitch());
    }

    /** 磁带回卷到死亡帧：撤销死亡、取回身体，让他能跟着一起倒着走。 */
    private static boolean reviveForRewind(ServerPlayer player, Snapshot snap, Frame death) {
        ServerLevel level = player.serverLevel();
        if (level == null) {
            return false;
        }
        // 自己的尸体先删：不删的话他会站在尸体位置上，两个人影叠在一起
        for (PlayerBodyEntity body : level.getEntitiesOfClass(PlayerBodyEntity.class,
                AreasWorldComponent.KEY.get(level).getPlayArea())) {
            if (player.getUUID().equals(body.getPlayerUuid())) {
                body.discard();
                break;
            }
        }
        SRERole role = SREGameWorldComponent.KEY.get(level).getRole(player);
        GameUtils.revivePlayer(player, death.x(), death.y(), death.z());
        player.setHealth(player.getMaxHealth());
        // 与 restore() 同序：先记复活，再切模式（否则重播/结算会认为他从没死过）
        if (role != null) {
            SRE.REPLAY_MANAGER.recordPlayerRevival(player.getUUID(), role);
        }
        player.setGameMode(GameType.ADVENTURE);
        player.setDeltaMovement(Vec3.ZERO);
        // 复活的那一瞬也要冻住：后面还有几格磁带要走，不冻会被他自己的按键拽偏
        freeze(player);
        XiaoyuAddon.LOGGER.info("[假世真界] 回卷到死亡帧，撤销死亡: {} tick={}",
                player.getGameProfile().getName(), death.tick());
        return true;
    }

    /** 时间轴 {@code cursor} 上这个人该在哪一帧（取 tick <= cursor 的最后一帧）。 */
    private static Frame frameAt(Cast cast, UUID id, long cursor) {
        List<Frame> track = cast.tracks().get(id);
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

    private static Frame lastFrame(Cast cast, UUID id) {
        List<Frame> track = cast.tracks().get(id);
        return track == null || track.isEmpty() ? null : track.get(track.size() - 1);
    }

    /**
     * 当前正在参加「愚者塔罗会」的玩家（含愚者本人）。
     *
     * <p>为什么倒带必须躲开他们（2026-11-07 实测 bug）：塔罗会把人送到
     * {@code z = 20000} 的高空会议场景，官方 {@code SREGameWorldComponent} 在数玩家「掉出列车」时
     * 专门用 {@code TarotAssemblyManager.havingMeeting} 放过他们。问题在于：
     * <ul>
     * <li>倒带会逐 tick 把参与者强拉到历史坐标 —— 会议中途被拽走，投票/解散判定全乱；</li>
     * <li>更致命的是收尾 {@code restore()}：如果快照坐标正好是会议场景，人被送回去时会议已经结束
     *     （{@code havingMeeting} 已落），下一 tick 就会被判 {@code FELL_OUT_OF_TRAIN} 整批处死。</li>
     * </ul>
     * 所以会议参与者对这次倒带一律「不冻结、不拉、不还原」：位置与状态完全交给会议系统。
     * 他们仍能看见灰窗遮罩（那是全场的），只是不跟着磁带后退。
     */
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
            // 愚者/会议组件缺失（别的整合包没装 noellesroles 之类）不能让倒带整个崩掉
            return Set.of();
        }
    }

    /** 窗口是否还有效：回合必须还在跑，且没人在开会（用户定案：结束回合或进会议直接作废）。 */
    private static boolean isWindowValid(Cast cast) {
        ServerLevel level = cast.level();
        if (level == null) {
            return false;
        }
        SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
        if (gameWorld == null || !gameWorld.isRunning()) {
            return false;
        }
        return !MeetingManager.isActive();
    }

    /** 作废：撤窗，但不给触发冷却（没触发就不该吃 450 秒）。 */
    private static void abort(UUID casterId, String reason) {
        Cast cast = ACTIVE.remove(casterId);
        if (cast == null) {
            return;
        }
        ServerPlayer caster = cast.level() == null ? null : cast.level().getServer()
                .getPlayerList().getPlayer(casterId);
        if (caster != null) {
            GaoxiaodiRoleData data = RoleData.getNullable(GaoxiaodiRoleData.class, caster);
            if (data != null) {
                data.clearWindow();
                data.sync();
            }
        }
        XiaoyuAddon.LOGGER.info("[假世真界] 撤窗({}): caster={}", reason, casterId);
    }

    /** 真正回溯：摘窗 → 开倒带（5 秒）→ {@link #finishRewind} 里落地。 */
    private static void trigger(Cast cast) {
        if (rewind != null) {
            // 已经在播倒带了：第二次施放触发的死亡只能等这次播完（5 秒内不可能有两局同时回溯）
            return;
        }
        if (ACTIVE.remove(cast.casterId()) == null) {
            return;   // 别人已经先触发了
        }
        ServerLevel level = cast.level();
        if (level == null) {
            return;
        }
        // 触发这一 tick 也补录一帧：倒带的起点必须是「死亡发生的那一刻」，
        // 否则最后几格轨迹缺一帧，画面会从死亡前的姿势直接跳到尸体位置。
        recordFrames(cast, level.getGameTime());

        rewind = new Rewind(cast, level.getGameTime());
        // 愚者塔罗会的参与者不参与这次倒带（理由见 tarotMeetingMembers 的注释）
        rewind.tarotExcluded.addAll(tarotMeetingMembers(level));
        broadcastFx(level, FalseRealmFxS2C.START, REWIND_TICKS);
        // 立刻冻住所有「快照活着」的人：倒带是逐 tick 强拉位置，不冻住会和他们自己的操作打架
        for (Map.Entry<UUID, Snapshot> entry : cast.snapshots().entrySet()) {
            if (!entry.getValue().alive()) {
                continue;   // 施放前就死的旁观者不冻
            }
            if (rewind.tarotExcluded.contains(entry.getKey())) {
                continue;   // 会议中的人不动：他们正站在会议场景里，冻住会把投票/解散卡坏
            }
            ServerPlayer player = level.getServer().getPlayerList().getPlayer(entry.getKey());
            if (player == null || player.level() != level) {
                continue;
            }
            freeze(player);
        }
        XiaoyuAddon.LOGGER.info("[假世真界] 开始倒带: caster={} 帧数={} 时长={}tick",
                cast.casterId(), cast.tracks().values().stream().mapToInt(List::size).sum(), REWIND_TICKS);
    }

    /** 倒带落地：把所有人（含倒带中复活的人）还原到快照，解冻、收遮罩、进 450 秒冷却。 */
    private static void finishRewind(String reason, boolean restoreState) {
        Rewind playing = rewind;
        rewind = null;
        if (playing == null) {
            return;
        }
        Cast cast = playing.cast;
        ServerLevel level = cast.level();
        MinecraftServer server = level == null ? null : level.getServer();

        int restored = 0;
        if (server != null) {
            for (Map.Entry<UUID, Snapshot> entry : cast.snapshots().entrySet()) {
                ServerPlayer player = server.getPlayerList().getPlayer(entry.getKey());
                if (player == null) {
                    continue;   // 掉线的人不处理：他既没死也没法传送回来
                }
                if (player.level() != level) {
                    continue;   // 换维度了（理论上不会），跳过以免传送到不存在的坐标
                }
                thaw(player);
                if (restoreState && !playing.tarotExcluded.contains(entry.getKey())) {
                    // 塔罗会参与者不还原：他们的快照位置可能在会议场景里，一还原就会被判「掉出列车」
                    restore(player, entry.getValue());
                    restored++;
                }
            }
        }

        if (level != null) {
            broadcastFx(level, restoreState ? FalseRealmFxS2C.DONE : FalseRealmFxS2C.STOP, 0);
            long now = level.getGameTime();
            ServerPlayer caster = server == null ? null : server.getPlayerList().getPlayer(cast.casterId());
            if (caster != null) {
                GaoxiaodiRoleData data = RoleData.getNullable(GaoxiaodiRoleData.class, caster);
                if (data != null) {
                    data.clearWindow();
                    // 2026-11-02 修：触发后的额外冷却默认 0（技能自己 60 秒 CD 说了算），
                    // 因为用户要的是「设了 CD 就能复用」，450 秒那道锁把技能变成了整局只用一次。
                    // 额外锁若哪天要恢复，必须同时写进官方冷却表，否则技能栏的读条不会动、
                    // 玩家只会看到「就绪」却按不出来（之前就是这样）。
                    int extraTicks = GaoxiaodiRoleData.COOLDOWN_AFTER_TRIGGER_SECONDS * 20;
                    if (extraTicks > 0) {
                        data.setCooldownUntil(now + extraTicks);
                        io.wifi.starrailexpress.cca.SREAbilityPlayerComponent ability =
                                io.wifi.starrailexpress.cca.SREAbilityPlayerComponent.KEY.get(caster);
                        ability.setSkillCooldown(GaoxiaodiRoles.FALSE_REALM_ID, extraTicks);
                        ability.sync();
                    }
                    data.sync();
                }
                caster.displayClientMessage(
                        Component.translatable("message.xiaoyu.gao_xiaodi.false_realm_rewind"), true);
            }
            if (restoreState) {
                for (ServerPlayer player : level.players()) {
                    player.displayClientMessage(
                            Component.translatable("message.xiaoyu.gao_xiaodi.false_realm_rewind_all"), false);
                }
            }
        }
        XiaoyuAddon.LOGGER.info("[假世真界] 倒带结束({}): caster={} 还原人数={}",
                reason, cast.casterId(), restored);
    }

    /** 倒带期间冻结：不能走、不能放技能、不能使用道具。时长略长于倒带，防止中途解冻。 */
    private static void freeze(ServerPlayer player) {
        int ticks = REWIND_TICKS + 20;
        player.addEffect(new MobEffectInstance(ModEffects.MOVE_BANED, ticks, 0, true, false, false));
        player.addEffect(new MobEffectInstance(ModEffects.SKILL_BANED, ticks, 0, true, false, false));
        player.addEffect(new MobEffectInstance(ModEffects.USED_BANED, ticks, 0, true, false, false));
    }

    /** 解冻。倒带只有 5 秒，与其它角色状态（例如太渊里世界）重叠的概率极低，这里直接清掉。 */
    private static void thaw(ServerPlayer player) {
        player.removeEffect(ModEffects.MOVE_BANED);
        player.removeEffect(ModEffects.SKILL_BANED);
        player.removeEffect(ModEffects.USED_BANED);
    }

    private static void broadcastFx(ServerLevel level, int phase, int ticks) {
        for (ServerPlayer player : level.players()) {
            ServerPlayNetworking.send(player, new FalseRealmFxS2C(phase, ticks));
        }
    }

    /**
     * 把一个人还原到快照状态。
     *
     * <p>照官方 {@code PlayerStatsBeforeRefugee#LoadToPlayer} 的顺序抄（顺序有讲究：
     * 先清背包再载入、先停动作再传送、护盾要在 setGameMode 之前写，
     * 复活必须 {@code recordPlayerRevival} 否则重播/结算会认为他从没死过）。
     */
    private static void restore(ServerPlayer player, Snapshot snap) {
        ServerLevel level = player.serverLevel();
        player.getInventory().clearContent();
        player.getInventory().load(snap.inventory());
        player.setSwimming(false);
        player.stopRiding();
        player.stopFallFlying();
        player.stopSleeping();
        player.stopUsingItem();
        player.setShiftKeyDown(false);
        player.setCamera(player);
        player.clearFire();

        // 尸体与生死：只处理**施放瞬间还活着**的人（`snap.alive()`）。
        //
        // 2026-10-31 用户追问「使用技能前就死的角色，尸体会被删掉吗」——不会，也不该会：
        //   · 施放时活着 → 回溯后必须活着：删掉他的尸体 + 补 recordPlayerRevival + 切 ADVENTURE；
        //   · 施放时已经阵亡 → 保持阵亡：尸体原地保留、继续旁观，绝不复活。
        //     回溯只回滚「窗口内发生的变化」，不能把技能释放前的死人拉回来。
        //     （第一版无条件删尸体 + 无条件 ADVENTURE，会顺手复活本来就死的人，已修。）
        if (snap.alive()) {
            for (PlayerBodyEntity body : level.getEntitiesOfClass(PlayerBodyEntity.class,
                    AreasWorldComponent.KEY.get(level).getPlayArea())) {
                if (player.getUUID().equals(body.getPlayerUuid())) {
                    body.discard();
                    break;
                }
            }
        }

        player.teleportTo(snap.pos().x, snap.pos().y, snap.pos().z);
        player.setPos(snap.pos());
        SREArmorPlayerComponent armor = SREArmorPlayerComponent.KEY.get(player);
        if (armor != null) {
            armor.armor = snap.shield();
        }
        if (snap.alive()) {
            if (!GameUtils.isPlayerAliveAndSurvival(player)) {
                SRERole role = SREGameWorldComponent.KEY.get(level).getRole(player);
                if (role != null) {
                    SRE.REPLAY_MANAGER.recordPlayerRevival(player.getUUID(), role);
                }
                player.setGameMode(GameType.ADVENTURE);
            } else if (snap.gameMode() != null) {
                player.setGameMode(snap.gameMode());
            }
        } else {
            // 施放前就阵亡的人：官方把阵亡实现成 SPECTATOR，这里显式写回旁观，
            // 避免「换过游戏模式的旁观者」被顺手拉回生存模式。
            player.setGameMode(GameType.SPECTATOR);
        }
        player.addEffect(new MobEffectInstance(ModEffects.SAFE_TIME, 20, 0, true, false, true));
        player.teleportTo(snap.pos().x, snap.pos().y, snap.pos().z);
        player.setPos(snap.pos());
        player.setXRot(snap.rotation().x);
        player.setYRot(snap.rotation().y);
        TrainVoicePlugin.resetPlayer(player.getUUID());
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

    /** 回合结束/换局时清场（由 {@code AddonEvents} 的回合清扫调用）。 */
    public static void clearAll() {
        // 倒带中直接打断：清场后没有「落位」的意义，解冻收遮罩就行
        Rewind playing = rewind;
        if (playing != null) {
            rewind = null;
            ServerLevel level = playing.cast.level();
            if (level != null) {
                for (UUID id : playing.participants) {
                    ServerPlayer player = level.getServer().getPlayerList().getPlayer(id);
                    if (player != null) {
                        thaw(player);
                    }
                }
                broadcastFx(level, FalseRealmFxS2C.STOP, 0);
            }
            XiaoyuAddon.LOGGER.info("[假世真界] 倒带被回合清扫打断: caster={}", playing.cast.casterId());
        }
        if (ACTIVE.isEmpty()) {
            return;
        }
        List<UUID> ids = new ArrayList<>(ACTIVE.keySet());
        for (UUID id : ids) {
            abort(id, "round_cleanup");
        }
    }
}
