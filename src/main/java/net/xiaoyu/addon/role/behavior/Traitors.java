package net.xiaoyu.addon.role.behavior;

import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.network.TraitorListS2C;

import java.util.ArrayList;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 「倒戈者」名单 —— 被万业真血拉起来的平民玩家。
 *
 * <h2>为什么不换职业（2026-11-01 用户定案：方案 B）</h2>
 * 换职业（原本的 {@code xiaoyu:huang_thrall}）能一次性拿到「与杀手同胜负 + 界面显示杀手中立 +
 * 免小脑」，代价是**技能表随角色对象一起换掉** —— 官方的技能是挂在 {@code SRERole} 上的，
 * 于是被拉起来的人立刻失去自己原本的主动技能。用户实测后要求改成「保留原职业，只改阵营判定」。
 *
 * <p>所以这里只记一张 UUID 表，阵营判定在几个关键入口按玩家改：
 * <ul>
 *   <li>{@code SREGameWorldComponent#canIncreaseSurvivingInnocents} → false（不计入好人存活）</li>
 *   <li>{@code canIncreaseSurvivingKillers} → false：设计口径是「归属中立偏杀手阵营」，
 *       与官方 wind_yaose 同类，官方杀手中立一律不算杀手存活；真杀手全灭即判好人胜（2026-12-09 定案）</li>
 *   <li>{@code SREGameWorldComponent#isKillerTeam(UUID|Player)} / {@code isKillerTeamStatic} → true</li>
 *   <li>{@code SREGameWorldComponent#isInnocent(UUID|Player)} → false（他不再算好人一侧；
 *       小脑榜 / 阵营统计这类「按玩家判好人」的第三方 mod 靠它，见 README §11.10h）</li>
 *   <li>{@code SREGameWorldComponent#canSeeKillerTeammate} → true</li>
 *   <li>{@code SREGameWorldComponent#canPickUpRevolver} → false（左轮仍是杀手专属）</li>
 *   <li>{@code SRERole#canXiaonao} / {@code SRERole#canBeXiaonao} → true
 *       （他杀好人不是误杀，别人杀他也不是误杀；见 {@code mixin\TraitorXiaoNaoMixin.java}）</li>
 * </ul>
 * 结算口径：胜负与击杀/死亡分栏都按「杀手中立」记（{@code TraitorWinStatsMixin} /
 * {@code TraitorTeamKillStatMixin}）；「保留原职业、不换杀手」这个 2026-12-03 的取舍仍然有效。
 * 见 {@code mixin\TraitorFactionMixin.java} / {@code mixin\TraitorXiaoNaoMixin.java}。
 *
 * <p>名单必须同步给客户端：{@code SREGameWorldComponent} 客户端也有一份，本能高亮、结算名单分栏
 * 都从它/角色对象取阵营。同步包见 {@link TraitorListS2C}，客户端入口
 * {@code client\TraitorRosterClient.java}。
 */
public final class Traitors {

    private record Conversion(UUID caster, ResourceLocation originalRole) {}
    private static final Map<UUID, Conversion> TRAITORS = new ConcurrentHashMap<>();
    // 单人游戏两端共用进程，客户端断线和结算不得清掉服务端权威状态。
    private static volatile Set<UUID> clientRoster = Set.of();

    private Traitors() {
    }

    /** 把一个玩家记成杀手侧。重复调用无副作用（同一局里同一个人被拉第二次不会重复计）。 */
    static void mark(UUID id, UUID caster, ResourceLocation originalRole) {
        TRAITORS.putIfAbsent(id, new Conversion(caster, originalRole));
    }

    public static UUID casterOf(UUID id) {
        Conversion conversion = TRAITORS.get(id);
        return conversion == null ? null : conversion.caster();
    }

    public static ResourceLocation originalRoleOf(UUID id) {
        Conversion conversion = TRAITORS.get(id);
        return conversion == null ? null : conversion.originalRole();
    }

    public static boolean isTraitor(UUID id) {
        return id != null && TRAITORS.containsKey(id);
    }

    public static boolean onClient(UUID id) {
        return id != null && clientRoster.contains(id);
    }

    public static boolean isTraitor(Player player) {
        return player != null && (player.level().isClientSide()
                ? onClient(player.getUUID()) : isTraitor(player.getUUID()));
    }

    /** 同一职业的其他玩家必须沿用原判定，倒戈者两边都不撑局。 */
    public static boolean countsForSurvival(boolean original, UUID id) {
        return original && !isTraitor(id);
    }

    /** 仅在官方已判杀手胜时检查，保留其他中立职业的胜负流程。 */
    public static <T> boolean onlyTraitorsAlive(Iterable<T> players,
                                               java.util.function.Predicate<T> eliminated,
                                               java.util.function.Function<T, UUID> id) {
        if (TRAITORS.isEmpty()) return false;
        boolean found = false;
        for (T player : players) {
            if (eliminated.test(player)) continue;
            if (!isTraitor(id.apply(player))) return false;
            found = true;
        }
        return found;
    }

    public static int size() {
        return TRAITORS.size();
    }

    /** 当前名单快照（顺序稳定，便于日志与发包）。 */
    public static List<UUID> snapshot() {
        return sorted();
    }

    /**
     * 客户端侧覆盖名单（收包用）。
     *
     * <p>只做「整表替换」：服务端每次都是权威全量，客户端不需要做增量合并 ——
     * 增量合并一旦丢包就会永久错记，而全量最多错一个包的时间。
     */
    public static void replaceAll(Collection<UUID> ids) {
        clientRoster = Set.copyOf(ids);
    }

    /** 广播全量名单给服务端当前所有玩家（mark 之后调用）。 */
    public static void sync(MinecraftServer server) {
        if (server == null) {
            return;
        }
        TraitorListS2C payload = new TraitorListS2C(snapshot());
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(player, payload);
        }
        XiaoyuAddon.LOGGER.info("[荒] 倒戈者名单已同步：{} 人", payload.ids().size());
    }

    /**
     * 进服补发：中途进服/重连的玩家也要知道谁是倒戈者。
     *
     * <p>**空表也要发**（2026-12-09 修）：客户端的名单是整表替换，重连的客户端可能还留着上一局的
     * 名单；此时如果服务端因为「名单为空」直接返回，对方就会一直用旧名单画本能/结算分栏。
     * 空包也是权威全量，正好把对方清空。
     *
     * <p>在 {@code XiaoyuAddon#onInitialize()} 调一次（common 入口，两端都跑，但只有服务端会真有玩家加入）。
     */
    public static void registerJoinSync() {
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                ServerPlayNetworking.send(handler.getPlayer(), new TraitorListS2C(snapshot())));
    }

    /** 对局结束统一清空（见 {@code AddonRoundCleanup#fullSweep}）；静态表是进程级的，不清会串局。 */
    public static void clear() {
        TRAITORS.clear();
    }

    /**
     * 清空并广播空名单（**新一局开始时**调用，见 {@code AddonRoundCleanup#tick}）。
     *
     * <h2>为什么结束时不广播、非要等下一局开始</h2>
     * 结束画面 {@code RoundTextRenderer} 要按名单把倒戈者排进中立栏，这一屏在对局结束后
     * 还要继续显示；结束时就给客户端推空名单，倒戈者会当场「跳回」好人栏。所以两端分工：
     * <ul>
     *   <li>服务端：结束那一刻就 {@link #clear()}（后面没人再用它算胜负）；</li>
     *   <li>客户端：留到下一局开始时清（这时结束画面已经翻篇，留着反而会让下一局的本能/
     *       隐形判定沿用它）。</li>
     * </ul>
     */
    public static void reset(MinecraftServer server) {
        clear();
        sync(server);
    }

    /** 供调试命令打印用（稳定顺序）。 */
    public static List<UUID> sorted() {
        List<UUID> list = new ArrayList<>(TRAITORS.keySet());
        list.sort(UUID::compareTo);
        return list;
    }
}
