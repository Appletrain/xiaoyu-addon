package net.xiaoyu.addon.event;

import com.habitrain.core.api.EffectOwnershipApi;
import com.habitrain.core.api.MatchRestStateApi;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.event.AllowPlayerDeath;
import io.wifi.starrailexpress.event.AllowPlayerDeathWithKiller;
import io.wifi.starrailexpress.event.OnPlayerDeath;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityWorldChangeEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.network.YaqiAnimalSyncPayload;
import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import net.xiaoyu.addon.role.state.AnimalForm;
import net.xiaoyu.addon.role.state.YaqiAnimalState;
import net.xiaoyu.addon.role.state.YaqiRoleData;
import net.xiaoyu.addon.role.catalog.YaqiRoles;

import java.util.Set;
import java.util.UUID;

/**
 * 妖姬的服务端事件。
 *
 * <h2>黑雾免死判定</h2>
 * <ol>
 * <li><b>黑雾形态</b>：**攻击者**位于妖姬 3 格内的阵亡一律免疫，
 * **纵火与巫毒除外**。</li>
 * </ol>
 *
 * <p>为什么用 {@code AllowPlayerDeathWithKiller} 而不是 {@code hurt()}：
 * 源 Mod 的击杀是 {@code GameMode.killPlayer()} → {@code setGameMode(SPECTATOR)}，
 * **完全不经过血量/伤害**（{@code GameMode.java:720}）。所以拦伤害是拦不住的，
 * 必须拦**阵亡**本身。这两个事件正是源 Mod 阵亡链路上的唯一权威判定点
 * （{@code GameMode.java:472/484}）。
 *
 * <p>⚠️ 关键副作用：事件只在**该玩家作为受害者**时触发，
 * 所以妖姬自己拿刀杀**完全不受影响** —— 用户明确要求「开技能后可以用刀杀人」。
 *
 * <p>⚠️ 黑雾只挡「有击杀者」的阵亡；无击杀者的纯环境阵亡（掉出列车、淹死等）
 * 不在需求范围内（需求说的是「免受攻击」），因此不拦。
 * 动物形态不拦截阵亡，被变形者仍可正常击杀。
 */
public final class YaqiEvents {

    /** 纵火相关死亡原因（用户要求：黑雾**无法免疫**纵火）。 */
    private static final ResourceLocation[] FIRE_REASONS = {
            GameConstants.DeathReasons.IGNITED,
            GameConstants.DeathReasons.FLAMETHROWER_BURNED,
    };

    private YaqiEvents() {
    }

    public static void register() {
        // ---------- 有击杀者：只处理黑雾 ----------
        // ⚠️ 2026-10-20 用户改定：**动物形态不再无敌** —— 被变成鸡/猪/猫/狗的玩家
        //    现在可以正常被杀死（原先是"任何来源都挡"）。这里只保留黑雾的免伤。
        AllowPlayerDeathWithKiller.EVENT.register((victim, killer, deathReason) -> {
            if (victim == null || victim.level() == null) {
                return true;
            }
            if (io.wifi.starrailexpress.api.role.RoleRuntime.inLobby()) {
                return true;   // 大厅不处理
            }

            // 黑雾形态：只挡「攻击者在 3 格内」的阵亡，且豁免纵火/巫毒
            if (isMistImmune(victim, killer, deathReason)) {
                XiaoyuAddon.LOGGER.debug("[妖姬] 黑雾免死: victim={} killer={} reason={}",
                        victim.getName().getString(),
                        killer == null ? "null" : killer.getName().getString(), deathReason);
                return false;
            }

            return true;
        });

        // ---------- 无击杀者：不挡任何死亡（黑雾按需求也不挡环境死亡） ----------
        AllowPlayerDeath.EVENT.register((player, deathReason) -> true);

        // ---------- 动物形态：禁止「使用道具」，但**允许开门** ----------
        // 为什么不用 USED_BANED：源 Mod 的 MobEffectKeyMixin 在 keyUse 上会连"对方块使用"
        // 一起压制（唯一特例是怀旧者的里世界），于是连门都开不了。
        // 这里改成**服务端拦截物品使用**：右键方块（开门/开箱）走的是 useItemOn，
        // 不会进这个回调；只有真正"使用手里的道具"（开枪/消耗品）才会被拦。
        net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide()) {
                return net.minecraft.world.InteractionResultHolder.pass(player.getItemInHand(hand));
            }
            if (YaqiAnimalState.isTransformed(player)) {
                if (player instanceof ServerPlayer sp) {
                    sp.displayClientMessage(
                            Component.translatable("message.xiaoyu.yaoji.animal_no_item"), true);
                }
                return net.minecraft.world.InteractionResultHolder.fail(player.getItemInHand(hand));
            }
            return net.minecraft.world.InteractionResultHolder.pass(player.getItemInHand(hand));
        });

        // ---------- 客户端点头像 → 变形请求 ----------
        ServerPlayNetworking.registerGlobalReceiver(
                net.xiaoyu.addon.network.YaqiTransformC2SPacket.ID,
                (payload, context) -> {
                    ServerPlayer sender = context.player();
                    // 网络线程 → 主线程：所有玩法逻辑必须在服务端主线程执行
                    context.server().execute(() -> handleTransformRequest(sender, payload.target()));
                });

        // ---------- 受害者死亡 / 退服 → 立即解除动物形态；重连上线 → 补同步活跃动物形态 ----------
        OnPlayerDeath.EVENT.register((victim, deathReason) -> {
            if (victim instanceof ServerPlayer sp && YaqiAnimalState.clear(sp.getUUID())) {
                clearAnimalBans(sp.getServer(), sp);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer sp = handler.getPlayer();
            if (YaqiAnimalState.clear(sp.getUUID())) {
                clearAnimalBans(server, sp);
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer joiner = handler.getPlayer();
            if (!YaqiAnimalState.isAnimal(joiner.getUUID())) {
                EffectOwnershipApi.releaseAndRemoveIfOwned(
                        joiner, org.agmas.noellesroles.init.ModEffects.VOICE_SILENCE, AddonRoundCleanup.OWNER_YAQI_BAN);
                EffectOwnershipApi.releaseAndRemoveIfOwned(
                        joiner, org.agmas.noellesroles.init.ModEffects.SKILL_BANED, AddonRoundCleanup.OWNER_YAQI_BAN);
                EffectOwnershipApi.releaseAndRemoveIfOwned(
                        joiner, org.agmas.noellesroles.init.ModEffects.INVENTORY_BANED, AddonRoundCleanup.OWNER_YAQI_BAN);
                EffectOwnershipApi.releaseAndRemoveIfOwned(
                        joiner, net.minecraft.world.effect.MobEffects.SLOW_FALLING, AddonRoundCleanup.OWNER_YAQI_ANIMAL);
            }
            syncActiveAnimalsTo(joiner);
        });
        ServerEntityWorldChangeEvents.AFTER_PLAYER_CHANGE_WORLD.register((player, origin, destination) -> {
            if (YaqiAnimalState.clear(player.getUUID())) {
                clearAnimalBans(player.getServer(), player);
            }
            syncActiveAnimalsTo(player);
        });

        XiaoyuAddon.LOGGER.info("[xiaoyu] 妖姬事件已注册（黑雾 3 格免死 / 点头像变形 / 动物形态可被击杀）");
    }

    /**
     * 黑雾免伤判定。
     *
     * <p>条件（全部满足才免）：
     * <ol>
     * <li>受害者是妖姬，且正在黑雾中；</li>
     * <li>有击杀者，且击杀者到受害者的距离 ≤ {@link YaqiRoleData#MIST_IMMUNITY_RADIUS}（3 格）
     * —— 用户澄清「3 格」指的是**攻击者的位置**；</li>
     * <li>死亡原因**不是**纵火、**不是**巫毒。</li>
     * </ol>
     */
    private static boolean isMistImmune(net.minecraft.world.entity.player.Player victim,
            net.minecraft.world.entity.player.Player killer,
            ResourceLocation deathReason) {
        if (killer == null) {
            return false;   // 黑雾只免「被攻击」，不免纯环境死亡
        }
        if (!(victim instanceof ServerPlayer serverVictim)) {
            return false;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(serverVictim.level());
        if (!YaqiRoles.isYaqi(game, serverVictim)) {
            return false;
        }
        YaqiRoleData data = YaqiRoles.data(serverVictim);
        if (data == null || !data.isMistActive()) {
            return false;
        }

        // 豁免 1：纵火
        for (ResourceLocation fire : FIRE_REASONS) {
            if (fire != null && fire.equals(deathReason)) {
                return false;
            }
        }
        // 豁免 2：巫毒
        if (GameConstants.DeathReasons.VOODOO.equals(deathReason)) {
            return false;
        }

        // 攻击者必须在 3 格内 —— 注意这个**反向**语义（用户 2026-10-16 明确澄清）：
        //   距离 <= 3 格  -> 返回 true -> 取消阵亡（免伤生效）
        //   距离 >  3 格  -> 返回 false -> 妖姬照常阵亡
        // 也就是说「一个玩家在 3 格之外用枪击中妖姬，妖姬还是会死」，这是**预期行为**。
        //
        // 用距离平方比较（distanceToSqr）避免开方；半径读常量，改数值只改一处。
        // 判据是**攻击者的位置**（用户原话），不是子弹/伤害发生点。
        double radius = YaqiRoleData.MIST_IMMUNITY_RADIUS;
        return killer.distanceToSqr(victim) <= radius * radius;
    }

    /**
     * 处理「妖姬在背包里点了某玩家头像」的请求 —— **服务端权威校验**。
     *
     * <p>客户端说的任何东西都不被信任：这里重新验证身份、对局、目标、冷却。
     */
    private static void handleTransformRequest(ServerPlayer sender, UUID targetId) {
        if (sender == null || targetId == null || AddonRoundCleanup.roundId(sender.serverLevel()) == null) {
            return;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sender.level());
        if (game == null || !game.isRunning() || !YaqiRoles.isYaqi(game, sender)
                || !PlayerParticipation.isActive(sender) || MatchRestStateApi.isResting(sender)) {
            return;   // 不是存活非休息区妖姬 / 对局未进行：静默忽略
        }
        if (sender.hasEffect(org.agmas.noellesroles.init.ModEffects.SKILL_BANED)
                || sender.hasEffect(org.agmas.noellesroles.init.ModEffects.SKILL_FREEZED)
                || sender.hasEffect(org.agmas.noellesroles.init.ModEffects.SAFE_TIME)) {
            return;
        }
        if (io.wifi.starrailexpress.api.TargetSelectionFilter.isServerTargetBlocked(sender, targetId)
                || com.habitrain.core.api.role.v2.SkillTargetGuardApi.isServerTargetBlocked(sender, targetId)) {
            return;
        }
        YaqiRoleData data = YaqiRoles.data(sender);
        if (data == null) {
            return;
        }
        if (!data.isTransformReady()) {
            // 冷却中**不再发聊天提示**（用户 2026-10-19：改成头像上的灰白读条）。
            // 客户端 YaqiPlayerHeadWidget 已经用 RoleData 同步下来的剩余 tick 画读条 + 秒数，
            // 这里静默拒绝即可 —— 服务端仍然是权威校验，不走客户端那套。
            return;
        }

        ServerPlayer target = sender.server.getPlayerList().getPlayer(targetId);
        if (target == null || target == sender || target.level() != sender.level()) {
            return;
        }
        if (!YaqiAnimalState.isEligibleTarget(target)) {
            return;
        }

        // 施加 / 刷新变形（重复变 = 重新随机物种 + 重置 20 秒）
        YaqiAnimalState.Entry previous = YaqiAnimalState.get(target.getUUID());
        AnimalForm form = YaqiAnimalState.apply(target, sender.getRandom());
        if (previous != null && previous.form() == AnimalForm.CHICKEN && form != AnimalForm.CHICKEN) {
            clearChickenSlowFalling(target);
        }
        data.startTransformCooldown();
        data.sync();

        // 广播给所有人：客户端据此渲染动物模型
        broadcastAnimal(sender.server, target.getUUID(), form);

        // 给受害者的限制效果（禁麦 / 禁技能 / 禁物品栏），时长 = 变形时长
        applyAnimalBans(target);

        target.displayClientMessage(
                Component.translatable("message.xiaoyu.yaoji.transform_victim", form.displayName()), true);
        sender.displayClientMessage(
                Component.translatable("message.xiaoyu.yaoji.transform_caster",
                        target.getName(), form.displayName()), true);

        XiaoyuAddon.LOGGER.info("[妖姬·变形] caster={} target={} form={} 持续={}tick",
                sender.getName().getString(), target.getName().getString(), form,
                YaqiRoleData.ANIMAL_DURATION_TICKS);
    }

    /**
     * 给动物形态的玩家维护限制效果，并在鸡形态时施加缓降。
     *
     * <p>用源 Mod 自己的效果（不要自己造）：
     * <ul>
     * <li>{@code ModEffects.VOICE_SILENCE} —— 无法开麦；</li>
     * <li>{@code ModEffects.SKILL_BANED} —— 无法使用技能；</li>
     * <li>{@code ModEffects.INVENTORY_BANED} —— 无法使用物品栏道具。</li>
     * </ul>
     *
     * <p>时长给「变形时长 + 一点余量」，让效果由服务端自然过期；
     * 变形提前结束时 {@link #clearAnimalBans} 会主动撤掉。
     */
    public static void applyAnimalBans(ServerPlayer target) {
        int ticks = YaqiRoleData.ANIMAL_DURATION_TICKS + 20;
        ensureAnimalEffect(target, org.agmas.noellesroles.init.ModEffects.VOICE_SILENCE,
                AddonRoundCleanup.OWNER_YAQI_BAN, ticks);
        ensureAnimalEffect(target, org.agmas.noellesroles.init.ModEffects.SKILL_BANED,
                AddonRoundCleanup.OWNER_YAQI_BAN, ticks);
        ensureAnimalEffect(target, org.agmas.noellesroles.init.ModEffects.INVENTORY_BANED,
                AddonRoundCleanup.OWNER_YAQI_BAN, ticks);

        YaqiAnimalState.Entry entry = YaqiAnimalState.get(target.getUUID());
        if (entry != null && entry.form() == AnimalForm.CHICKEN) {
            ensureAnimalEffect(target, net.minecraft.world.effect.MobEffects.SLOW_FALLING,
                    AddonRoundCleanup.OWNER_YAQI_ANIMAL, ticks);
        }
    }

    private static void ensureAnimalEffect(ServerPlayer target,
            net.minecraft.core.Holder<net.minecraft.world.effect.MobEffect> effect,
            String owner, int ticks) {
        boolean alreadyOwned = EffectOwnershipApi.isClaimedBy(target.getUUID(), effect, owner);
        net.minecraft.world.effect.MobEffectInstance current = target.getEffect(effect);
        if (current != null && !alreadyOwned) {
            return;
        }
        if (current == null || current.getDuration() < 20) {
            target.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                    effect, ticks, 0, false, false, true));
            EffectOwnershipApi.claim(target, effect, owner);
        }
    }

    /** 仅释放并撤除本系统施加的动物形态限制效果，并广播解除同步。 */
    public static void clearAnimalBans(MinecraftServer server, ServerPlayer target) {
        EffectOwnershipApi.releaseAndRemoveIfOwned(
                target, org.agmas.noellesroles.init.ModEffects.VOICE_SILENCE, AddonRoundCleanup.OWNER_YAQI_BAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(
                target, org.agmas.noellesroles.init.ModEffects.SKILL_BANED, AddonRoundCleanup.OWNER_YAQI_BAN);
        EffectOwnershipApi.releaseAndRemoveIfOwned(
                target, org.agmas.noellesroles.init.ModEffects.INVENTORY_BANED, AddonRoundCleanup.OWNER_YAQI_BAN);
        clearChickenSlowFalling(target);
        broadcastAnimalCleared(server, target.getUUID());
    }

    private static void clearChickenSlowFalling(ServerPlayer target) {
        EffectOwnershipApi.releaseAndRemoveIfOwned(
                target, net.minecraft.world.effect.MobEffects.SLOW_FALLING, AddonRoundCleanup.OWNER_YAQI_ANIMAL);
    }

    /** 向刚进入或切回目标维度的玩家补发同维度的活跃动物形态。 */
    private static void syncActiveAnimalsTo(ServerPlayer viewer) {
        if (viewer == null || viewer.level() == null) {
            return;
        }
        ResourceKey<Level> viewerDim = viewer.level().dimension();
        for (UUID activeId : YaqiAnimalState.activeIds()) {
            YaqiAnimalState.Entry entry = YaqiAnimalState.get(activeId);
            if (entry != null && viewerDim.equals(entry.dimension())) {
                ServerPlayNetworking.send(viewer, YaqiAnimalSyncPayload.of(activeId, entry.form()));
            }
        }
    }

    /** 广播「某玩家变成了某种动物」（仅推送给同维度在线玩家）。 */
    public static void broadcastAnimal(MinecraftServer server, UUID player, AnimalForm form) {
        if (server == null) {
            return;
        }
        YaqiAnimalState.Entry entry = YaqiAnimalState.get(player);
        ResourceKey<Level> targetDim = entry == null ? null : entry.dimension();
        YaqiAnimalSyncPayload payload = YaqiAnimalSyncPayload.of(player, form);
        for (ServerPlayer receiver : server.getPlayerList().getPlayers()) {
            if (targetDim == null || targetDim.equals(receiver.level().dimension())) {
                ServerPlayNetworking.send(receiver, payload);
            }
        }
    }

    /** 广播「某玩家恢复人形」。 */
    public static void broadcastAnimalCleared(MinecraftServer server, UUID player) {
        if (server == null) {
            return;
        }
        YaqiAnimalSyncPayload payload = YaqiAnimalSyncPayload.cleared(player);
        for (ServerPlayer receiver : server.getPlayerList().getPlayers()) {
            ServerPlayNetworking.send(receiver, payload);
        }
    }

    /**
     * 每 tick 推进变形状态并对**结束**的受害者做收尾（撤限制效果 + 广播解除）。
     *
     * <p>由 {@link AddonEvents} 的全局 server tick 调用。
     */
    public static void tickAnimals(MinecraftServer server) {
        if (YaqiAnimalState.size() == 0) {
            return;
        }
        Set<UUID> ended = YaqiAnimalState.tick(server);
        for (UUID uuid : YaqiAnimalState.activeIds()) {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player != null) {
                applyAnimalBans(player);
            }
        }
        for (UUID uuid : ended) {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player != null) {
                clearAnimalBans(server, player);
                player.displayClientMessage(
                        Component.translatable("message.xiaoyu.yaoji.animal_end"), true);
            } else {
                broadcastAnimalCleared(server, uuid);
            }
        }
    }

    /**
     * 对局结束：把所有还处在动物形态的受害者一次性还原。
     *
     * <p>2026-10-24 用户实测「很多效果结束对局还会残留」：变形的三个限制效果
     * （{@code VOICE_SILENCE} / {@code SKILL_BANED} / {@code INVENTORY_BANED}）时长是
     * 「变形时长 + 20tick」，对局在变形中途结束时没人撤 → 带着禁麦/禁技能/禁背包进大厅，
     * 客户端也还画着动物模型（解除包从来没发过）。
     *
     * <p>这里对每个仍在表里的受害者：在线就撤效果 + 广播解除，离线也要广播（否则其他客户端
     * 的静态表会一直认为他是动物），最后清空服务端表。
     */
    public static void clearRoundAnimals(MinecraftServer server) {
        if (server == null || YaqiAnimalState.size() == 0) {
            return;
        }
        Set<UUID> active = YaqiAnimalState.activeIds();
        for (UUID uuid : active) {
            ServerPlayer player = server.getPlayerList().getPlayer(uuid);
            if (player != null) {
                clearAnimalBans(server, player);
            } else {
                broadcastAnimalCleared(server, uuid);
            }
        }
        YaqiAnimalState.clearAll();
        XiaoyuAddon.LOGGER.info("[妖姬·变形] 对局结束，已还原 {} 名变形者", active.size());
    }
}
