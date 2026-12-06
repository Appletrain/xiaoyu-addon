package net.xiaoyu.addon.role.action;

import com.habitrain.core.api.EffectOwnershipApi;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import org.agmas.noellesroles.init.ModEffects;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;
import net.xiaoyu.addon.role.state.JiuhuRoleData;
/**
 * 酒狐的「变声器」技能 —— 只挂药水效果，真正的变调在听者客户端的 SVC 插件里做。
 *
 * <h2>为什么只是挂一个药水效果</h2>
 * 官方（变声怪杰）那套变声的完整链路是：服务端给玩家 {@code addEffect(VOICE_HELIUM, ...)}
 * → {@code VoiceEffectSync} 每 10 tick 把效果广播给其他玩家 → 听者客户端的
 * {@code VoiceExtraEffectsPlugin} 在 SVC 的 PCM 回调里做 WSOLA 变调。
 * 也就是说**我们只负责挂效果**，音频处理是官方插件做的。
 *
 * <p>氦气效果的倍率是 {@code 1.3 + (level-1) * 0.25}（见 {@code VoiceExtraEffectsPlugin#heliumTransform}），
 * 1 级 ≈ 1.30、2 级 ≈ 1.55、3 级 ≈ 1.80。共振峰会被动跟着基频一起上移，
 * 这正是「变幼、变软」的来源；再往上就会开始像花栗鼠。
 *
 * <p>局限：只影响**真人语音**（SVC 麦克风），不影响我们那 25 条预录台词。
 *
 * <p>键位：技能列表里排在五子棋后面，官方 Y（{@code key.noellesroles.next_ability}）切过来，
 * G（{@code key.noellesroles.ability}）按一下换档：1 → 2 → 3 → 关 → 1。
 */
public final class JiuhuVoice {

    private JiuhuVoice() {
    }

    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 5;

    /** 技能循环用的档位：再高就成花栗鼠了，不放进循环。 */
    public static final int CYCLE_MAX_LEVEL = 3;

    /** 刷新间隔：效果只挂 6.5 秒，每 5 秒补一次，死亡/退服后自然过期。 */
    public static final int REFRESH_TICKS = 100;
    public static final int EFFECT_TICKS = 130;

    private record PreviewState(int level, @Nullable MobEffectInstance previousExternal, long startedTick) {
    }

    /** OP2 调试试听档位（绝不写回 JiuhuRoleData#voiceUnlocked 或污染酒狐真实档位）。 */
    private static final Map<UUID, PreviewState> PREVIEW_LEVELS = new ConcurrentHashMap<>();

    /** 与官方 heliumTransform 一致的倍率换算，方便在提示里写出来。 */
    public static float ratioFor(int level) {
        return 1.3F + (level - 1) * 0.25F;
    }

    /** 按玩家自己的档位挂一次效果；0 档视为关闭。 */
    public static void apply(ServerPlayer target) {
        JiuhuRoleData data = JiuhuRoles.data(target);
        int level = data == null ? 2 : data.getVoiceLevel();
        apply(target, level);
    }

    /** 给目标挂一次变声效果（level 1 → amplifier 0）。level ≤ 0 表示关掉。 */
    public static void apply(ServerPlayer target, int level) {
        if (level <= 0) {
            clear(target);
            return;
        }
        applyOwned(target, level, AddonRoundCleanup.OWNER_JIUHU_VOICE);
    }

    private static void applyOwned(ServerPlayer target, int level, String ownerKey) {
        if (target == null) {
            return;
        }
        int clamped = Math.max(MIN_LEVEL, Math.min(MAX_LEVEL, level));
        EffectOwnershipApi.claim(target, ModEffects.VOICE_HELIUM, ownerKey);
        // 无粒子、无图标：玩家只能靠听，别在物品栏里挂一个药水图标
        target.addEffect(ModEffects.of(
                ModEffects.VOICE_HELIUM,
                EFFECT_TICKS, clamped - 1, false, false, false));
    }

    /** 仅当 VOICE_HELIUM 属于正常酒狐变声且无其他系统占用时移除。 */
    public static void clear(ServerPlayer target) {
        if (target == null) {
            return;
        }
        EffectOwnershipApi.releaseAndRemoveIfOwned(
                target, ModEffects.VOICE_HELIUM, AddonRoundCleanup.OWNER_JIUHU_VOICE);
    }

    /** OP2 调试试听：仅对本人临时施加变声效果，不写 {@code voiceUnlocked}，也不改真实档位。 */
    public static void startPreview(ServerPlayer player, int level) {
        if (player == null) {
            return;
        }
        int clamped = Math.max(MIN_LEVEL, Math.min(MAX_LEVEL, level));
        PreviewState existingPreview = PREVIEW_LEVELS.get(player.getUUID());
        MobEffectInstance previousExternal = existingPreview != null ? existingPreview.previousExternal() : null;
        long startedTick = existingPreview != null ? existingPreview.startedTick() : player.level().getGameTime();
        if (existingPreview == null) {
            MobEffectInstance current = player.getEffect(ModEffects.VOICE_HELIUM);
            if (current != null && hasExternalVoiceSource(player.getUUID())) {
                previousExternal = new MobEffectInstance(current);
            }
        }
        PREVIEW_LEVELS.put(player.getUUID(), new PreviewState(clamped, previousExternal, startedTick));
        applyOwned(player, clamped, AddonRoundCleanup.OWNER_JIUHU_VOICE_PREVIEW);
    }

    private static boolean hasExternalVoiceSource(UUID playerId) {
        Set<String> sources = EffectOwnershipApi.getSources(playerId, ModEffects.VOICE_HELIUM);
        if (sources.isEmpty()) {
            return true;
        }
        for (String source : sources) {
            if (!AddonRoundCleanup.OWNER_JIUHU_VOICE.equals(source)
                    && !AddonRoundCleanup.OWNER_JIUHU_VOICE_PREVIEW.equals(source)) {
                return true;
            }
        }
        return false;
    }

    /** 结束 OP2 调试试听；优先恢复试听前的外部效果或合法酒狐原本档位。 */
    public static void stopPreview(ServerPlayer player) {
        if (player == null) {
            return;
        }
        PreviewState prev = PREVIEW_LEVELS.remove(player.getUUID());
        EffectOwnershipApi.releaseAndRemoveIfOwned(
                player, ModEffects.VOICE_HELIUM, AddonRoundCleanup.OWNER_JIUHU_VOICE_PREVIEW);

        JiuhuRoleData data = JiuhuRoles.data(player);
        if (JiuhuRoles.isJiuhu(player) && player.isAlive() && !player.isSpectator()
                && data != null && data.isVoiceUnlocked() && data.getVoiceLevel() > 0) {
            apply(player, data.getVoiceLevel());
            return;
        }
        if (prev != null && prev.previousExternal() != null && !player.hasEffect(ModEffects.VOICE_HELIUM)) {
            MobEffectInstance prior = prev.previousExternal();
            int elapsed = (int) Math.max(0L, player.level().getGameTime() - prev.startedTick());
            int remaining = prior.isInfiniteDuration() ? -1 : prior.getDuration() - elapsed;
            if (remaining == -1 || remaining > 0) {
                player.addEffect(new MobEffectInstance(
                        prior.getEffect(), remaining, prior.getAmplifier(),
                        prior.isAmbient(), prior.isVisible(), prior.showIcon()));
            }
        }
    }

    public static void clearPreview(UUID playerId) {
        if (playerId != null) {
            PREVIEW_LEVELS.remove(playerId);
            EffectOwnershipApi.releaseIfClaimed(
                    playerId, ModEffects.VOICE_HELIUM, AddonRoundCleanup.OWNER_JIUHU_VOICE_PREVIEW);
        }
    }

    public static void clearAllPreviews() {
        clearAllPreviews(null);
    }

    public static void clearAllPreviews(@Nullable MinecraftServer server) {
        if (server != null && !PREVIEW_LEVELS.isEmpty()) {
            for (UUID playerId : List.copyOf(PREVIEW_LEVELS.keySet())) {
                ServerPlayer player = server.getPlayerList().getPlayer(playerId);
                if (player != null) {
                    stopPreview(player);
                } else {
                    clearPreview(playerId);
                }
            }
        }
        PREVIEW_LEVELS.clear();
    }

    /**
     * G 键：在 1 → 2 → 3 → 关 之间循环，并把档位写回角色数据。
     *
     * @return 新的档位（0 = 关）
     */
    public static int cycle(ServerPlayer player) {
        JiuhuRoleData data = JiuhuRoles.data(player);
        if (data == null) {
            return 0;
        }
        int current = data.getVoiceLevel();
        int next;
        if (current <= 0) {
            next = MIN_LEVEL;
        } else if (current >= CYCLE_MAX_LEVEL) {
            next = 0;
        } else {
            next = current + 1;
        }
        data.setVoiceLevel(next);
        data.sync();
        if (next <= 0) {
            clear(player);
            player.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.voice_off"), true);
        } else {
            apply(player, next);
            player.displayClientMessage(Component.translatable("message.xiaoyu.jiuhu.voice_level",
                    Component.literal(String.valueOf(next)),
                    Component.literal(String.format("%.2f", ratioFor(next)))), true);
        }
        return next;
    }

    /** 每 5 秒给场上所有活着的酒狐补一次效果；0 档的玩家顺手清掉残留。 */
    public static void tick(MinecraftServer server) {
        if (server.getTickCount() % REFRESH_TICKS != 0) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            PreviewState preview = PREVIEW_LEVELS.get(player.getUUID());
            if (preview != null) {
                if (player.isAlive()) {
                    applyOwned(player, preview.level(), AddonRoundCleanup.OWNER_JIUHU_VOICE_PREVIEW);
                } else {
                    stopPreview(player);
                }
                continue;
            }
            if (!player.isAlive() || player.isSpectator()) {
                continue;
            }
            if (!JiuhuRoles.isJiuhu(player)) {
                continue;
            }
            JiuhuRoleData data = JiuhuRoles.data(player);
            // 没赢过棋就还没拿到变声器（小鱼 m03099）；顺手把可能残留的效果清掉。
            if (data == null || !data.isVoiceUnlocked()) {
                clear(player);
                continue;
            }
            apply(player);
        }
    }
}
