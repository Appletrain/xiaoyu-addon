package net.xiaoyu.addon.role.behavior;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import com.habitrain.core.api.EffectOwnershipApi;
import com.habitrain.core.api.MatchRestStateApi;
import com.habitrain.core.api.role.v3.RoleChangeApi;
import com.habitrain.core.api.role.v3.RoleChangeCause;
import com.habitrain.core.api.role.v3.RoleChangeResult;
import com.habitrain.core.api.role.v3.RoleKey;
import io.wifi.starrailexpress.index.TMMItems;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundClearTitlesPacket;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.XiaoyuEffects;
import net.xiaoyu.addon.network.TaiyuanWatchS2C;
import org.agmas.noellesroles.init.ModEffects;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.xiaoyu.addon.role.catalog.YouhunRoles;
import net.xiaoyu.addon.role.state.YouhunRoleData;
/**
 * 游魂的机制实现（2026-10-21 用户定案：游魂是一个**真实角色**）。
 *
 * <p>太渊满足条件 → {@code game.setRoles(..., YouhunRoles.YOUHUN)} 切过来：
 * <ul>
 * <li>25 秒内不附身 → 阵亡；</li>
 * <li>右键活人 / 尸体 → 附身 30 秒（活人：第三人称对视 10 秒可打断；尸体：别人 5 格内蹲 10 秒可打断）；</li>
 * <li>30 秒无人打断 → 夺舍：变原版杀手、得刀、金币清零、继承皮肤。</li>
 * </ul>
 */
public final class YouhunMechanics {

    /** 附身目标缓存（游魂 UUID → 实体），避免每 tick 全维度扫描。 */
    private static final Map<UUID, Entity> TARGET_CACHE = new ConcurrentHashMap<>();

    /**
     * 「被游魂附身的玩家 → 游魂」反查表（只收**活人宿主**，尸体不算）。
     *
     * <p>语音隔离要双向：游魂说话只给宿主、宿主说话也只给游魂。
     * 正向（游魂→宿主）能从 RoleData 拿到；反向就得靠这张表。
     */
    private static final Map<UUID, UUID> HOLDING_BY = new ConcurrentHashMap<>();

    /**
     * **每个观察者**的破解进度：游魂UUID → (观察者UUID → 已累计 tick)。
     *
     * <p>用户 2026-10-21：观察者需要看到"我到底有没有对视上、还要多久"，
     * 所以进度必须按人分开算，并通过**行动栏**（物品栏上方）实时读秒。
     */
    private static final Map<UUID, Map<UUID, Integer>> WATCH =
            new ConcurrentHashMap<>();

    private YouhunMechanics() {
    }

    // ================= 变身 =================

    /**
     * 把玩家变成游魂（切换职业 + 起 25 秒计时 + 挂状态效果）。
     *
     * @param player 原本是太渊的玩家
     */
    public static boolean becomeWraith(ServerPlayer player) {
        return becomeWraith(player, null);
    }

    /**
     * 把玩家变成游魂。
     *
     * @param source 造成这次死亡/替抗的**攻击者**（用于 25 秒到期时按"巫毒"记击杀）
     */
    public static boolean becomeWraith(ServerPlayer player, ServerPlayer source) {
        if (player == null) {
            return false;
        }
        if (YouhunRoles.YOUHUN == null) {
            XiaoyuAddon.LOGGER.error("[游魂] 角色未注册成功（YOUHUN == null），无法切换职业！");
            return false;
        }
        // 统一通过 Core 角色变更事务切换到游魂，保证职业转换账本与清理一致
        RoleChangeResult roleResult;
        try {
            roleResult = RoleChangeApi.instance().transform(
                    player, YouhunRoles.key(), RoleChangeCause.CONVERSION);
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.error("[游魂] RoleChangeApi.transform 异常: {}", t.toString());
            return false;
        }
        if (roleResult == null || !roleResult.success()) {
            XiaoyuAddon.LOGGER.error("[游魂] 切换游魂失败: {}",
                    roleResult == null ? "null" : roleResult.message());
            return false;
        }
        XiaoyuAddon.LOGGER.info("[游魂] 切换职业: {} → 游魂（当前判定={}）",
                player.getName().getString(),
                YouhunRoles.isYouhun(SREGameWorldComponent.KEY.get(player.level()), player));
        YouhunRoleData data = YouhunRoles.data(player);
        if (data == null) {
            XiaoyuAddon.LOGGER.error("[游魂] 职业已切换但 RoleData 不可用，停止游魂初始化: {}",
                    player.getName().getString());
            return false;
        }
        // 用户 2026-10-21：变成游魂时**清空背包所有物品与金币**
        // （之后夺舍成功才重新给一把刀，见 usurp()）
        try {
            player.getInventory().clearContent();
            player.containerMenu.broadcastChanges();
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[游魂] 清空背包失败: {}", t.toString());
        }
        SREPlayerShopComponent purse = SREPlayerShopComponent.KEY.get(player);
        purse.balance = 0;
        purse.sync();

        data.setState(YouhunRoleData.State.WRAITH, YouhunRoleData.WRAITH_TICKS);
        data.setVoodooSource(source == null ? null : source.getUUID());
        data.sync();
        applyWraithLook(player, YouhunRoleData.WRAITH_TICKS + 20);
        player.displayClientMessage(Component.translatable("message.xiaoyu.youhun.become"), true);
        XiaoyuAddon.LOGGER.info("[游魂] {} 转化为游魂（25 秒）", player.getName().getString());
        return true;
    }

    /** 游魂的持续状态：隐身 + 连杀手同伙也看不见 + 禁言 + 禁技能。 */
    private static void applyWraithLook(ServerPlayer player, int ticks) {
        AddonRoundCleanup.markBodyFlagsOwned(player);
        player.setInvisible(true);
        player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY,
                ticks, 0, false, false, false));
        EffectOwnershipApi.claim(player, MobEffects.INVISIBILITY, AddonRoundCleanup.OWNER_YOUHUN);
        player.addEffect(new MobEffectInstance(XiaoyuEffects.HIDDEN,
                ticks, 0, false, false, false));
        player.addEffect(new MobEffectInstance(XiaoyuEffects.WRAITH,
                ticks, 0, false, false, false));
        player.addEffect(new MobEffectInstance(ModEffects.CHAT_BAN,
                ticks, 0, false, false, false));
        EffectOwnershipApi.claim(player, ModEffects.CHAT_BAN, AddonRoundCleanup.OWNER_YOUHUN);
        player.addEffect(new MobEffectInstance(ModEffects.SKILL_BANED,
                ticks, 0, false, false, false));
        EffectOwnershipApi.claim(player, ModEffects.SKILL_BANED, AddonRoundCleanup.OWNER_YOUHUN);
    }

    // ================= 每 tick =================

    public static void tick(ServerPlayer player, YouhunRoleData data) {
        // 已经死了（被击杀 / 回合结束）：立刻收拾干净，绝不允许死者再去夺舍
        if (!PlayerParticipation.isActive(player)) {
            clear(player);
            return;
        }
        boolean changed = data.tick();
        ServerLevel level = player.serverLevel();
        long time = level.getGameTime();
        // 倒计时每 tick 都在变，但**不要每 tick 发同步包**（25 秒 = 500 包）；
        // 和太渊一样每 10 tick 同步一次即可。
        if (changed && time % 10 == 0) {
            data.sync();
        }

        switch (data.getState()) {
            case WRAITH -> {
                if (data.getTicks() <= 0) {
                    // 用户 2026-10-21：**没附身**时 25 秒到就死，死因算"上个伤害源的巫毒"
                    ServerPlayer src = data.getVoodooSource() == null ? null
                            : TaiyuanMechanics.resolvePlayer(player.serverLevel(),
                                    data.getVoodooSource());
                    die(player, data, src, "wraith_timeout");
                    return;
                }
                if (time % 20 == 0) {
                    applyWraithLook(player, 20 * 25);
                }
            }
            case HOLD -> tickHold(player, data, level, time);
        }
    }

    // ================= 附身 =================

    /** 右键活人 / 尸体 → 附身 30 秒。 */
    public static boolean startHold(ServerPlayer player, YouhunRoleData data, Entity target) {
        if (player == null || data == null || target == null || target.isRemoved()) {
            return false;
        }
        if (AddonRoundCleanup.roundId(player.serverLevel()) == null
                || !GameUtils.isGameRunning(player.level())
                || !PlayerParticipation.isActive(player)
                || MatchRestStateApi.isResting(player)) {
            return false;
        }
        boolean corpse = target instanceof io.wifi.starrailexpress.content.entity.PlayerBodyEntity;
        if (!corpse && !(target instanceof Player)) {
            return false;
        }
        if (data.getState() != YouhunRoleData.State.WRAITH) {
            return false;
        }
        if (target instanceof Player p && p.getUUID().equals(player.getUUID())) {
            return false;   // 不能附身自己
        }
        if (!corpse) {
            if (!(target instanceof ServerPlayer heldHost)
                    || heldHost.level() != player.level()
                    || !PlayerParticipation.isActive(heldHost)
                    || MatchRestStateApi.isResting(heldHost)) {
                return false;
            }
            synchronized (TaiyuanMechanics.HOST_LOCK) {
                if (TaiyuanMechanics.isHostOccupied(heldHost.getUUID(), player.getUUID())) {
                    player.displayClientMessage(Component.translatable("message.xiaoyu.taiyuan.host_occupied"), true);
                    return false;
                }
                UUID prior = HOLDING_BY.putIfAbsent(heldHost.getUUID(), player.getUUID());
                if (prior != null && !prior.equals(player.getUUID())) {
                    player.displayClientMessage(Component.translatable("message.xiaoyu.taiyuan.host_occupied"), true);
                    return false;
                }
            }
            // 游魂附身的宿主同样禁止打字聊天
            TaiyuanMechanics.muteHost(heldHost);
        } else if (target.level() != player.level()) {
            return false;
        }
        data.setHost(target.getUUID(), corpse);
        data.setState(YouhunRoleData.State.HOLD, YouhunRoleData.HOLD_TICKS);
        TARGET_CACHE.put(player.getUUID(), target);
        data.sync();

        AddonRoundCleanup.markBodyFlagsOwned(player);
        AddonRoundCleanup.markCameraOwned(player);
        player.setInvisible(true);
        player.setInvulnerable(true);
        player.noPhysics = true;
        player.addEffect(new MobEffectInstance(XiaoyuEffects.HIDDEN,
                YouhunRoleData.HOLD_TICKS + 20, 0, false, false, false));
        // 附身中不可被选中（未附身的游魂仍可被选中/击杀，保留反制空间）
        player.addEffect(new MobEffectInstance(XiaoyuEffects.HELD,
                YouhunRoleData.HOLD_TICKS + 20, 0, false, false, false));
        if (corpse) {
            player.addEffect(new MobEffectInstance(ModEffects.MOVE_BANED,
                    YouhunRoleData.HOLD_TICKS + 20, 0, false, false, false));
            EffectOwnershipApi.claim(player, ModEffects.MOVE_BANED, AddonRoundCleanup.OWNER_YOUHUN);
        }
        try {
            player.connection.send(new ClientboundSetCameraPacket(target));
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[游魂] 相机切换失败（回退自身视角）: {}", t.toString());
            player.connection.send(new ClientboundSetCameraPacket(player));
        }

        // ★ 屏幕大字提示（全体）：新角色别人不知道怎么破，必须告诉他们
        broadcastTitle(player.serverLevel(), Component.translatable("message.xiaoyu.youhun.title"),
                Component.translatable(corpse
                        ? "message.xiaoyu.youhun.tip_crouch"
                        : "message.xiaoyu.youhun.tip_watch"));

        // 尸体附身要全场广播（别人得知道怎么破解）；活人附身**完全静默**（用户 2026-10-23），
        // 否则聊天/行动栏提示本身就会暴露位置与时机。
        if (corpse) {
            TaiyuanMechanics.broadcast(player,
                    Component.translatable("message.xiaoyu.taiyuan.corpse_held"));
        }
        XiaoyuAddon.LOGGER.info("[游魂] 附身: {} -> {} (corpse={})",
                player.getName().getString(), target.getName().getString(), corpse);
        return true;
    }

    private static void tickHold(ServerPlayer player, YouhunRoleData data, ServerLevel level,
            long time) {
        // 附身 30 秒到 → 夺舍（此时游魂存活计时一直暂停）
        if (data.getHoldTicks() <= 0) {
            usurp(player, data);
            return;
        }
        Entity target = TARGET_CACHE.get(player.getUUID());
        if (target == null || time % 20 == 0) {
            target = TaiyuanMechanics.resolveEntity(player, data.getHost());
            if (target != null) {
                TARGET_CACHE.put(player.getUUID(), target);
            }
        }
        boolean corpse = data.isHostCorpse();
        if (target == null || (!target.isAlive()
                && !(target instanceof io.wifi.starrailexpress.content.entity.PlayerBodyEntity))) {
            die(player, data, null, "hold_target_lost");
            return;
        }

        if (!corpse && target instanceof ServerPlayer host) {
            // 活人宿主：每 tick 传送钉住（与附身同款）
            player.teleportTo(host.serverLevel(), host.getX(), host.getY(), host.getZ(),
                    player.getYRot(), player.getXRot());
            if (!PlayerParticipation.isActive(host)) {
                // 用户 2026-10-22 定稿：**宿主阵亡 ⇒ 游魂跟着阵亡**（游戏内角色介绍同款文案）。
                //   ⚠️ 2026-10-21 那条「回游魂、从暂停处继续读」已作废，
                //      原实现 backToWraith() 已删除 —— 不要把它接回来。
                die(player, data, null, "hold_host_dead");
                return;
            }
            if (time % 40 == 0) {
                player.connection.send(new ClientboundSetCameraPacket(host));
                keepGhostHidden(player);
                // 2026-10-24 用户要求：**不再给宿主任何单独提示**（原来的
                // held_notice 行动栏 + HUD 进度条都撤掉），只保留附身瞬间那条全体
                // 标题广播 —— 被附身的人自己「感觉」不到，才有恐怖感。
            }
            tickEyeContact(player, data, level, host, time);
        } else {
            if (time % 40 == 0) {
                player.connection.send(new ClientboundSetCameraPacket(target));
                keepGhostHidden(player);
            }
            tickCrouchWatch(player, data, level, target, time);
        }
        // 2026-10-24 用户要求：游魂附身的黑色粒子太显眼，已删除（不再调用）
    }

    /**
     * 附身期间把「隐身」补齐（2026-11-10 修「最后 5 秒现形」）。
     *
     * <p>根因：变成游魂时挂的 {@code INVISIBILITY} 只有 25 秒（{@code WRAITH_TICKS + 20}），
     * 而附身要挂 30 秒（{@code HOLD_TICKS}）。WRAITH 阶段每 20 tick 会重挂一次，
     * 但一进入 HOLD 就只续了自有标记 {@code HIDDEN} 与实体 {@code setInvisible(true)}，
     * **没有续 {@code INVISIBILITY}** —— 于是附身第 25 秒起，源 Mod 那条
     * {@code InvisiblePlayer#shouldRender}（只认原版隐身效果）就不再兜底，
     * 表现就是「尾巴 5 秒偶尔现形」。尸体附身更糟：以前那一段连 {@code setInvisible}
     * 都没再补。
     *
     * <p>所以这里每 40 tick 把两样都补齐（缺了才补，避免每 tick 刷包）：
     * 原版隐身效果（客户端渲染真的认它）+ 自有 {@code HIDDEN}（给 {@code ForceHiddenMixin}
     * 判断，让别人连轮廓都看不到）。
     */
    private static void keepGhostHidden(ServerPlayer player) {
        AddonRoundCleanup.markBodyFlagsOwned(player);
        MobEffectInstance invis = player.getEffect(MobEffects.INVISIBILITY);
        if (invis == null || (!invis.isInfiniteDuration() && invis.getDuration() < 40)) {
            player.addEffect(new MobEffectInstance(MobEffects.INVISIBILITY,
                    20 * 20, 0, false, false, false));
            EffectOwnershipApi.claim(player, MobEffects.INVISIBILITY, AddonRoundCleanup.OWNER_YOUHUN);
        }
        MobEffectInstance hidden = player.getEffect(XiaoyuEffects.HIDDEN);
        if (hidden == null || (!hidden.isInfiniteDuration() && hidden.getDuration() < 40)) {
            player.addEffect(new MobEffectInstance(XiaoyuEffects.HIDDEN,
                    20 * 20, 0, false, false, false));
        }
        player.setInvisible(true);
    }

    /**
     * 对视 10 秒：**宿主 ↔ 任意第三方玩家**（游魂自己隐身，不参与）。
     *
     * <p>进度**按观察者分别累计**，每次采样给该观察者推一条 HUD 进度包
     * （{@link TaiyuanWatchS2C}），同时把「当前最大的对视进度」也推给宿主 ——
     * 被附身的一方也该看到有人正在破解（以前只有行动栏一行字，双方都不好看）。
     */
    private static void tickEyeContact(ServerPlayer ghost, YouhunRoleData data, ServerLevel level,
            ServerPlayer host, long time) {
        if (time % 5 != 0) {
            return;
        }
        Map<UUID, Integer> progress = WATCH.computeIfAbsent(ghost.getUUID(),
                k -> new ConcurrentHashMap<>());
        int best = 0;
        for (ServerPlayer other : level.players()) {
            if (other == ghost || other == host) {
                continue;
            }
            if (!PlayerParticipation.isActive(other)) {
                continue;
            }
            boolean looking = other.position().distanceTo(host.position())
                    <= YouhunRoleData.EYE_RADIUS && mutualLook(host, other);
            int prev = progress.getOrDefault(other.getUUID(), 0);
            if (looking) {
                int next = Math.min(YouhunRoleData.EYE_CONTACT_TICKS, prev + 5);
                progress.put(other.getUUID(), next);
                pushWatch(other, TaiyuanWatchS2C.EYE, next, YouhunRoleData.EYE_CONTACT_TICKS);
                best = Math.max(best, next);
                if (next >= YouhunRoleData.EYE_CONTACT_TICKS) {
                    progress.remove(other.getUUID());
                    pushWatch(other, TaiyuanWatchS2C.EYE, 0, 0);
                    ghost.displayClientMessage(
                            Component.translatable("message.xiaoyu.taiyuan.eye_broken"), true);
                    die(ghost, data, other, "eye_contact");
                    return;
                }
            } else if (prev > 0) {
                progress.put(other.getUUID(), 0);
                pushWatch(other, TaiyuanWatchS2C.EYE, 0, 0);
                other.displayClientMessage(
                        Component.translatable("message.xiaoyu.youhun.watch_broken"), true);
            }
        }
        // 2026-10-24 用户要求：宿主端不再显示破解进度（HUD 与行动栏都撤），
        // 只有**第三方观察者**能看到自己的对视进度条。
    }

    /** 推一条破解进度给客户端（HUD 进度条）。{@code ticks = 0} 表示立即清空。 */
    private static void pushWatch(ServerPlayer viewer, int kind, int ticks, int total) {
        if (viewer == null || viewer.connection == null) {
            return;
        }
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.send(viewer,
                new TaiyuanWatchS2C(kind, ticks, total));
    }

    private static boolean mutualLook(Player a, Player b) {
        Vec3 aToB = b.position().subtract(a.position());
        if (aToB.lengthSqr() < 1.0E-4) {
            return false;
        }
        Vec3 bToA = a.position().subtract(b.position());
        double d1 = a.getViewVector(1.0f).normalize().dot(aToB.normalize());
        double d2 = b.getViewVector(1.0f).normalize().dot(bToA.normalize());
        return d1 > YouhunRoleData.EYE_DOT && d2 > YouhunRoleData.EYE_DOT
                && a.hasLineOfSight(b);
    }

    /** 尸体附身：5 格内玩家**蹲下满 10 秒** → 游魂阵亡（进度同样按人分开、行动栏读秒）。 */
    private static void tickCrouchWatch(ServerPlayer wraith, YouhunRoleData data, ServerLevel level,
            Entity corpse, long time) {
        if (time % 5 != 0) {
            return;
        }
        Map<UUID, Integer> progress = WATCH.computeIfAbsent(wraith.getUUID(),
                k -> new ConcurrentHashMap<>());
        for (ServerPlayer other : level.players()) {
            if (other == wraith) {
                continue;
            }
            if (!PlayerParticipation.isActive(other)) {
                continue;
            }
            boolean crouching = other.isShiftKeyDown()
                    && other.position().distanceTo(corpse.position())
                    <= YouhunRoleData.CROUCH_RADIUS;
            int prev = progress.getOrDefault(other.getUUID(), 0);
            if (crouching) {
                int next = Math.min(YouhunRoleData.CROUCH_WATCH_TICKS, prev + 5);
                progress.put(other.getUUID(), next);
                pushWatch(other, TaiyuanWatchS2C.CROUCH, next,
                        YouhunRoleData.CROUCH_WATCH_TICKS);
                if (next >= YouhunRoleData.CROUCH_WATCH_TICKS) {
                    progress.remove(other.getUUID());
                    pushWatch(other, TaiyuanWatchS2C.CROUCH, 0, 0);
                    TaiyuanMechanics.broadcast(wraith,
                            Component.translatable("message.xiaoyu.taiyuan.crouch_broken"));
                    die(wraith, data, other, "crouch_watch");
                    return;
                }
            } else if (prev > 0) {
                progress.put(other.getUUID(), 0);
                pushWatch(other, TaiyuanWatchS2C.CROUCH, 0, 0);
                other.displayClientMessage(
                        Component.translatable("message.xiaoyu.youhun.watch_broken"), true);
            }
        }
    }


    /**
     * 给**全体玩家**打屏幕大字（原版 title / subtitle，无需客户端 mod）。
     *
     * <p>用户 2026-10-21：太渊/游魂是新角色，别人不知道"怎么让夺舍失败"，
     * 所以附身一开始就把破解方法打在所有玩家屏幕上：
     * <ul>
     * <li>标题（大字）：{@code message.xiaoyu.youhun.title}（天梁拱月 客魂夺躯）</li>
     * <li>副标题（小字）：括号里的做法 —— 对视十秒 / 蹲下十秒</li>
     * </ul>
     */
    private static void broadcastTitle(ServerLevel level, Component title, Component subtitle) {
        for (ServerPlayer viewer : level.players()) {
            viewer.connection.send(new ClientboundClearTitlesPacket(false));
            // 淡入 0.5s / 停留 4s / 淡出 1s
            viewer.connection.send(new ClientboundSetTitlesAnimationPacket(10, 80, 20));
            viewer.connection.send(new ClientboundSetTitleTextPacket(title));
            viewer.connection.send(new ClientboundSetSubtitleTextPacket(subtitle));
        }
    }
    // ================= 夺舍 =================

    /** 附身 30 秒成功 → 变原版杀手（得刀、金币清零、继承皮肤）。 */
    public static void usurp(ServerPlayer player, YouhunRoleData data) {
        Entity target = TaiyuanMechanics.resolveEntity(player, data.getHost());
        boolean corpse = data.isHostCorpse();

        UUID skinFrom = null;
        String hostName = null;
        if (corpse) {
            if (target instanceof io.wifi.starrailexpress.content.entity.PlayerBodyEntity body) {
                skinFrom = body.getPlayerUuid();
                hostName = TaiyuanMechanics.displayNameOf(player, skinFrom);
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
            XiaoyuAddon.LOGGER.error("[游魂] 切换为普通杀手异常: {}", t.toString());
            return;
        }
        if (roleResult == null || !roleResult.success()) {
            XiaoyuAddon.LOGGER.error("[游魂] 切换为普通杀手失败: {}",
                    roleResult == null ? "null" : roleResult.message());
            return;
        }

        clear(player);
        data.setState(YouhunRoleData.State.WRAITH, 0);
        data.sync();
        if (skinFrom != null) {
            // 用 SkinBorrow：**逐个玩家推送**（只 sync() 的话别人看不到），
            // 并在对局结束时兜底复原（用户 2026-10-22）
            SkinBorrow.apply(player, skinFrom);
        }
        // 继承名字（与太渊夺舍同一套：准星 HUD 的渲染事件才是唯一改名入口）
        if (hostName != null) {
            DisguiseNames.apply(player, hostName);
        }
        // SRE 5.x 已通过 RoleInitialItems 为普通杀手自动发放 1 把刀；此处仅在无刀时兜底补发，避免双刀
        if (!io.wifi.starrailexpress.util.SREItemUtils.hasItem(player, TMMItems.KNIFE)) {
            player.getInventory().add(new net.minecraft.world.item.ItemStack(TMMItems.KNIFE));
        }
        SREPlayerShopComponent shop = SREPlayerShopComponent.KEY.get(player);
        shop.balance = 0;
        shop.sync();

        if (target != null) {
            if (corpse) {
                target.discard();   // 尸体被收走
            } else if (target instanceof ServerPlayer host) {
                GameUtils.killPlayer(host, false, player, GameConstants.DeathReasons.VOODOO);
                // ↑ spawnBody=false：用户 2026-10-21 定案，夺舍后**不留尸体**
            }
        }
        player.displayClientMessage(Component.translatable("message.xiaoyu.taiyuan.usurp_done"), true);
        // 用户 2026-10-23：**夺舍成功不公告** —— 一广播就等于告诉全场"有人换皮了"，
        // 和"混入人群"的设计目的相反。只有自己（行动栏）知道即可。
        XiaoyuAddon.LOGGER.info("[游魂] 夺舍成功: {} (corpse={}, skinFrom={})",
                player.getName().getString(), corpse, skinFrom);
    }

    // ================= 阵亡 =================

    /** 游魂阵亡：走官方死亡（留尸）。 */
    public static void die(ServerPlayer player, YouhunRoleData data, ServerPlayer killer,
            String why) {
        clear(player);
        data.setState(YouhunRoleData.State.WRAITH, 0);
        data.sync();
        XiaoyuAddon.LOGGER.info("[游魂] 阵亡: {} ({})", player.getName().getString(), why);
        GameUtils.killPlayer(player, true, killer, GameConstants.DeathReasons.VOODOO);
    }

    /** 清掉附身/隐身相关的一切状态。 */
    /**
     * 该玩家是不是「附身中的游魂」（HOLD）。
     *
     * <p>用途：附身中的游魂被传送到宿主身上，如果还允许拾取，就会把宿主脚下的道具捡走
     * （和太渊附身是同一类漏口）。只认 {@code HOLD}，未附身的游魂照常。
     */
    /**
     * 语音配对：游魂附身活人时，游魂 ↔ 宿主 互相只对对方说话。
     *
     * <p>正向用 RoleData（游魂 → 宿主）；反向用 {@link #HOLDING_BY}（宿主 → 游魂）。
     * 尸体宿主没有语音，返回 null（不做特殊处理）。
     */
    /** 该玩家是不是「正在被游魂附身的活人宿主」。 */
    public static boolean isHeldHost(ServerPlayer player) {
        return player != null && HOLDING_BY.containsKey(player.getUUID());
    }

    public static UUID holderOf(UUID hostId) {
        return hostId == null ? null : HOLDING_BY.get(hostId);
    }

    static boolean tryClaimHold(UUID hostId, UUID youhunId) {
        if (hostId == null || youhunId == null || hostId.equals(youhunId)) {
            return false;
        }
        synchronized (TaiyuanMechanics.HOST_LOCK) {
            if (TaiyuanMechanics.isHostOccupied(hostId, youhunId)) {
                return false;
            }
            HOLDING_BY.put(hostId, youhunId);
            return true;
        }
    }

    static boolean releaseHold(UUID hostId, UUID youhunId) {
        if (hostId == null || youhunId == null) {
            return false;
        }
        synchronized (TaiyuanMechanics.HOST_LOCK) {
            return HOLDING_BY.remove(hostId, youhunId);
        }
    }

    public static UUID voicePartnerOf(ServerPlayer player) {
        if (player == null || player.level() == null) {
            return null;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(player.level());
        if (game != null && YouhunRoles.isYouhun(game, player)) {
            YouhunRoleData data = YouhunRoles.data(player);
            if (data != null && data.getState() == YouhunRoleData.State.HOLD
                    && !data.isHostCorpse()) {
                UUID targetId = data.getHost();
                if (targetId != null && player.getUUID().equals(HOLDING_BY.get(targetId))) {
                    return targetId;
                }
            }
            return null;
        }
        UUID holderId = HOLDING_BY.get(player.getUUID());
        if (holderId != null && player.getServer() != null) {
            ServerPlayer holder = player.getServer().getPlayerList().getPlayer(holderId);
            if (holder != null && isHoldingBody(holder)) {
                YouhunRoleData holderData = YouhunRoles.data(holder);
                if (holderData != null && !holderData.isHostCorpse()
                        && player.getUUID().equals(holderData.getHost())) {
                    return holderId;
                }
            }
        }
        return null;
    }

    public static boolean isHoldingBody(ServerPlayer player) {
        if (player == null || player.level() == null) {
            return false;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(player.level());
        if (game == null || !YouhunRoles.isYouhun(game, player)) {
            return false;
        }
        YouhunRoleData data = YouhunRoles.data(player);
        return data != null && data.getState() == YouhunRoleData.State.HOLD;
    }

    public static void clear(ServerPlayer player) {
        if (player == null) {
            return;
        }
        UUID self = player.getUUID();
        TARGET_CACHE.remove(self);
        WATCH.remove(self);
        synchronized (TaiyuanMechanics.HOST_LOCK) {
            java.util.Iterator<Map.Entry<UUID, UUID>> it = HOLDING_BY.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, UUID> e = it.next();
                if (self.equals(e.getValue())) {
                    it.remove();
                    if (player.getServer() != null) {
                        ServerPlayer host = player.getServer().getPlayerList().getPlayer(e.getKey());
                        if (host != null && !TaiyuanMechanics.isPossessed(host)) {
                            TaiyuanMechanics.releaseHostMute(host);
                        }
                    }
                }
            }
        }
        AddonRoundCleanup.releaseOwnedBodyFlags(player);
        AddonRoundCleanup.releaseOwnedCamera(player);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, MobEffects.INVISIBILITY, AddonRoundCleanup.OWNER_YOUHUN);
        player.removeEffect(XiaoyuEffects.HIDDEN);
        player.removeEffect(XiaoyuEffects.WRAITH);
        player.removeEffect(XiaoyuEffects.HELD);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.MOVE_BANED, AddonRoundCleanup.OWNER_YOUHUN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.SKILL_BANED, AddonRoundCleanup.OWNER_YOUHUN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(player, ModEffects.CHAT_BAN, AddonRoundCleanup.OWNER_YOUHUN);
    }

    /** 玩家断线时，若为游魂或正在被游魂附身的宿主，强制清理双边映射与附身状态。 */
    public static void onPlayerDisconnect(ServerPlayer player) {
        if (player == null) {
            return;
        }
        UUID id = player.getUUID();
        if (hasRoundState(player) || YouhunRoles.isYouhun(SREGameWorldComponent.KEY.get(player.level()), player)) {
            clear(player);
            YouhunRoleData yData = YouhunRoles.data(player);
            if (yData != null) {
                yData.setState(YouhunRoleData.State.WRAITH, 0);
                yData.sync();
            }
        }
        releaseOrphanedHolder(player, "hold_host_disconnect");
        HOLDING_BY.remove(id);
    }

    /** 宿主死亡时释放映射，避免游魂悬空或死后遗留语音配对/禁言。 */
    public static void onHostDeath(ServerPlayer host) {
        if (host == null) {
            return;
        }
        releaseOrphanedHolder(host, "hold_host_dead");
    }

    private static void releaseOrphanedHolder(ServerPlayer host, String reason) {
        UUID youhunId;
        synchronized (TaiyuanMechanics.HOST_LOCK) {
            youhunId = HOLDING_BY.remove(host.getUUID());
        }
        if (youhunId == null) {
            return;
        }
        TaiyuanMechanics.releaseHostMute(host);
        MinecraftServer server = host.getServer();
        if (server == null) {
            return;
        }
        ServerPlayer youhun = server.getPlayerList().getPlayer(youhunId);
        if (youhun != null) {
            YouhunRoleData yData = YouhunRoles.data(youhun);
            if (yData != null && yData.getState() == YouhunRoleData.State.HOLD
                    && !yData.isHostCorpse() && host.getUUID().equals(yData.getHost())) {
                die(youhun, yData, null, reason);
            } else {
                clear(youhun);
            }
        }
    }

    /**
     * 对局/停服清场入口：清理全部在线游魂与静态映射表。
     */
    public static void clearAll(MinecraftServer server) {
        if (server != null) {
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                if (hasRoundState(p)) {
                    clear(p);
                }
            }
        }
        clearRoundState();
    }

    /**
     * 该玩家身上还有没有游魂留下的对局内状态（用于对局结束的兜底清理判断）。
     *
     * <p>对局结束时职业已经被 Core 清掉，这时 {@code YouhunRoles.isYouhun} 是 false，
     * 只能靠"静态表里还有他"和"RoleData 还停在 HOLD"来认人。
     */
    public static boolean hasRoundState(ServerPlayer player) {
        if (player == null) {
            return false;
        }
        if (TARGET_CACHE.containsKey(player.getUUID())
                || WATCH.containsKey(player.getUUID())
                || HOLDING_BY.containsKey(player.getUUID())
                || HOLDING_BY.containsValue(player.getUUID())) {
            return true;
        }
        YouhunRoleData data = YouhunRoles.data(player);
        return data != null && data.getState() == YouhunRoleData.State.HOLD;
    }

    /**
     * 对局结束：把游魂的几张静态表全部清空。
     *
     * <p>⚠️ 这是 2026-10-24「对局结束后被附身玩家和太渊还在语音里」的根因之一：
     * {@code HOLDING_BY} 是 static，旧版的对局结束清理只处理太渊（{@code isTaiyuan} 为真的人），
     * 游魂那半边整段被跳过，于是宿主 → 游魂的映射留到下一局，
     * {@link TaiyuanMechanics#voicePartnerOf} 继续把两人当配对。
     */
    public static void clearRoundState() {
        TARGET_CACHE.clear();
        WATCH.clear();
        HOLDING_BY.clear();
    }
}
