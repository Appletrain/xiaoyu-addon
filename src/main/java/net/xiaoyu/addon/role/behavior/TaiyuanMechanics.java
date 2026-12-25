package net.xiaoyu.addon.role.behavior;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import com.habitrain.core.api.EffectOwnershipApi;
import com.habitrain.core.api.MatchRestStateApi;
import com.habitrain.core.api.role.v3.RoleChangeApi;
import com.habitrain.core.api.role.v3.RoleChangeCause;
import com.habitrain.core.api.role.v3.RoleChangeResult;
import com.habitrain.core.api.role.v3.RoleKey;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import io.wifi.starrailexpress.index.TMMItems;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.xiaoyu.addon.XiaoyuAddon;
import org.agmas.noellesroles.init.ModEffects;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.xiaoyu.addon.role.action.AddonSkills;
import net.xiaoyu.addon.role.catalog.TaiyuanRoles;
import net.xiaoyu.addon.role.catalog.YouhunRoles;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
/**
 * 太渊上卿的状态机实现（服务端权威）。
 *
 * <p>状态机见 {@link TaiyuanRoleData}。这里负责**所有副作用**：
 * 相机切换、游戏模式、隐身、粒子、禁言/禁技能/禁武器、真死亡、夺舍。
 *
 * <h2>设计原则</h2>
 * <ul>
 * <li>**只有致死才会真死**：非致死伤害（摔一下、被打退）不影响游魂 —— 由
 *     {@code ServerLivingEntityEvents.ALLOW_DAMAGE} 只拦「会致死」的来源，
 *     其余交给原版；游魂状态本身不额外掉血（进游魂时补满血量）。</li>
 * <li>**游魂算活着**：不调用 {@code killPlayer}，只把玩家置为隐身 + 禁用，
 *     所以胜负判定仍算他活着（用户要求：只剩游魂 = 杀手胜）。</li>
 * <li>**真死亡**：`GameUtils.killPlayer(victim, true, killer, reason)` ——
 *     会留下尸体，符合"官方 mod 的死亡机制"。</li>
 * </ul>
 */
public final class TaiyuanMechanics {

    /** 保护太渊与游魂双边宿主占用表的共享锁，确保抢占与释放原子一致。 */
    static final Object HOST_LOCK = new Object();

    /** 宿主 → 附身的太渊（用于「宿主受击时替抗」的反向查找）。 */
    private static final Map<UUID, UUID> POSSESSED_BY = new ConcurrentHashMap<>();

    /**
     * 正在「真死亡」中的太渊。
     *
     * <p>⚠️ 这是修 2026-10-20 那个死循环用的关键标记：
     * {@link #realDeath} 会调用 {@code GameUtils.killPlayer}，而它**同步**触发
     * {@code AllowPlayerDeathWithKiller}。若此时状态已被清成 {@code NORMAL}，
     * 死亡拦截会把它当成"首次致死"→ 又转游魂 → 25 秒后再真死 → **无限循环**。
     * 所以真死期间先把 UUID 放进这个集合，拦截器看到就**直接放行**。
     */
    private static final java.util.Set<UUID> REAL_DEATH = ConcurrentHashMap.newKeySet();

    /** 上一 tick 是否处于疯魔（用于检测"疯魔结束"的瞬间，给附身挂 10 秒冷却）。 */
    private static final java.util.Set<UUID> PSYCHO_LAST = ConcurrentHashMap.newKeySet();

    /** 正在把"打在本体上的伤害"转发给宿主（防止 hurt 递归）。 */
    private static final ThreadLocal<Boolean> FORWARDING = ThreadLocal.withInitial(() -> Boolean.FALSE);

    /**
     * 附身期间的体型备份（UUID → 附身前的 {@code Attributes.SCALE} base value）。
     *
     * <p>照抄阿蒙（{@code AmonPlayerComponent#shrinkForPossession}）：附身时把
     * SCALE 乘 **0.45**，命中箱随之缩小；退出（脱离 / 转游魂 / 真死 / 自愈）时按备份还原。
     * 用"先备份再乘"而不是直接写死 1.0，是为了不覆盖其它模组给玩家设过的体型。
     */
    private static final Map<UUID, Double> SCALE_BACKUP = new ConcurrentHashMap<>();

    /**
     * 附身维护的「本 tick 已跑过」时间戳。
     *
     * <p>为什么需要：附身维护有**两个**入口 —— 角色 tick（{@code TaiyuanRoles}）和全局兜底
     * （{@link #maintainPossessions}）。旁观者会不会被角色 tick 跳过取决于 Core 的分发实现，
     * 不确定的地方就用兜底再兜一次；两个入口用同一个 level time 去重，能量不会双倍。
     */
    private static final Map<UUID, Long> POSSESS_TICK_STAMP = new ConcurrentHashMap<>();

    /** 角色 tick 上一次执行的时间戳（用来判断 Core 有没有给旁观者分发角色 tick）。 */
    private static final Map<UUID, Long> ROLE_TICK_STAMP = new ConcurrentHashMap<>();

    /**
     * 「这个旁观是我们给的」白名单。
     *
     * <p>为什么必须有：{@code restoreBody()} 会把 SPECTATOR 改回 ADVENTURE ——
     * 对附身退出这是对的，但如果玩家其实是**真死了**（旁观 = 尸体），
     * 任何清理路径误调一次就等于把人复活。所以只还原我们自己切过去的旁观。
     */
    private static final java.util.Set<UUID> SPECTATOR_GRANTED = ConcurrentHashMap.newKeySet();

    /** 被我们禁言过的宿主（用于退出附身后精确摘掉 CHAT_BAN，不影响别人加的）。 */
    private static final java.util.Set<UUID> HOST_CHAT_MUTED = ConcurrentHashMap.newKeySet();

    /**
     * 游魂附身目标的实体缓存（ghost UUID → 实体）。
     *
     * <p>⚠️ 为什么要缓存：{@link #resolveEntity} 在找不到玩家时会**扫描所有维度的全部实体**，
     * 而 {@code tickGhostHold} 原本**每 tick** 都调它 —— 尸体附身持续 30 秒 = 600 次全维度扫描，
     * 大场景下会明显掉帧。现在改为：开始附身时缓存一次，之后每 20 tick 才重新解析一次。
     */
    private static final Map<UUID, net.minecraft.world.entity.Entity> GHOST_TARGET_CACHE =
            new ConcurrentHashMap<>();


    private TaiyuanMechanics() {
    }

    // ================= 附身 =================

    /**
     * 让太渊附身到 host 身上。
     *
     * <p><b>⚠️ 这里**不能**用 {@code SPECTATOR}（鹈鹕那样）</b>，因为：
     * <ul>
     * <li>旁观者按 E **打不开背包** → "附身中点头像切换宿主"直接用不了；</li>
     * <li>{@code SRERole} / 技能链对 {@code isSpectator()} 直接 return →
     *     按 G 主动脱离也失效。</li>
     * </ul>
     * 所以改成**「隐身骑乘」**：
     * 保持 {@code ADVENTURE}，把玩家设为**隐身 + 无碰撞 + 无敌**，
     * 每 tick 把人**钉在宿主身上**（所以动不了），相机用
     * {@code ClientboundSetCameraPacket} 切到宿主（所以看到的是宿主视角）。
     * 这样 E / G / 背包交互全部正常。
     *
     * @return 是否成功
     */
    /** 玩家是否处于太渊合法附身导致的旁观态（区别于真死旁观）。 */
    public static boolean isPossessionSpectator(ServerPlayer player) {
        return player != null && SPECTATOR_GRANTED.contains(player.getUUID());
    }

    public static boolean possess(ServerPlayer player, ServerPlayer host, TaiyuanRoleData data) {
        if (player == null || host == null || player == host || data == null) {
            return false;
        }
        if (data.getState() == TaiyuanRoleData.State.NORMAL) {
            if (!PlayerParticipation.isActive(player) || player.isSpectator()) {
                return false;
            }
        } else if (data.getState() == TaiyuanRoleData.State.POSSESSING) {
            if (player.isSpectator() && !SPECTATOR_GRANTED.contains(player.getUUID())) {
                return false;
            }
        } else {
            return false;
        }
        if (AddonRoundCleanup.roundId(player.serverLevel()) == null
                || !GameUtils.isGameRunning(player.level())
                || MatchRestStateApi.isResting(player)
                || host.level() != player.level()
                || !PlayerParticipation.isActive(host)
                || MatchRestStateApi.isResting(host)) {
            return false;
        }
        // 用户 2026-10-21：**疯魔状态下禁止附身**
        if (isPsycho(player)) {
            player.displayClientMessage(
                    Component.translatable("message.xiaoyu.taiyuan.psycho_no_possess"), true);
            return false;
        }
        // 疯魔结束后还有 **10 秒附身冷却**（用户 2026-10-21）
        if (data.getPossessCooldownTicks() > 0) {
            player.displayClientMessage(Component.translatable(
                    "message.xiaoyu.taiyuan.possess_cd",
                    Math.max(1, (data.getPossessCooldownTicks() + 19) / 20)), true);
            return false;
        }
        // 释放上一个宿主的登记并原子登记新宿主（太渊 / 游魂统一互斥，绝不静默覆盖或抢占）
        synchronized (HOST_LOCK) {
            releasePossessionMap(player, data);
            if (isHostOccupied(host.getUUID(), player.getUUID())) {
                player.displayClientMessage(
                        Component.translatable("message.xiaoyu.taiyuan.host_occupied"), true);
                return false;
            }
            UUID prior = POSSESSED_BY.putIfAbsent(host.getUUID(), player.getUUID());
            if (prior != null && !prior.equals(player.getUUID())) {
                player.displayClientMessage(
                        Component.translatable("message.xiaoyu.taiyuan.host_occupied"), true);
                return false;
            }
        }

        data.setPossessTarget(host.getUUID());
        data.setState(TaiyuanRoleData.State.POSSESSING, 0);
        // 宿主附身期间禁止打字聊天（退出时由 reconcileHostChat 摘掉）
        muteHost(host);

        player.stopRiding();
        player.setShiftKeyDown(false);
        // 与「游魂附身」完全相同的身体处理（隐身 + 无敌 + 无碰撞 + 锁移动 + 相机锁定）
        applyHeldBody(player, host, 20 * 120, false);
        // 伪旁观第二层：缩小体型（阿蒙同款，SCALE × 0.45），命中箱跟着变小，刀枪更难选中本体。
        shrinkForPossession(player);
        if (player.gameMode.getGameModeForPlayer() != net.minecraft.world.level.GameType.SPECTATOR) {
            SPECTATOR_GRANTED.add(player.getUUID());
        }
        player.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
        net.xiaoyu.addon.compat.VoiceGroupCompat.leaveGroup(player);

        // 附身期间仅释放由本系统自身施加过的禁技能/禁物品标记
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.SKILL_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.USED_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
        data.sync();

        // 用户 2026-10-23：**附身成功不发任何提示**（聊天栏/行动栏都不发）
        XiaoyuAddon.LOGGER.info("[太渊上卿] 附身: {} -> {}", player.getName().getString(),
                host.getName().getString());
        return true;
    }

    /**
     * 「附身/游魂附身」共用的身体处理 —— 两种状态**完全一致**，只差游魂那边多一层黑色粒子。
     *
     * <ul>
     * <li>隐身（同时挂 {@code INVISIBILITY} 与自有 {@code HIDDEN} 标记，连杀手同伙也看不见）；</li>
     * <li>无敌 + 无碰撞（不挡人、不被打）；</li>
     * <li>活人宿主：调用方在 tick 里**每 tick 传送到宿主**（钉住，动不了）；</li>
     *     <li>尸体：用 {@code MOVE_BANED} 锁住移动键 + 相机切到尸体。</li>
     * <li>相机锁到目标（活人宿主 / 尸体）。</li>
     * </ul>
     *
     * @param ticks 隐身/锁移动效果的持续时间
     */
    private static void applyHeldBody(ServerPlayer player, net.minecraft.world.entity.Entity target,
            int ticks, boolean lockMovement) {
        AddonRoundCleanup.markBodyFlagsOwned(player);
        AddonRoundCleanup.markCameraOwned(player);
        player.setInvisible(true);
        player.setInvulnerable(true);
        player.noPhysics = true;
        player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY,
                ticks, 0, false, false, false));
        EffectOwnershipApi.claim(player, MobEffects.INVISIBILITY, AddonRoundCleanup.OWNER_TAIYUAN);
        player.addEffect(new MobEffectInstance(net.xiaoyu.addon.XiaoyuEffects.HIDDEN,
                ticks, 0, false, false, false));
        // 用户 2026-10-21：**只有附身尸体时才禁用移动**，附身活人可以自由走动
        if (lockMovement) {
            player.addEffect(new MobEffectInstance(ModEffects.MOVE_BANED,
                    ticks, 0, false, false, false));
            EffectOwnershipApi.claim(player, ModEffects.MOVE_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
        }
        player.connection.send(new ClientboundSetCameraPacket(target));
    }
    /**
     * 校验「当前状态」与「客户端请求动作」是否匹配（严格按状态门禁，防连按误取消刚进入的里世界）。
     *
     * @return 允许执行的动作；状态不匹配或动作无效时返回 {@code null}
     */
    public static net.xiaoyu.addon.network.TaiyuanDetachC2S.Action resolveDetachAction(
            TaiyuanRoleData.State state,
            net.xiaoyu.addon.network.TaiyuanDetachC2S.Action action) {
        if (state == null || action == null) {
            return null;
        }
        return switch (action) {
            case DETACH_TO_REALM -> state == TaiyuanRoleData.State.POSSESSING ? action : null;
            case EXIT_REALM -> state == TaiyuanRoleData.State.REALM ? action : null;
            // AUTO：客户端不确定自己处于哪种状态时只表达「按了键」，由服务端权威状态决定
            case AUTO -> switch (state) {
                case POSSESSING -> net.xiaoyu.addon.network.TaiyuanDetachC2S.Action.DETACH_TO_REALM;
                case REALM -> net.xiaoyu.addon.network.TaiyuanDetachC2S.Action.EXIT_REALM;
                // NORMAL / REALM_LOCK / GHOST 等状态下按键没有意义，忽略
                default -> null;
            };
        };
    }

    /** 服务端权威处理 {@link net.xiaoyu.addon.network.TaiyuanDetachC2S}。 */
    public static boolean handleDetachRequest(ServerPlayer player, TaiyuanRoleData data,
            net.xiaoyu.addon.network.TaiyuanDetachC2S.Action action) {
        if (player == null || data == null) {
            return false;
        }
        net.xiaoyu.addon.network.TaiyuanDetachC2S.Action allowed =
                resolveDetachAction(data.getState(), action);
        if (allowed == null) {
            return false;
        }
        if (allowed == net.xiaoyu.addon.network.TaiyuanDetachC2S.Action.DETACH_TO_REALM) {
            detachToRealm(player, data);
            return true;
        }
        endRealm(player, data);
        return true;
    }

    /** 从附身状态脱离，进入里世界（主动 G / 宿主死亡 / 角色被换都走这里）。 */
    public static void detachToRealm(ServerPlayer player, TaiyuanRoleData data) {
        // 先记住宿主（下面会清空 possessTarget）
        ServerPlayer host = resolvePlayer(player.serverLevel(), data.getPossessTarget());
        releasePossessionMap(player, data);
        data.setPossessTarget(null);

        restoreBody(player);
        // 用户 2026-10-21 定案：**脱离时出现在宿主所在的位置**（与之前版本一致）。
        // 宿主已死也照搬其坐标（尸体就在那儿），这样里世界从宿主处开始。
        if (host != null) {
            player.teleportTo(host.serverLevel(), host.getX(), host.getY(), host.getZ(),
                    host.getYRot(), host.getXRot());
        }
        AddonRoundCleanup.markBodyFlagsOwned(player);
        player.setInvisible(true);

        data.setState(TaiyuanRoleData.State.REALM, TaiyuanRoleData.REALM_TICKS);
        applyRealmBans(player, true);
        // 用户 2026-10-22：进入里世界时给**全体玩家**播放这个音效
        broadcastRealmEnter(player);
        player.displayClientMessage(Component.translatable("message.xiaoyu.taiyuan.realm_start"), true);
        data.sync();
    }

    /**
     * 里世界结束 → **直接恢复正常**。
     *
     * <p>用户 2026-10-20 改定：**里世界结束后可以使用刀枪**（原设计是 25 秒后遗禁用，
     * 现按最新要求取消）。所以这里不再进入 {@code REALM_LOCK}，而是把
     * 隐身 / 技能禁用 / 物品禁用 / 里世界滤镜**一次性全部清掉**。
     *
     * <p>{@code REALM_LOCK} 这个状态本身保留（枚举与 tick 分支仍在），
     * 以后要重新加后遗症时把这里改回 {@code setState(REALM_LOCK, ...)} 即可。
     */
    public static void endRealm(ServerPlayer player, TaiyuanRoleData data) {
        data.setState(TaiyuanRoleData.State.NORMAL, 0);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.SKILL_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.USED_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(
                player, ModEffects.NOSTALGIST_BACKWORLD, AddonRoundCleanup.OWNER_TAIYUAN);
        clearRealmLook(player);                    // 去掉隐身
        // 用户 2026-10-21：**里世界结束后附身冷却 30 秒**
        data.setPossessCooldownTicks(Math.max(data.getPossessCooldownTicks(), 15 * 20));
        data.setSkillCooldownTicks(0);
        player.displayClientMessage(Component.translatable("message.xiaoyu.taiyuan.realm_end"), true);
        player.displayClientMessage(
                Component.translatable("message.xiaoyu.taiyuan.possess_cd_realm"), true);
        data.sync();
    }

    /** 解除附身时的「隐身骑乘」附加状态（无敌 / 无碰撞 / 禁物品 / 相机 / 体型）。 */
    private static void restoreBody(ServerPlayer player) {
        AddonRoundCleanup.releaseOwnedBodyFlags(player);
        // 体型还原（阿蒙同款）：附身时缩到 45%，这里按备份还原，不动别的模组设过的值
        restorePossessionScale(player);
        // 只还原「我们自己切过去的」旁观；真死亡留下的 SPECTATOR 不能碰（否则等于复活）
        if (player.gameMode.getGameModeForPlayer() == net.minecraft.world.level.GameType.SPECTATOR
                && SPECTATOR_GRANTED.remove(player.getUUID())) {
            player.setGameMode(net.minecraft.world.level.GameType.ADVENTURE);
        } else {
            SPECTATOR_GRANTED.remove(player.getUUID());
        }
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.USED_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.MOVE_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(
                player, ModEffects.NOSTALGIST_BACKWORLD, AddonRoundCleanup.OWNER_TAIYUAN);
        AddonRoundCleanup.releaseOwnedCamera(player);
    }

    /** 附身时缩小体型（阿蒙同款）：只乘一次 0.45，先备份原值。 */
    private static void shrinkForPossession(ServerPlayer player) {
        if (player == null) {
            return;
        }
        var scale = player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.SCALE);
        if (scale == null) {
            return;
        }
        if (SCALE_BACKUP.containsKey(player.getUUID())) {
            return;   // 已经缩过了，别叠加
        }
        double original = scale.getBaseValue();
        SCALE_BACKUP.put(player.getUUID(), original);
        scale.setBaseValue(original * 0.45D);
        XiaoyuAddon.LOGGER.debug("[太渊上卿] 附身缩小体型: {} ({} -> {})",
                player.getName().getString(), original, original * 0.45D);
    }

    /** 还原附身前的体型；没有备份就什么都不做（不碰别的模组设过的值）。 */
    private static void restorePossessionScale(ServerPlayer player) {
        if (player == null) {
            return;
        }
        Double original = SCALE_BACKUP.remove(player.getUUID());
        if (original == null) {
            return;
        }
        var scale = player.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.SCALE);
        if (scale != null) {
            scale.setBaseValue(original);
        }
    }

    /**
     * 被附身期间**禁止打字聊天**（用户 2026-10-24）。
     *
     * <p>玩家被附身后本体是"空壳"，如果还能在公屏说话就等于告诉所有人"我在被附身/被操控"，
     * 而且可以喊人帮忙。所以只要处于「太渊附身」或「游魂附身」的宿主，就挂上官方
     * {@code CHAT_BAN} 效果（鹈鹕吞人用的是同一个），解除附身后立刻摘掉。
     */
    public static void muteHost(ServerPlayer host) {
        if (host == null) {
            return;
        }
        HOST_CHAT_MUTED.add(host.getUUID());
        host.addEffect(new MobEffectInstance(ModEffects.CHAT_BAN,
                Integer.MAX_VALUE, 0, false, false, false));
        EffectOwnershipApi.claim(host, ModEffects.CHAT_BAN, AddonRoundCleanup.OWNER_TAIYUAN);
    }

    /** 立刻解除由太渊/游魂施加在宿主身上的禁言，不误伤其他系统（如鹈鹕）的禁言效果。 */
    public static void releaseHostMute(ServerPlayer host) {
        if (host == null) {
            return;
        }
        HOST_CHAT_MUTED.remove(host.getUUID());
        EffectOwnershipApi.releaseAndRemoveIfOwned(host, ModEffects.CHAT_BAN, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(host, ModEffects.CHAT_BAN, AddonRoundCleanup.OWNER_YOUHUN);
    }

    /**
     * 每 tick 校准「宿主禁言」：该禁的补上，已经不该禁的摘掉。
     */
    public static void reconcileHostChat(net.minecraft.server.MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            boolean shouldMute = POSSESSED_BY.containsKey(player.getUUID())
                    || YouhunMechanics.isHeldHost(player);
            if (shouldMute) {
                if (!player.hasEffect(ModEffects.CHAT_BAN)
                        || !EffectOwnershipApi.isClaimedBy(
                                player.getUUID(), ModEffects.CHAT_BAN, AddonRoundCleanup.OWNER_TAIYUAN)) {
                    muteHost(player);
                }
            } else if (HOST_CHAT_MUTED.remove(player.getUUID())) {
                EffectOwnershipApi.releaseAndRemoveIfOwned(
                        player, ModEffects.CHAT_BAN, AddonRoundCleanup.OWNER_TAIYUAN);
            }
        }
    }

    public static void maintainPossessions(net.minecraft.server.MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!isPossessingBody(player)) {
                continue;
            }
            TaiyuanRoleData data = TaiyuanRoles.data(player);
            if (data == null) {
                continue;
            }
            long now = player.serverLevel().getGameTime();
            Long roleTick = ROLE_TICK_STAMP.get(player.getUUID());
            if (roleTick == null || roleTick != now) {
                // Core 没给旁观者分发角色 tick：冷却（切换 CD / 附身 CD）得我们自己推进，
                // 否则附身中永远切不了宿主、脱离后附身 CD 也永远不结束。
                boolean changed = data.tick();
                if (changed && now % 10 == 0) {
                    data.sync();
                }
            }
            // 兜底：附身期间每 2 秒确认一次"没被别的逻辑拉回语音组"
            if (now % 40 == 0) {
                net.xiaoyu.addon.compat.VoiceGroupCompat.leaveGroup(player);
            }
            tickPossessing(player, data, player.serverLevel(), now);
        }
    }

    /**
     * 对局结束 / 回大厅的兜底清理（由 {@link AddonRoundCleanup} 每 tick 调用）。
     *
     * <p>为什么需要：附身状态下的还原全部挂在「角色 tick」和「死亡/脱离路径」上，
     * 但对局突然结束（或回大厅）时角色 tick 不再进来、死亡路径也不会走 ——
     * 于是隐身、无敌、无碰撞、相机锁定、以及**缩小的体型（SCALE×0.45）**会残留到下一局。
     * 体型尤其隐蔽：属性写在玩家身上，下一局开局就是 0.45 倍大小。
     *
     * <p>2026-10-24 重写：旧版用 {@code isTaiyuan(game, player)} 当门槛，
     * 而结算那一刻职业已经被 Core 清掉 → 整段直接 continue，什么都没清。
     * 现在改成「**只按玩家身上有没有残留来判断**」，并且把静态表一起清空。
     */
    public static void cleanupForRoundEnd(net.minecraft.server.MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            TaiyuanRoleData data = TaiyuanRoles.data(player);
            boolean dirty = hasRoundLeftovers(player)
                    || SPECTATOR_GRANTED.contains(player.getUUID())
                    || SCALE_BACKUP.containsKey(player.getUUID())
                    // RoleData 还停在非 NORMAL 也算脏：他可能刚被判死转旁观，身上已经没有效果，
                    // 但相机还被挂在别人身上 / 状态机没复位。
                    || (data != null && data.getState() != TaiyuanRoleData.State.NORMAL);

            // ① 角色数据（太渊）：哪怕角色已经被清掉，只要 RoleData 还在就复位。
            //    注意**不能**用 `isTaiyuan(game, player)` 当门槛 —— 对局结束那一刻职业已经
            //    被 Core 清掉了，旧的写法 `if (!taiyuan) continue;` 会让 POSSESSING 状态
            //    永远留在 NBT 里，下一局一进来就是"附身中"。
            if (data != null) {
                releasePossessionMap(player, data);
                boolean touched = data.getPossessTarget() != null;
                data.setPossessTarget(null);
                if (data.getState() != TaiyuanRoleData.State.NORMAL) {
                    data.setState(TaiyuanRoleData.State.NORMAL, 0);
                    touched = true;
                    dirty = true;
                }
                if (touched) {
                    data.sync();
                }
            }

            if (!dirty) {
                continue;
            }
            // ② 体态 / 相机 / 无碰撞 / 缩小体型 —— 统一按所有权还原
            restoreBody(player);
            restorePossessionScale(player);
            // ③ 本模组挂过的所有效果按 EffectOwnershipApi 所有权一次摘干净
            clearRoundEffects(player);
            // ④ 游魂的 HOLD / WRAITH 残留
            YouhunMechanics.clear(player);
            XiaoyuAddon.LOGGER.info("[太渊上卿] 对局结束兜底清理: {}", player.getName().getString());
        }
        // ⑤ 静态表全清
        POSSESSED_BY.clear();
        HOST_CHAT_MUTED.clear();
        POSSESS_TICK_STAMP.clear();
        ROLE_TICK_STAMP.clear();
        GHOST_TARGET_CACHE.clear();
        REAL_DEATH.clear();
        PSYCHO_LAST.clear();
        SPECTATOR_GRANTED.clear();
        SCALE_BACKUP.clear();
        YouhunMechanics.clearRoundState();
    }

    /** 对局结束与停服的统一清场入口。 */
    public static void clearAll(MinecraftServer server) {
        cleanupForRoundEnd(server);
        if (server == null) {
            POSSESSED_BY.clear();
            HOST_CHAT_MUTED.clear();
            POSSESS_TICK_STAMP.clear();
            ROLE_TICK_STAMP.clear();
            GHOST_TARGET_CACHE.clear();
            REAL_DEATH.clear();
            PSYCHO_LAST.clear();
            SPECTATOR_GRANTED.clear();
            SCALE_BACKUP.clear();
        }
    }

    /**
     * 这个玩家身上还有没有「本模组留下的对局内状态」。
     *
     * <p>只用来决定要不要跑清理，宁可多判一点（清一次是幂等的），也不要漏。
     */
    private static boolean hasRoundLeftovers(ServerPlayer player) {
        UUID id = player.getUUID();
        if (player.hasEffect(net.xiaoyu.addon.XiaoyuEffects.HIDDEN)
                || player.hasEffect(net.xiaoyu.addon.XiaoyuEffects.WRAITH)
                || player.hasEffect(net.xiaoyu.addon.XiaoyuEffects.HELD)
                || EffectOwnershipApi.isClaimedBy(id, ModEffects.MOVE_BANED, AddonRoundCleanup.OWNER_TAIYUAN)
                || EffectOwnershipApi.isClaimedBy(id, ModEffects.NOSTALGIST_BACKWORLD, AddonRoundCleanup.OWNER_TAIYUAN)
                || HOST_CHAT_MUTED.contains(id)
                || POSSESSED_BY.containsValue(id)
                || POSSESSED_BY.containsKey(id)) {
            return true;
        }
        return YouhunMechanics.hasRoundState(player);
    }

    /**
     * 摘掉本模组在对局内挂过的**全部**效果。
     *
     * <p>为什么要一次性列全：这些效果单独清很容易漏（尤其 CHAT_BAN / MOVE_BANED 是源 Mod 注册的，
     * 不摘会跟着玩家进下一局 —— 表现为"我能动但视角还是尸体""进大厅还不能说话"）。
     */
    private static void clearRoundEffects(ServerPlayer player) {
        player.removeEffect(net.xiaoyu.addon.XiaoyuEffects.HIDDEN);
        player.removeEffect(net.xiaoyu.addon.XiaoyuEffects.WRAITH);
        player.removeEffect(net.xiaoyu.addon.XiaoyuEffects.HELD);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.MOVE_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.CHAT_BAN, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.SKILL_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.USED_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(
                player, ModEffects.NOSTALGIST_BACKWORLD, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, MobEffects.INVISIBILITY, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, MobEffects.MOVEMENT_SPEED, AddonRoundCleanup.OWNER_TAIYUAN);
    }

    public static void cleanupAfterDeath(ServerPlayer player) {
        if (player == null) {
            return;
        }
        TaiyuanRoleData data = TaiyuanRoles.data(player);
        if (data != null) {
            releasePossessionMap(player, data);
            data.setPossessTarget(null);
            data.getMarks().clear();
            data.setState(TaiyuanRoleData.State.NORMAL, 0);
            data.sync();
        } else {
            UUID self = player.getUUID();
            POSSESSED_BY.entrySet().removeIf(e -> self.equals(e.getValue()));
        }
        restorePossessionScale(player);
        // 人已经死了：白名单要摘掉，避免后续任何清理路径把旁观还原成 ADVENTURE（= 复活）
        SPECTATOR_GRANTED.remove(player.getUUID());
        AddonRoundCleanup.releaseOwnedBodyFlags(player);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, MobEffects.INVISIBILITY, AddonRoundCleanup.OWNER_TAIYUAN);
        player.removeEffect(net.xiaoyu.addon.XiaoyuEffects.HIDDEN);
        AddonRoundCleanup.releaseOwnedCamera(player);
        XiaoyuAddon.LOGGER.info("[太渊上卿] 阵亡后清理附身残留: {}",
                player.getName().getString());
    }

    /** 里世界 / 后遗结束，恢复正常。 */
    public static void endRealmLock(ServerPlayer player, TaiyuanRoleData data) {
        data.setState(TaiyuanRoleData.State.NORMAL, 0);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.SKILL_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.USED_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(
                player, ModEffects.NOSTALGIST_BACKWORLD, AddonRoundCleanup.OWNER_TAIYUAN);
        clearRealmLook(player);
        player.displayClientMessage(Component.translatable("message.xiaoyu.taiyuan.realm_end"), true);
        data.sync();
    }

    /**
     * 里世界 / 后遗的限制（照抄源 Mod「归途旅人」的做法）。
     *
     * <h2>关键：`USED_BANED` + `NOSTALGIST_BACKWORLD` 的组合</h2>
     * 源 Mod 的 {@code MobEffectKeyMixin}（客户端 {@code KeyMapping} 注入）里：
     * <pre>
     * if (player.hasEffect(USED_BANED) &amp;&amp; this.same(options.keyUse)) {
     *     if (player.hasEffect(NOSTALGIST_BACKWORLD) &amp;&amp; isLookingAtBlock(instance)) {
     *         return false;      // ← 放行：准星对着方块 ⇒ 开门 / 开箱
     *     }
     *     return true;           // 其余情况：连"对方块使用"一起压制
     * }
     * </pre>
     * 所以**同时挂这两个效果** = 禁掉攻击/丢弃/使用道具，但**保留开门**。
     * 这正是 {@code ReturnTravelerPlayerComponent:586-592}（归途旅人的里世界）的写法。
     *
     * <p>附带效果（也是里世界该有的）：
     * <ul>
     * <li>{@code NOSTALGIST_BACKWORLD} 让 {@code InvisbleHandItem:42} 返回空 ⇒ **隐藏手持物品**；</li>
     * <li>{@code TimeStopShader:311} 用它驱动 **灰白滤镜** ⇒ 里世界的视觉。</li>
     * </ul>
     *
     * <p>⚠️ 后遗（{@code inRealm=false}）**不能**挂 {@code USED_BANED}：那样烟雾弹也用不了，
     * 而用户要求后遗期间"烟雾弹可正常使用"。后遗的物品拦截走服务端
     * {@code UseItemCallback}（烟雾弹豁免）。
     */
    private static void applyRealmBans(ServerPlayer player) {
        applyRealmBans(player, true);
    }

    /**
     * @param inRealm {@code true} = 里世界本体；{@code false} = 里世界后遗（后遗允许用烟雾弹，
     *                所以**不能**加 {@code USED_BANED}，改由服务端 UseItemCallback 拦）
     */
    private static void applyRealmBans(ServerPlayer player, boolean inRealm) {
        int ticks = Integer.MAX_VALUE;
        AddonRoundCleanup.markBodyFlagsOwned(player);
        player.addEffect(new MobEffectInstance(ModEffects.SKILL_BANED, ticks, 0, false, false, false));
        EffectOwnershipApi.claim(player, ModEffects.SKILL_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
        if (inRealm) {
            player.addEffect(new MobEffectInstance(ModEffects.USED_BANED,
                    ticks, 0, false, false, false));
            EffectOwnershipApi.claim(player, ModEffects.USED_BANED, AddonRoundCleanup.OWNER_TAIYUAN);
            player.addEffect(new MobEffectInstance(ModEffects.NOSTALGIST_BACKWORLD,
                    ticks, 0, false, false, false));
            EffectOwnershipApi.claim(player, ModEffects.NOSTALGIST_BACKWORLD, AddonRoundCleanup.OWNER_TAIYUAN);
        }
        // 用户 2026-10-24：里世界给**速度 III**（amplifier=2），15 秒内跑得动
        player.addEffect(new MobEffectInstance(MobEffects.MOVEMENT_SPEED, ticks, 2, false, false, false));
        EffectOwnershipApi.claim(player, MobEffects.MOVEMENT_SPEED, AddonRoundCleanup.OWNER_TAIYUAN);
        player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY, ticks, 0, false, false, false));
        EffectOwnershipApi.claim(player, MobEffects.INVISIBILITY, AddonRoundCleanup.OWNER_TAIYUAN);
        // 里世界同样绝对隐匿（含对杀手同伙）
        player.addEffect(new MobEffectInstance(net.xiaoyu.addon.XiaoyuEffects.HIDDEN,
                ticks, 0, false, false, false));
    }

    private static void clearRealmLook(ServerPlayer player) {
        AddonRoundCleanup.releaseOwnedBodyFlags(player);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, MobEffects.MOVEMENT_SPEED, AddonRoundCleanup.OWNER_TAIYUAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, MobEffects.INVISIBILITY, AddonRoundCleanup.OWNER_TAIYUAN);
        player.removeEffect(net.xiaoyu.addon.XiaoyuEffects.HIDDEN);
    }

    private static void releasePossessionMap(ServerPlayer player, TaiyuanRoleData data) {
        synchronized (HOST_LOCK) {
            UUID host = data == null ? null : data.getPossessTarget();
            if (host != null) {
                if (player != null) {
                    POSSESSED_BY.remove(host, player.getUUID());
                } else {
                    POSSESSED_BY.remove(host);
                }
                if (player != null && player.getServer() != null) {
                    ServerPlayer hostPlayer = player.getServer().getPlayerList().getPlayer(host);
                    if (hostPlayer != null && !isPossessed(hostPlayer) && !YouhunMechanics.isHeldHost(hostPlayer)) {
                        releaseHostMute(hostPlayer);
                    }
                }
            }
            if (player != null) {
                UUID self = player.getUUID();
                POSSESSED_BY.entrySet().removeIf(e -> {
                    if (!self.equals(e.getValue())) {
                        return false;
                    }
                    if (player.getServer() != null) {
                        ServerPlayer hp = player.getServer().getPlayerList().getPlayer(e.getKey());
                        if (hp != null && !YouhunMechanics.isHeldHost(hp)) {
                            releaseHostMute(hp);
                        }
                    }
                    return true;
                });
            }
        }
    }

    /** 某个玩家当前被谁附身（没有则返回 null）。 */
    public static UUID possessorOf(ServerPlayer host) {
        return host == null ? null : POSSESSED_BY.get(host.getUUID());
    }

    public static boolean isPossessed(ServerPlayer host) {
        return possessorOf(host) != null;
    }

    /** 统一查询活人宿主当前正被谁（太渊或游魂）占用；未被占用返回 {@code null}。 */
    public static UUID occupierOfHost(UUID hostId) {
        if (hostId == null) {
            return null;
        }
        synchronized (HOST_LOCK) {
            UUID taiyuan = POSSESSED_BY.get(hostId);
            if (taiyuan != null) {
                return taiyuan;
            }
            return YouhunMechanics.holderOf(hostId);
        }
    }

    /** 检查宿主是否已被除 {@code requesterId} 以外的其他附身者占用。 */
    public static boolean isHostOccupied(UUID hostId, UUID requesterId) {
        synchronized (HOST_LOCK) {
            UUID current = occupierOfHost(hostId);
            return current != null && !current.equals(requesterId);
        }
    }

    static boolean tryClaimHost(UUID hostId, UUID possessorId) {
        if (hostId == null || possessorId == null || hostId.equals(possessorId)) {
            return false;
        }
        synchronized (HOST_LOCK) {
            if (isHostOccupied(hostId, possessorId)) {
                return false;
            }
            POSSESSED_BY.put(hostId, possessorId);
            return true;
        }
    }

    static boolean releaseHost(UUID hostId, UUID possessorId) {
        if (hostId == null || possessorId == null) {
            return false;
        }
        synchronized (HOST_LOCK) {
            return POSSESSED_BY.remove(hostId, possessorId);
        }
    }

    static void clearHostTrackingForTest() {
        synchronized (HOST_LOCK) {
            POSSESSED_BY.clear();
            YouhunMechanics.clearRoundState();
        }
    }

    /** 宿主断线或玩家离线前强制解除太渊侧双边占用与附身态。 */
    public static void onPlayerDisconnect(ServerPlayer player) {
        if (player == null) {
            return;
        }
        TaiyuanRoleData data = TaiyuanRoles.data(player);
        if (data != null && (data.getState() != TaiyuanRoleData.State.NORMAL
                || data.getPossessTarget() != null || data.getGhostHost() != null)) {
            UUID priorHost = data.getPossessTarget();
            cleanup(player, data);
            data.setState(TaiyuanRoleData.State.NORMAL, 0);
            data.sync();
            if (priorHost != null && player.getServer() != null) {
                ServerPlayer host = player.getServer().getPlayerList().getPlayer(priorHost);
                if (host != null && !YouhunMechanics.isHeldHost(host)) {
                    releaseHostMute(host);
                }
            }
        } else {
            UUID self = player.getUUID();
            synchronized (HOST_LOCK) {
                POSSESSED_BY.entrySet().removeIf(e -> self.equals(e.getValue()));
            }
        }
        UUID possessorId;
        synchronized (HOST_LOCK) {
            possessorId = POSSESSED_BY.remove(player.getUUID());
        }
        releaseHostMute(player);
        if (possessorId != null && player.getServer() != null) {
            ServerPlayer possessor = player.getServer().getPlayerList().getPlayer(possessorId);
            if (possessor != null) {
                TaiyuanRoleData tData = TaiyuanRoles.data(possessor);
                if (tData != null && tData.getState() == TaiyuanRoleData.State.POSSESSING) {
                    detachToRealm(possessor, tData);
                }
            }
        }
    }

    /** 宿主死亡（含 forceKillPlayer/环境死）时的幂等解绑，避免死后保留映射或禁言。 */
    public static void onHostDeath(ServerPlayer host) {
        if (host == null) {
            return;
        }
        UUID possessorId;
        synchronized (HOST_LOCK) {
            possessorId = POSSESSED_BY.remove(host.getUUID());
        }
        releaseHostMute(host);
        if (possessorId == null || host.getServer() == null) {
            return;
        }
        ServerPlayer possessor = host.getServer().getPlayerList().getPlayer(possessorId);
        if (possessor != null) {
            TaiyuanRoleData tData = TaiyuanRoles.data(possessor);
            if (tData != null && tData.getState() == TaiyuanRoleData.State.POSSESSING
                    && host.getUUID().equals(tData.getPossessTarget())) {
                detachToRealm(possessor, tData);
            }
        }
    }

    // ================= 游魂 =================

    /**
     * 进入游魂。
     *
     * <p>⚠️ 2026-10-21 用户定案：游魂已经是一个**独立角色**（{@code xiaoyu:youhun}），
     * 所以这里不再维护「GHOST 状态」，而是把职业**切换成游魂**，
     * 后续的 25 秒计时 / 附身 / 夺舍全部由 {@link YouhunMechanics} 负责。
     */
    public static boolean enterGhost(ServerPlayer player, TaiyuanRoleData data) {
        return enterGhost(player, data, null);
    }

    /** @param source 造成这次致死/替抗的攻击者（游魂 25 秒到期时按巫毒算击杀） */
    public static boolean enterGhost(ServerPlayer player, TaiyuanRoleData data, ServerPlayer source) {
        if (player == null || data == null) {
            return false;
        }
        releasePossessionMap(player, data);
        data.setPossessTarget(null);
        data.setState(TaiyuanRoleData.State.NORMAL, 0);
        restoreBody(player);
        player.setHealth(player.getMaxHealth());
        // 切成游魂角色（内部会自己挂隐身/禁言/禁技能并起 25 秒计时）
        if (!YouhunMechanics.becomeWraith(player, source)) {
            return false;
        }
        data.sync();
        return true;
    }

    /** 游魂 25 秒到期 → 真死亡（留尸）。 */
    public static void ghostTimeout(ServerPlayer player, TaiyuanRoleData data) {
        realDeath(player, data, null, "ghost_timeout");
    }

    /** 真死亡：走官方死亡机制，**留尸体**。 */
    public static void realDeath(ServerPlayer player, TaiyuanRoleData data, ServerPlayer killer,
            String why) {

        cleanup(player, data);
        data.setState(TaiyuanRoleData.State.NORMAL, 0);
        data.sync();
        XiaoyuAddon.LOGGER.info("[太渊上卿] 真死亡: {} ({})", player.getName().getString(), why);
        // ⚠️ 必须先打标记再 killPlayer：killPlayer 会**同步**触发死亡事件，
        //    否则拦截器会把这次真死又当成"首次致死"而再转游魂（死循环）。
        UUID id = player.getUUID();
        REAL_DEATH.add(id);
        try {
            GameUtils.killPlayer(player, true, killer, GameConstants.DeathReasons.VOODOO);
        } finally {
            REAL_DEATH.remove(id);
        }
    }


    /** 该玩家是否正在「真死亡」流程中（死亡拦截器据此放行，不再转游魂）。 */
    public static boolean isReallyDying(ServerPlayer player) {
        return player != null && REAL_DEATH.contains(player.getUUID());
    }

    private static void cleanup(ServerPlayer player, TaiyuanRoleData data) {
        GHOST_TARGET_CACHE.remove(player.getUUID());
        restoreBody(player);
        releasePossessionMap(player, data);
        data.setPossessTarget(null);
        data.setGhostHost(null, false);
        clearRoundEffects(player);
        AddonRoundCleanup.releaseOwnedBodyFlags(player);
        AddonRoundCleanup.releaseOwnedCamera(player);
    }

    // ================= 游魂附身 =================

    /** 游魂右键活人/尸体 → 附身 30 秒。 */
    public static boolean startGhostHold(ServerPlayer player, TaiyuanRoleData data,
            net.minecraft.world.entity.Entity target) {
        if (target == null) {
            return false;
        }
        boolean corpse = target instanceof io.wifi.starrailexpress.content.entity.PlayerBodyEntity;
        if (!corpse && !(target instanceof Player)) {
            return false;
        }
        if (target instanceof Player p && p.getUUID().equals(player.getUUID())) {
            return false;   // 不能附身自己
        }
        data.setGhostHost(target.getUUID(), corpse);
        data.setState(TaiyuanRoleData.State.GHOST_HOLD, TaiyuanRoleData.GHOST_HOLD_TICKS);
        GHOST_TARGET_CACHE.put(player.getUUID(), target);   // 缓存，避免每 tick 全维度扫描


        // 与「附身」完全相同的身体处理 —— 唯一的区别是下面还会给宿主/尸体画黑色粒子
        applyHeldBody(player, target, TaiyuanRoleData.GHOST_HOLD_TICKS + 20, corpse);
        data.sync();

        if (corpse) {
            // ★ 2026-10-20 用户定案：**附身尸体时相机切到尸体实体上**（从尸体视角看）
            //   与活人宿主不同 —— 活人附身是"隐身骑乘"、相机在宿主身上；
            //   尸体不是活人，直接把相机挂到尸体实体即可。
            //   退出时由 {@link #restoreBody} 统一切回自己，不会漏。
            try {
                player.connection.send(new ClientboundSetCameraPacket(target));
            } catch (Throwable t) {
                XiaoyuAddon.LOGGER.warn("[太渊上卿] 切换尸体视角失败（回退到自身视角）: {}",
                        t.toString());
                player.connection.send(new ClientboundSetCameraPacket(player));
            }
            broadcast(player, Component.translatable("message.xiaoyu.taiyuan.corpse_held"));
        } else {
            player.displayClientMessage(Component.translatable("message.xiaoyu.taiyuan.hold_start",
                    target.getName()), true);
        }
        XiaoyuAddon.LOGGER.info("[太渊上卿] 游魂附身: {} -> {} (corpse={})",
                player.getName().getString(), target.getName().getString(), corpse);
        return true;
    }

    /**
     * 游魂附身 30 秒成功 → 夺舍。
     *
     * <p>用户 2026-10-20 确认：夺舍成功后要**继承宿主皮肤**（切皮者同款）。
     * <ul>
     * <li>活人宿主 → 用 {@code host.getUUID()}；</li>
     * <li>尸体宿主 → 用 {@code PlayerBodyEntity.getPlayerUuid()}
     *     （**必须在 discard 之前取**，否则尸体没了就拿不到原主 UUID）。</li>
     * </ul>
     * 皮肤同步走源 Mod 的 {@code SkinSplitPersonalityComponent}
     * （{@code SEModifiers:439-441} 就是这样用的：set + sync）。
     */
    public static void usurp(ServerPlayer player, TaiyuanRoleData data) {
        net.minecraft.world.entity.Entity target = resolveEntity(player, data.getGhostHost());
        boolean corpse = data.isGhostHostCorpse();


        // ★ 先把「要继承谁的皮肤 / 谁的名字」定下来 —— 后面要把宿主杀掉/把尸体删掉
        UUID skinFrom = null;
        String hostName = null;
        if (corpse) {
            if (target instanceof io.wifi.starrailexpress.content.entity.PlayerBodyEntity body) {
                skinFrom = body.getPlayerUuid();
                hostName = displayNameOf(player, skinFrom);
            }
        } else if (target instanceof ServerPlayer host) {
            skinFrom = host.getUUID();
            hostName = host.getName().getString();
        }

        // 先通过 Core RoleChangeApi 切换为原版杀手；失败时绝不半途清宿主/实体或发刀
        RoleChangeResult roleResult;
        try {
            roleResult = RoleChangeApi.instance().transform(
                    player,
                    RoleKey.of(io.wifi.starrailexpress.api.TMMRoles.KILLER.identifier()),
                    RoleChangeCause.CONVERSION);
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.error("[太渊上卿] 切换为普通杀手异常: {}", t.toString());
            return;
        }
        if (roleResult == null || !roleResult.success()) {
            XiaoyuAddon.LOGGER.error("[太渊上卿] 切换为普通杀手失败: {}",
                    roleResult == null ? "null" : roleResult.message());
            return;
        }

        cleanup(player, data);
        data.setState(TaiyuanRoleData.State.NORMAL, 0);
        // 继承皮肤（切皮者同款：setSkinToAppearAs + sync）
        if (skinFrom != null) {
            SkinBorrow.apply(player, skinFrom);
        } else {
            XiaoyuAddon.LOGGER.warn("[太渊上卿] 夺舍成功但找不到宿主实体，无法继承皮肤");
        }
        // 继承名字：源 Mod 关掉了原版名牌，名字只在准星 HUD 里显示 —— 改名的唯一入口
        // 就是 OnRenderRoleName.RENDER_PLAYER_NAME（变形者同款）。这里推假名给全场。
        if (hostName != null) {
            DisguiseNames.apply(player, hostName);
        } else {
            XiaoyuAddon.LOGGER.warn("[太渊上卿] 夺舍成功但拿不到宿主名字，未改名");
        }
        // 一把刀 + 金币清零 + 商店回默认（SRE 5.x 已在 RoleInitialItems 自动发 1 把刀，仅无刀时兜底补发避免双刀）
        if (!io.wifi.starrailexpress.util.SREItemUtils.hasItem(player, TMMItems.KNIFE)) {
            player.getInventory().add(new net.minecraft.world.item.ItemStack(TMMItems.KNIFE));
        }
        SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(player);
        shop.balance = 0;
        shop.sync();

        if (target != null) {
            if (corpse) {
                target.discard();   // 清除被附身的尸体
            } else if (target instanceof ServerPlayer host) {
                GameUtils.killPlayer(host, true, player, GameConstants.DeathReasons.VOODOO);
            }
        }
        data.sync();
        player.displayClientMessage(Component.translatable("message.xiaoyu.taiyuan.usurp_done"), true);
        // 不公告（同 YouhunMechanics.usurp：夺舍要静默）
        XiaoyuAddon.LOGGER.info("[太渊上卿] 夺舍成功: {} (corpse={}, skinFrom={})",
                player.getName().getString(), corpse, skinFrom);
    }

    // ================= 每 tick =================

    public static void tick(ServerPlayer player, TaiyuanRoleData data) {
        // 疯魔结束的瞬间 → 附身冷却 10 秒
        boolean psychoNow = isPsycho(player);
        if (psychoNow) {
            PSYCHO_LAST.add(player.getUUID());
        } else if (PSYCHO_LAST.remove(player.getUUID())) {
            data.setPossessCooldownTicks(10 * 20);
            data.sync();
            player.displayClientMessage(
                    Component.translatable("message.xiaoyu.taiyuan.possess_cd_start"), true);
        }
        ServerLevel level = player.serverLevel();
        long time = level.getGameTime();
        // 记一笔"角色 tick 在这个 tick 跑过"，全局兜底据此决定要不要补 tick
        ROLE_TICK_STAMP.put(player.getUUID(), time);
        boolean changed = data.tick();

        // 安全兜底：任何"非附身"状态都不该保持缩小体型（掉线重连 / 异常残留都能被这里收拾）
        if (data.getState() != TaiyuanRoleData.State.POSSESSING) {
            restorePossessionScale(player);
        }

        switch (data.getState()) {
            case POSSESSING -> tickPossessing(player, data, level, time);
            // ⚠️ 2026-10-21：游魂已经是**独立角色**，太渊不可能再处于 GHOST/GHOST_HOLD。
            //    这里保留分支只为**自愈**旧存档/异常残留，直接归位到 NORMAL。
            case GHOST, GHOST_HOLD -> {
                data.setState(TaiyuanRoleData.State.NORMAL, 0);
                restoreBody(player);
                player.setInvisible(false);
                player.removeEffect(net.xiaoyu.addon.XiaoyuEffects.HIDDEN);
                data.sync();
            }
            case REALM -> {
                if (data.getStateTicks() <= 0) {
                    endRealm(player, data);
                    return;
                }
                // 2026-10-24 用户要求：里世界拖尾粒子太显眼，已删除（不再调用）
            }
            case REALM_LOCK -> {
                if (data.getStateTicks() <= 0) {
                    endRealmLock(player, data);
                    return;
                }
            }
            default -> {
                // NORMAL
            }
        }

        if (changed && time % 10 == 0) {
            data.sync();
        }
    }

    private static void tickPossessing(ServerPlayer player, TaiyuanRoleData data, ServerLevel level,
            long time) {
        // 同一 tick 只跑一次（角色 tick 与全局兜底可能都会调进来）
        Long stamp = POSSESS_TICK_STAMP.get(player.getUUID());
        if (stamp != null && stamp == time) {
            return;
        }
        POSSESS_TICK_STAMP.put(player.getUUID(), time);

        ServerPlayer host = resolvePlayer(level, data.getPossessTarget());
        if (host == null || !PlayerParticipation.isActive(host)) {
            detachToRealm(player, data);
            return;
        }
        // 用户 2026-10-21 定案：**附身活人 = 每 tick 传送钉在宿主身上**（不用 MOVE_BANED）。
        // 保留自己的朝向，所以视角方向仍由鼠标控制。
        player.teleportTo(host.serverLevel(), host.getX(), host.getY(), host.getZ(),
                player.getYRot(), player.getXRot());
        // 每秒从「平民/警长」宿主身上夺取 1 点能量（疯魔期间不给：见 onKill 的同一条规则）
        if (time % 20 == 0 && isInnocentHost(host) && !isPsycho(player)) {
            data.addEnergy(TaiyuanRoleData.ENERGY_PER_SECOND);
            data.sync();
        }
        // 保持相机 + 续隐身效果（切维度/重连/被别的逻辑清掉后要能恢复）
        if (time % 40 == 0) {
            AddonRoundCleanup.markCameraOwned(player);
            AddonRoundCleanup.markBodyFlagsOwned(player);
            player.connection.send(new ClientboundSetCameraPacket(host));
            MobEffectInstance invis = player.getEffect(MobEffects.INVISIBILITY);
            if (invis == null || (!invis.isInfiniteDuration() && invis.getDuration() < 40)) {
                player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY,
                        20 * 20, 0, false, false, false));
                EffectOwnershipApi.claim(player, MobEffects.INVISIBILITY, AddonRoundCleanup.OWNER_TAIYUAN);
            }
            MobEffectInstance hidden = player.getEffect(net.xiaoyu.addon.XiaoyuEffects.HIDDEN);
            if (hidden == null || (!hidden.isInfiniteDuration() && hidden.getDuration() < 40)) {
                player.addEffect(new MobEffectInstance(
                        net.xiaoyu.addon.XiaoyuEffects.HIDDEN,
                        20 * 20, 0, false, false, false));
            }
            player.setInvisible(true);
        }
    }

    private static void tickGhostHold(ServerPlayer player, TaiyuanRoleData data, ServerLevel level,
            long time) {
        if (data.getStateTicks() <= 0) {
            usurp(player, data);
            return;
        }
        // 缓存优先；每 20 tick 才重新解析一次（避免每 tick 全维度扫描）
        net.minecraft.world.entity.Entity target = GHOST_TARGET_CACHE.get(player.getUUID());
        if (target == null || time % 20 == 0) {
            target = resolveEntity(player, data.getGhostHost());
            if (target != null) {
                GHOST_TARGET_CACHE.put(player.getUUID(), target);
            }
        }
        if (target == null || !target.isAlive() && !(target instanceof io.wifi.starrailexpress.content.entity.PlayerBodyEntity)) {
            // 宿主没了：直接失败
            realDeath(player, data, null, "hold_target_lost");
            return;
        }

        if (!data.isGhostHostCorpse() && target instanceof ServerPlayer ghostHost) {
            // 活人宿主：每 tick 传送钉在宿主身上（与「附身」同款）
            player.teleportTo(ghostHost.serverLevel(), ghostHost.getX(), ghostHost.getY(),
                    ghostHost.getZ(), player.getYRot(), player.getXRot());
        }
        if (data.isGhostHostCorpse()) {
            // 尸体：不传送，靠 MOVE_BANED 禁用移动；定期重发相机包防丢
            if (time % 40 == 0) {
                player.connection.send(new ClientboundSetCameraPacket(target));
            }
            tickCrouchWatch(player, data, level, target, time);
        } else {
            if (target instanceof ServerPlayer host) {
                if (!PlayerParticipation.isActive(host)) {
                    realDeath(player, data, null, "hold_host_dead");
                    return;
                }
                // 维持「旁观 + 相机锁定宿主」（切维度/重连后可能丢）
                if (time % 40 == 0) {
                    player.connection.send(new ClientboundSetCameraPacket(host));
                    player.setInvisible(true);
                }
                // 每 2 秒提示宿主
                if (time % 40 == 0) {
                    host.displayClientMessage(
                            Component.translatable("message.xiaoyu.taiyuan.held_notice"), true);
                }
            }
            tickEyeContact(player, data, level, target, time);
        }
        drawBlackParticles(level, target, data.isGhostHostCorpse(), time);
    }

    /**
     * 对视 10 秒判定。
     *
     * <p>⚠️ 2026-10-20 修：需求原文是「**被游魂附生玩家** 和 **别的玩家** 对视十秒」，
     * 也就是 **宿主 ↔ 任意第三方玩家**，而**不是**游魂和宿主对视。
     * （游魂本身是隐身的，宿主根本看不见他，原来那版等于永远触发不了。）
     *
     * <p>判定参数照抄源 Mod {@code look_my_eyes} 任务：距离 ≤ 3 格、双方视线点积 &gt; 0.8、
     * 每 5 tick 采样一次、任一帧不满足即清零；累计 200 tick（10 秒）触发。
     */
    private static void tickEyeContact(ServerPlayer ghost, TaiyuanRoleData data, ServerLevel level,
            net.minecraft.world.entity.Entity target, long time) {
        if (time % 5 != 0) {
            return;
        }
        boolean looking = false;
        ServerPlayer witness = null;
        if (target instanceof ServerPlayer host) {
            for (ServerPlayer other : level.players()) {
                if (other == ghost || other == host) {
                    continue;   // 游魂自己不算、宿主自己不算
                }
                if (!PlayerParticipation.isActive(other)) {
                    continue;
                }
                double dist = other.position().distanceTo(host.position());
                if (dist <= TaiyuanRoleData.EYE_RADIUS && mutualLook(host, other)) {
                    looking = true;
                    witness = other;
                    break;
                }
            }
        }
        if (looking) {
            int next = Math.min(TaiyuanRoleData.EYE_CONTACT_TICKS, data.getEyeTicks() + 5);
            data.setEyeTicks(next);
            if (next >= TaiyuanRoleData.EYE_CONTACT_TICKS) {
                ghost.displayClientMessage(
                        Component.translatable("message.xiaoyu.taiyuan.eye_broken"), true);
                realDeath(ghost, data, witness, "eye_contact");
            }
        } else if (data.getEyeTicks() > 0) {
            data.setEyeTicks(0);   // 中断即清零
        }
    }

    private static boolean mutualLook(Player a, Player b) {
        Vec3 aToB = b.position().subtract(a.position());
        if (aToB.lengthSqr() < 1.0E-4) {
            return false;
        }
        Vec3 bToA = a.position().subtract(b.position());
        double d1 = a.getViewVector(1.0f).normalize().dot(aToB.normalize());
        double d2 = b.getViewVector(1.0f).normalize().dot(bToA.normalize());
        return d1 > TaiyuanRoleData.EYE_DOT && d2 > TaiyuanRoleData.EYE_DOT
                && a.hasLineOfSight(b);
    }

    /** 尸体附身：5 格内有玩家蹲下满 10 秒 → 太渊真死。 */
    private static void tickCrouchWatch(ServerPlayer player, TaiyuanRoleData data, ServerLevel level,
            net.minecraft.world.entity.Entity corpse, long time) {
        if (time % 5 != 0) {
            return;
        }
        boolean crouching = false;
        for (ServerPlayer other : level.players()) {
            if (other == player) {
                continue;
            }
            if (other.isShiftKeyDown()
                    && other.position().distanceTo(corpse.position()) <= TaiyuanRoleData.CROUCH_RADIUS) {
                crouching = true;
                break;
            }
        }
        if (crouching) {
            int next = Math.min(TaiyuanRoleData.CROUCH_WATCH_TICKS, data.getCrouchTicks() + 5);
            data.setCrouchTicks(next);
            if (next >= TaiyuanRoleData.CROUCH_WATCH_TICKS) {
                broadcast(player, Component.translatable("message.xiaoyu.taiyuan.crouch_broken"));
                realDeath(player, data, null, "crouch_watch");
            }
        } else if (data.getCrouchTicks() > 0) {
            data.setCrouchTicks(0);
        }
    }

    private static void drawBlackParticles(ServerLevel level, net.minecraft.world.entity.Entity target,
            boolean corpse, long time) {
        if (time % 5 != 0) {
            return;
        }
        int count = corpse ? 12 : 4;   // 尸体更浓
        level.sendParticles(ParticleTypes.SQUID_INK,
                target.getX(), target.getY() + 0.9D, target.getZ(),
                count, 0.3D, 0.5D, 0.3D, 0.01D);
    }


    // ================= 工具 =================

    private static boolean isInnocentHost(ServerPlayer host) {
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(host.level());
        if (game == null) {
            return false;
        }
        var role = game.getRole(host);
        return role != null && role.isInnocent() && !role.isNeutrals();
    }

    public static ServerPlayer resolvePlayer(ServerLevel level, UUID id) {
        if (id == null || level == null || level.getServer() == null) {
            return null;
        }
        return level.getServer().getPlayerList().getPlayer(id);
    }

    /**
     * 按 UUID 取**显示名**（夺舍改名用）。
     *
     * <p>尸体宿主可能是「已死但仍在线的旁观者」，所以直接查玩家列表就够；
     * 查不到（玩家已离线）返回 {@code null}，调用方就别改名 ——
     * 宁可保留原样，也不要给全场推一个翻译键当名字。
     */
    public static String displayNameOf(ServerPlayer context, UUID id) {
        if (context == null || id == null || context.getServer() == null) {
            return null;
        }
        ServerPlayer p = context.getServer().getPlayerList().getPlayer(id);
        return p == null ? null : p.getName().getString();
    }

    public static net.minecraft.world.entity.Entity resolveEntity(Player near, UUID id) {
        if (id == null || near == null || near.level() == null) {
            return null;
        }
        if (near.level() instanceof ServerLevel level && level.getServer() != null) {
            ServerPlayer p = level.getServer().getPlayerList().getPlayer(id);
            if (p != null) {
                return p;
            }
        }
        // 尸体：在当前维度里按 UUID 找
        for (var e : near.level().getEntities(near, near.getBoundingBox().inflate(64.0D))) {
            if (e.getUUID().equals(id)) {
                return e;
            }
        }
        // 兜底：各维度 O(1) 按 UUID 索引查实体，避免全维度遍历 getAllEntities()
        if (near.level().getServer() != null) {
            for (ServerLevel lv : near.level().getServer().getAllLevels()) {
                var e = lv.getEntity(id);
                if (e != null) {
                    return e;
                }
            }
        }
        return null;
    }

    public static void broadcast(ServerPlayer source, Component msg) {
        if (source.getServer() == null) {
            return;
        }
        for (ServerPlayer p : source.getServer().getPlayerList().getPlayers()) {
            p.sendSystemMessage(msg);
        }
    }

    // ================= 疯魔判定 =================

    /**
     * 该玩家是否处于**疯魔**（Psycho）状态。
     *
     * <p>用户 2026-10-21：**疯魔期间禁用附身** —— 疯魔是「亲自下场砍人」的形态，
     * 不该还能躲进别人身体里。
     */
    public static boolean isPsycho(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        try {
            return io.wifi.starrailexpress.cca.SREPlayerPsychoComponent.KEY.get(player)
                    .getPsychoTicks() > 0;
        } catch (Throwable ignored) {
            return false;
        }
    }
    /**
     * 进入里世界的音效 —— **照长虹仙（{@code AddonSkills#broadcastSoundGlobally}）的做法**：
     * 逐人发 {@link net.minecraft.network.protocol.game.ClientboundSoundPacket}，
     * 声源坐标写成**接收者自己的坐标**，收听距离恒为 0 ⇒ 无距离衰减，全维度都听得见。
     */
    private static void broadcastRealmEnter(ServerPlayer player) {
        try {
            ServerLevel level = player.serverLevel();
            var sound = net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(
                    net.xiaoyu.addon.sound.AddonSounds.TAIYUAN_REALM_ENTER);
            for (ServerPlayer viewer : level.players()) {
                viewer.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(
                        sound,
                        net.minecraft.sounds.SoundSource.PLAYERS,
                        viewer.getX(), viewer.getY(), viewer.getZ(),
                        1.0F, 1.0F, viewer.getRandom().nextLong()));
            }
            XiaoyuAddon.LOGGER.info("[太渊上卿] 进入里世界，已给 {} 名玩家播放音效",
                    level.players().size());
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[太渊上卿] 里世界音效播放失败: {}", t.toString());
        }
    }
    // ================= 打在本体上的攻击 =================

    /**
     * 附身期间「子弹/刀打在太渊本体上」怎么判。
     *
     * <h2>为什么会发生</h2>
     * 附身时我们每 tick 把本体传送到宿主位置；`noPhysics` 只取消**碰撞**，
     * **不取消命中箱**。所以枪瞄宿主时可能先命中本体。
     *
     * <p>⚠️ 本方法处理的是**「原版伤害」**（{@code ALLOW_DAMAGE}，左键/摔伤等血量结算）。
     * 官方 mod 的**「伤害 / 阵亡」**（刀右键、枪）走的是 {@code GameUtils.killPlayer}，
     * 在死亡事件里处理（见 {@code TaiyuanEvents#handleTaiyuanDeath}），不要混。
     *
     * <h2>怎么判（用户 2026-10-21 定案：等效于打中宿主）</h2>
     * <ul>
     * <li><b>非杀手</b>打本体 → 视同打宿主：太渊替抗 → 转游魂，宿主不掉血；</li>
     * <li><b>杀手</b>打本体 → 视同打宿主：太渊转里世界，**这一下转发给宿主**（宿主正常吃伤害）；</li>
     * <li>没有玩家来源（环境伤害）→ 本体免伤，不转发。</li>
     * </ul>
     *
     * <p>参考：鹈鹕是把被吞的人切成 {@code SPECTATOR}（没有命中箱，打不到）。
     * 我们不用旁观是因为实测旁观会让 G/E 键失效。
     *
     * @return 永远 {@code false}（本体不吃这一下）
     */
    /**
     * 附身期间「原版伤害」打在太渊本体上怎么办。
     *
     * <p>⚠️ 用户 2026-10-22 定案：**「原版伤害」（左键/血量）不触发任何状态切换** ——
     * 不管是杀手还是其他正营，左键打本体/宿主都**不会**进里世界、也**不会**转游魂。
     * 只有官方 mod 的**「伤害 / 阵亡」**（刀右键、枪）才会切换状态，
     * 那条走的是 {@code GameUtils.killPlayer} ⇒ 死亡事件（见 {@code TaiyuanEvents}）。
     *
     * <p>所以这里只做一件事：**本体免疫原版伤害**（本体是隐身的空壳，打它没意义）。
     *
     * @return 永远 {@code false}（取消这次原版伤害）
     */
    public static boolean handleBodyHit(ServerPlayer taiyuan, TaiyuanRoleData data,
            net.minecraft.world.damagesource.DamageSource source, float amount) {
        return false;
    }
    // ================= 护盾判定 =================

    /**
     * 该玩家现在是否有**可消耗的护盾**（疯魔护甲 / 酒保护甲）。
     *
     * <p>用户 2026-10-21：疯魔有护盾，但被攻击时却直接变游魂 —— 因为我们的死亡拦截
     * 挂在 {@code AllowPlayerDeathWithKiller}，而源 Mod 的**护盾消耗在它之后**
     * （{@code GameMode:484} 拦截 → {@code GameMode:498+} 才扣护盾）。
     * 所以必须先判断护盾：有盾就**不拦截**，让官方流程把盾扣掉；
     * 下一次真正致命的攻击（无盾）才转游魂。
     */
    public static boolean hasActiveShield(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        try {
            if (io.wifi.starrailexpress.cca.SREArmorPlayerComponent.KEY.get(player).getArmor() > 0) {
                return true;
            }
        } catch (Throwable ignored) {
            // 组件不可用就当没有
        }
        try {
            if (io.wifi.starrailexpress.cca.SREPlayerPsychoComponent.KEY.get(player).getArmour() > 0) {
                return true;
            }
        } catch (Throwable ignored) {
            // 同上
        }
        return false;
    }
    // ================= 攻击者判定（附身替抗用） =================

    /**
     * 从伤害来源里解析出「攻击者玩家」。
     *
     * <p>{@code source.getEntity()} 在远程武器里是**弹射物**（箭/子弹），
     * 真正的人要用 {@code getOwner()} 取；近战则直接是玩家。
     */
    public static ServerPlayer attackerOf(net.minecraft.world.damagesource.DamageSource source) {
        if (source == null) {
            return null;
        }
        if (source.getEntity() instanceof ServerPlayer sp) {
            return sp;
        }
        if (source.getDirectEntity() instanceof ServerPlayer sp) {
            return sp;
        }
        net.minecraft.world.entity.Entity direct = source.getDirectEntity();
        if (direct instanceof net.minecraft.world.entity.projectile.Projectile proj
                && proj.getOwner() instanceof ServerPlayer sp) {
            return sp;
        }
        net.minecraft.world.entity.Entity cause = source.getEntity();
        if (cause instanceof net.minecraft.world.entity.projectile.Projectile proj
                && proj.getOwner() instanceof ServerPlayer sp) {
            return sp;
        }
        return null;
    }

    /**
     * 该玩家是否是**真正的杀手**（不含中立、不含杀手中立）。
     *
     * <p>用户 2026-10-21 定案（附身替抗的判定）：
     * <ul>
     * <li><b>杀手</b>打宿主 → **不替抗**：宿主正常吃伤害、可能真的被杀；
     *     宿主死后太渊进入<b>里世界</b>；</li>
     * <li><b>平民 / 中立</b>打宿主 → 太渊<b>替抗一刀</b>：宿主不死，太渊进入<b>游魂</b>。</li>
     * </ul>
     *
     * <p>所以这里必须用严格的 {@code role.isKiller()}
     * （它要求 {@code !isInnocent && !isNeutrals && !isNeutralForKiller && canUseKiller}），
     * **不能**用 {@code canUseKiller() || isNeutralForKiller()} ——
     * 那样会把中立阵营也算成杀手，与需求相反。
     */
    /**
     * 该实体是不是「附身中的太渊本体」。
     *
     * <p>用于"把本体当成没有实体"的所有入口：物品拾取拦截、交互拦截等。
     * 注意只认 {@code POSSESSING}——游魂/里世界不走这套。
     */
    public static boolean isPossessingBody(net.minecraft.world.entity.Entity entity) {
        if (!(entity instanceof ServerPlayer sp) || sp.level() == null) {
            return false;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
        if (game == null || !TaiyuanRoles.isTaiyuan(game, sp)) {
            return false;
        }
        TaiyuanRoleData data = TaiyuanRoles.data(sp);
        return data != null && data.getState() == TaiyuanRoleData.State.POSSESSING;
    }

    /** 该实体是不是「不可交互」的太渊：附身 / 里世界 / 后遗。 */
    public static boolean isUntouchableBody(net.minecraft.world.entity.Entity entity) {
        if (!(entity instanceof ServerPlayer sp) || sp.level() == null) {
            return false;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
        if (game == null || !TaiyuanRoles.isTaiyuan(game, sp)) {
            return false;
        }
        TaiyuanRoleData data = TaiyuanRoles.data(sp);
        if (data == null) {
            return false;
        }
        return switch (data.getState()) {
            case POSSESSING, REALM, REALM_LOCK -> true;
            default -> false;
        };
    }

    /**
     * 该玩家此刻是不是**附身者**（太渊本人处于 {@code POSSESSING}）。
     *
     * <p>与 {@link #voicePartnerOf(ServerPlayer)} 的区别：那个是「跟我配对的是谁」，
     * 宿主查也会拿到太渊；这个只认「我自己在附身」。语音/聊天隔离需要分清这两者——
     * 宿主是活人，不能跟着一起被静音。
     */
    public static boolean isPossessing(ServerPlayer player) {
        if (player == null || player.level() == null) {
            return false;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(player.level());
        if (game == null || !game.isRunning() || !TaiyuanRoles.isTaiyuan(game, player)) {
            return false;
        }
        TaiyuanRoleData data = TaiyuanRoles.data(player);
        return data != null && data.getState() == TaiyuanRoleData.State.POSSESSING;
    }

    /**
     * 语音配对（双向）：返回「只该与这个人互相听得见」的另一方 UUID。
     *
     * <ul>
     * <li>太渊附身中 → 宿主；被附身的宿主 → 太渊；</li>
     * <li>游魂附身活人 → 宿主；被游魂附身的活人 → 游魂。</li>
     * </ul>
     * 不是这些状态就返回 {@code null}（保持源 Mod 的正常语音规则）。
     */
    public static UUID voicePartnerOf(ServerPlayer player) {
        if (player == null || player.level() == null || MatchRestStateApi.isResting(player)) {
            return null;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(player.level());
        if (game == null || !game.isRunning()) {
            return null;
        }
        if (TaiyuanRoles.isTaiyuan(game, player)) {
            TaiyuanRoleData data = TaiyuanRoles.data(player);
            if (data != null && data.getState() == TaiyuanRoleData.State.POSSESSING) {
                UUID targetId = data.getPossessTarget();
                if (targetId != null && player.getUUID().equals(POSSESSED_BY.get(targetId))) {
                    return targetId;
                }
            }
        }
        UUID possessor = possessorOf(player);
        if (possessor != null && player.getServer() != null) {
            ServerPlayer p = player.getServer().getPlayerList().getPlayer(possessor);
            if (p != null && isPossessing(p)) {
                return possessor;
            }
        }
        return YouhunMechanics.voicePartnerOf(player);
    }

    public static boolean isTrueKiller(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(player.level());
        if (game == null) {
            return false;
        }
        var role = game.getRole(player);
        return role != null && role.isKiller();
    }
    // ================= 事件回调 =================

    /**
     * 宿主挨打时，太渊替他抗一次伤害 → 太渊转游魂。
     *
     * <p>这是用户 2026-10-20 确认的「巫毒伤害无视护盾」：太渊**必定**进入游魂，
     * 宿主**不掉血**、护盾**保留**。
     */
    public static boolean absorbForHost(ServerPlayer taiyuan, ServerPlayer host) {
        return absorbForHost(taiyuan, host, null);
    }

    public static boolean absorbForHost(ServerPlayer taiyuan, ServerPlayer host, ServerPlayer source) {
        TaiyuanRoleData data = TaiyuanRoles.data(taiyuan);
        if (data == null || data.getState() != TaiyuanRoleData.State.POSSESSING) {
            return false;
        }
        if (!enterGhost(taiyuan, data, source)) {
            return false;
        }
        XiaoyuAddon.LOGGER.info("[太渊上卿] 替 {} 抗下伤害 → 游魂", host.getName().getString());
        // 屏幕特效由客户端画（金色边框 + 「替 抗」），服务端只发一条轻量包
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(taiyuan,
                new net.xiaoyu.addon.network.TaiyuanFxS2C(
                        net.xiaoyu.addon.network.TaiyuanFxS2C.ABSORB));
        taiyuan.displayClientMessage(
                Component.translatable("message.xiaoyu.taiyuan.absorbed"), true);
        return true;
    }

    /**
     * 太渊用刀击杀后给能量（+30）。
     *
     * <p>用户定案：**只在非附身状态**给，且目标必须是平民/警长/中立 ——
     * 杀手与"杀手中立"都不给。
     */
    public static void onKill(ServerPlayer killer, Player victim) {
        if (!(victim instanceof ServerPlayer sp)) {
            return;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(killer.level());
        if (!TaiyuanRoles.isTaiyuan(game, killer)) {
            return;
        }
        TaiyuanRoleData data = TaiyuanRoles.data(killer);
        if (data == null || data.getState() != TaiyuanRoleData.State.NORMAL) {
            return;   // 附身/游魂/里世界都不给
        }
        // 用户 2026-10-22：**疯魔期间不获得任何能量** —— 否则疯魔里砍人又能回满，
        // 疯魔结束立刻再开一次，强度超标。
        if (isPsycho(killer)) {
            return;
        }
        var role = game == null ? null : game.getRole(sp);
        if (role == null) {
            return;
        }
        // 2026-10-24 用户反馈：**捡了枪的平民 / 警长** 击杀后拿不到能量。
        // 原因是旧判定用了 canUseKiller()——警长、持枪平民这个属性也是 true，被误当成杀手。
        // 改为只认「真正的杀手阵营」（isKiller 要求 !isInnocent && !isNeutrals
        // && !isNeutralForKiller && canUseKiller）：好人 / 警长 / 中立 都给 +50。
        if (role.isKiller()) {
            return;
        }
        data.addEnergy(TaiyuanRoleData.ENERGY_PER_KNIFE_KILL);
        data.sync();
    }

    /**
     * 职业被别的 mod 换掉（失忆 / 脑震荡 / 血仆 …）。
     *
     * <p>用户 2026-10-20 确认：**印记直接消失、强制脱离附身**。
     * 用"每 tick 比对 role id"来判定 —— 只读一次 {@code getRole(uuid)}，O(1)，
     * 不是遍历，性能可忽略。
     */
    public static void onRoleLost(ServerPlayer player, TaiyuanRoleData data) {
        // ⚠️ 2026-10-21：游魂现在是**独立角色**，太渊转化成游魂时职业会变，
        //    这里绝不能把游魂刚挂上的隐身/效果清掉。
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(player.level());
        if (YouhunRoles.isYouhun(game, player)) {
            return;
        }
        if (data.getMarks().isEmpty() && data.getState() == TaiyuanRoleData.State.NORMAL
                && !hasOurMarker(player)) {
            return;
        }
        XiaoyuAddon.LOGGER.info("[太渊上卿] 职业被外部切换（{}），清空印记并强制脱离",
                player.getName().getString());
        data.getMarks().clear();
        cleanup(player, data);
        data.setState(TaiyuanRoleData.State.NORMAL, 0);
        data.sync();
    }

    /**
     * 职业被换掉时的**无 RoleData** 清理：禁制 / 滤镜 / 隐身 / 身体状态一次清干净。
     *
     * <p>用于 {@code ModdedRoleRemoved} 里拿不到 TaiyuanRoleData 的情况（换职业时序过晚、
     * 或 RoleData 已被回收）。只清"我们加的"，不动游戏模式。
     */
    public static void cleanupRoleLost(ServerPlayer player) {
        if (player == null) {
            return;
        }
        UUID self = player.getUUID();
        GHOST_TARGET_CACHE.remove(self);
        POSSESSED_BY.entrySet().removeIf(e -> {
            if (!self.equals(e.getValue())) {
                return false;
            }
            if (player.getServer() != null) {
                ServerPlayer host = player.getServer().getPlayerList().getPlayer(e.getKey());
                if (host != null && !YouhunMechanics.isHeldHost(host)) {
                    releaseHostMute(host);
                }
            }
            return true;
        });
        restorePossessionScale(player);
        // 保留 SPECTATOR_GRANTED 给紧随其后的 restoreBody 检测，以便被外部改职的活人恢复 ADVENTURE；
        // 真死者早已在 cleanupAfterDeath 移出该白名单，不会误复活。
        restoreBody(player);
        clearRoundEffects(player);
        AddonRoundCleanup.releaseOwnedBodyFlags(player);
        AddonRoundCleanup.releaseOwnedCamera(player);
    }

    /** 身上是否还挂着本模组的状态标记（HIDDEN / WRAITH）。 */
    private static boolean hasOurMarker(ServerPlayer player) {
        return player.hasEffect(net.xiaoyu.addon.XiaoyuEffects.HIDDEN)
                || player.hasEffect(net.xiaoyu.addon.XiaoyuEffects.WRAITH);
    }

    /**
     * 每 tick 的**职业漂移**兜底扫描。
     *
     * <p>为什么必须有：角色 tick 是**按"当前职业"分发**的（{@code RoleMethodDispatcher}
     * 取 {@code gameComponent.getRole(player)} 再调它的 tick）。所以一旦职业被
     * 教父/赌徒/傀儡师/鹈鹕 等换掉，{@code TaiyuanRoles::tick} **再也不会执行** ——
     * 写在它里面的「职业被换 → 清理」永远不会触发，于是 `SKILL_BANED` / `USED_BANED`
     * （技能、刀都用不了）与 `NOSTALGIST_BACKWORLD`（里世界灰白滤镜）会永久残留。
     *
     * <p>这里改成**服务器全局循环**：只要身上还有我们的标记、却已经不是太渊/游魂，
     * 就把附身与里世界的一切痕迹清干净。每 tick 只做两次 {@code hasEffect}，开销可忽略。
     */
    public static void sweepLeakedState(net.minecraft.server.MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.level() == null || !hasOurMarker(player)) {
                continue;
            }
            SREGameWorldComponent game = SREGameWorldComponent.KEY.get(player.level());
            boolean taiyuan = game != null && TaiyuanRoles.isTaiyuan(game, player);
            boolean youhun = game != null && YouhunRoles.isYouhun(game, player);
            if (taiyuan || youhun) {
                continue;   // 正常状态，不动
            }
            TaiyuanRoleData data = TaiyuanRoles.data(player);
            if (data != null) {
                data.getMarks().clear();
                cleanup(player, data);          // 释放映射 + restoreBody + 去 HIDDEN/禁制/滤镜 + 相机
                data.setState(TaiyuanRoleData.State.NORMAL, 0);
                data.sync();
            } else {
                restorePossessionScale(player);
                restoreBody(player);
                clearRoundEffects(player);
            }
            XiaoyuAddon.LOGGER.info("[太渊上卿] 检测到职业漂移，已清理残留状态: {}",
                    player.getName().getString());
        }
    }

    /** 播放一个提示音（不依赖自定义音效，避免新增资源）。 */
    public static void chime(ServerPlayer player) {
        player.level().playSound(null, player.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME,
                SoundSource.PLAYERS, 1.0f, 1.0f);
    }
}
