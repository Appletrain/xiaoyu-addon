package net.xiaoyu.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameRoundEndComponent;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.stats.PlayerStats;
import io.wifi.starrailexpress.stats.PlayerStatsManager;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * 倒戈者的**统计面板**按官方「杀手中立」口径结算（2026-12-09，A 方案）。
 *
 * <h2>为什么还要动这里</h2>
 * {@link TraitorWinCrownMixin} 已经在 {@code recordWinStats} 跑完之后按名单纠了一次皇冠，
 * 但那是「事后补救」：{@code PlayerStats} 的胜负计数、按职业计数、{@code ProgressionDataManager}
 * 的成长结算都在**纠偏之前**就写进存档了。倒戈者保留原职业，于是：
 * <ul>
 *   <li>杀手胜 → {@code winWithKiller()} 为 false（原职业是平民）→ 统计记**输**；</li>
 *   <li>平民胜 → {@code winWithInnocent()} 为 true（原职业是平民）→ 统计记**赢**（他明明站杀手那边）；</li>
 *   <li>分类计数走原职业 → 记「平民胜/平民局」，官方口径应是中立。</li>
 * </ul>
 *
 * <h2>做法</h2>
 * 在官方的逐人循环里把两个判定换成「按人」的结果，并把他命中的分类计数改成中立：
 * <ul>
 *   <li>{@code KILLERS} 结算 → 倒戈者算赢（官方 {@code winWithKiller()} 只看角色对象，没有玩家参数，无法按人区分）；</li>
 *   <li>{@code PASSENGERS/TIME} 结算 → 倒戈者算输；</li>
 *   <li>命中后 {@code incrementTotalCivilian/Sheriff/KillerWins} → 改记 {@code incrementTotalNeutralWins}
 *       （与官方「杀手中立：算赢、栏位记中立」一致）。</li>
 * </ul>
 *
 * <p>官方循环里没有把当前玩家传给这些调用，这里在循环开头那次
 * {@code PlayerStatsManager.get(player)} 上把玩家记进线程本地变量——比按类型猜局部变量槽位稳，
 * 目标方法以后新增别的 {@code ServerPlayer} 局部变量也不会串行。
 *
 * <p>只影响「有人赢/输」的计数；其它结局（恋人、独狼、赌徒……）仍按官方角色判定，
 * 属于已知边角（见 README §11.10）。
 */
@Mixin(GameUtils.class)
public class TraitorWinStatsMixin {

    /** 当前正在结算的玩家；由 {@code recordWinStats} 循环开头写入，循环结束（RETURN）清掉。 */
    @Unique
    private static final ThreadLocal<ServerPlayer> XIAOYU_STATS_OWNER = new ThreadLocal<>();

    /**
     * 本次结算里已经记过「胜负」的玩家。官方现版本对每个玩家只调一次分类自增，
     * 这里加一道幂等闸：万一上游以后在别的分支再自增一次，也不会出现「一次结算记两遍」。
     * 键是 UUID，所以同一个玩家的多个分类入口只放行第一个。
     */
    @Unique
    private static final ThreadLocal<Set<UUID>> XIAOYU_COUNTED = new ThreadLocal<>();

    @WrapOperation(method = "recordWinStats", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/stats/PlayerStatsManager;get(Lnet/minecraft/server/level/ServerPlayer;)Lio/wifi/starrailexpress/stats/PlayerStats;"))
    private static PlayerStats xiaoyu$rememberOwner(ServerPlayer player, Operation<PlayerStats> original) {
        XIAOYU_STATS_OWNER.set(player);
        return original.call(player);
    }

    /** 杀手阵营胜：倒戈者按官方「杀手中立」算赢，不再看他保留的原职业。 */
    @WrapOperation(method = "recordWinStats", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/api/SRERole;winWithKiller()Z"))
    private static boolean xiaoyu$traitorWinsWithKiller(SRERole role, Operation<Boolean> original) {
        if (xiaoyu$isCurrentTraitor()) {
            return true;
        }
        return original.call(role);
    }

    /** 平民/超时结算：倒戈者不算赢（他保留的原职业是平民，官方会误判成赢）。 */
    @WrapOperation(method = "recordWinStats", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/api/SRERole;winWithInnocent()Z"))
    private static boolean xiaoyu$traitorLosesWithInnocent(SRERole role, Operation<Boolean> original) {
        if (xiaoyu$isCurrentTraitor()) {
            return false;
        }
        return original.call(role);
    }

    @WrapOperation(method = "recordWinStats", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/stats/PlayerStats;incrementTotalCivilianWins()V"))
    private static void xiaoyu$civilianWinAsNeutral(PlayerStats stats, Operation<Void> original) {
        if (xiaoyu$isCurrentTraitor()) {
            if (xiaoyu$firstCountThisRound()) {
                stats.incrementTotalNeutralWins();
            }
            return;
        }
        original.call(stats);
    }

    @WrapOperation(method = "recordWinStats", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/stats/PlayerStats;incrementTotalSheriffWins()V"))
    private static void xiaoyu$sheriffWinAsNeutral(PlayerStats stats, Operation<Void> original) {
        if (xiaoyu$isCurrentTraitor()) {
            if (xiaoyu$firstCountThisRound()) {
                stats.incrementTotalNeutralWins();
            }
            return;
        }
        original.call(stats);
    }

    @WrapOperation(method = "recordWinStats", at = @At(value = "INVOKE",
            target = "Lio/wifi/starrailexpress/stats/PlayerStats;incrementTotalKillerWins()V"))
    private static void xiaoyu$killerWinAsNeutral(PlayerStats stats, Operation<Void> original) {
        if (xiaoyu$isCurrentTraitor()) {
            if (xiaoyu$firstCountThisRound()) {
                stats.incrementTotalNeutralWins();
            }
            return;
        }
        original.call(stats);
    }

    @Inject(method = "recordWinStats", at = @At("RETURN"))
    private static void xiaoyu$clearOwner(ServerLevel world, SREGameRoundEndComponent roundEnd,
                                          SREGameWorldComponent gameComponent, boolean onlyOneWinner,
                                          CallbackInfo ci) {
        XIAOYU_STATS_OWNER.remove();
        XIAOYU_COUNTED.remove();
    }

    @Unique
    private static boolean xiaoyu$isCurrentTraitor() {
        ServerPlayer player = XIAOYU_STATS_OWNER.get();
        return player != null && Traitors.isTraitor(player);
    }

    /** 同一玩家在一次结算里只放行第一笔记账；没有当前玩家时（理论上不会）放行，保持官方行为。 */
    @Unique
    private static boolean xiaoyu$firstCountThisRound() {
        ServerPlayer player = XIAOYU_STATS_OWNER.get();
        if (player == null) {
            return true;
        }
        Set<UUID> counted = XIAOYU_COUNTED.get();
        if (counted == null) {
            counted = new HashSet<>();
            XIAOYU_COUNTED.set(counted);
        }
        return counted.add(player.getUUID());
    }
}
