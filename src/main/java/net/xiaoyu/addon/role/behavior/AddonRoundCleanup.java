package net.xiaoyu.addon.role.behavior;

import com.habitrain.core.api.EffectOwnershipApi;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSetCameraPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.Level;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.XiaoyuEffects;
import net.xiaoyu.addon.event.YaqiEvents;
import net.xiaoyu.addon.item.WanfaChatCast;
import net.xiaoyu.addon.item.WanfaTalismanCopiedItem;
import net.xiaoyu.addon.item.WanfaTalismanItem;
import org.agmas.noellesroles.init.ModEffects;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.xiaoyu.addon.role.action.JiuhuGomoku;
import net.xiaoyu.addon.role.action.JiuhuVoice;
import net.xiaoyu.addon.role.catalog.AddonRoles;
/**
 * 对局结束时的统一清扫与回合令牌管理。
 *
 * <p>共享 {@link MobEffect} 全部通过 {@link EffectOwnershipApi} 按本模组来源键释放；
 * {@code invisible}/{@code invulnerable}/{@code noPhysics}/相机仅还原由本模组标记过的玩家，
 * 并在确认有过进行中的对局之后才执行全量清扫，绝不在初始大厅空跑误伤休息区或其他系统状态。</p>
 */
public final class AddonRoundCleanup {

    /** xiaoyu 注册给 EffectOwnershipApi 的全部来源键。 */
    public static final String OWNER_FALSE_REALM = "xiaoyu:false_realm";
    public static final String OWNER_YAQI_BAN = "xiaoyu:yaqi_ban";
    public static final String OWNER_YAQI_MIST = "xiaoyu:yaqi_mist";
    public static final String OWNER_YAQI_ANIMAL = "xiaoyu:yaqi_animal";
    public static final String OWNER_TAIYUAN = "xiaoyu:taiyuan";
    public static final String OWNER_YOUHUN = "xiaoyu:youhun";
    public static final String OWNER_CHANGHONG_AURA = "xiaoyu:changhong_aura";
    public static final String OWNER_CHANGHONG_PASSIVE = "xiaoyu:changhong_passive";
    public static final String OWNER_BLESSING = "xiaoyu:blessing";
    public static final String OWNER_JIUHU_VOICE = "xiaoyu:jiuhu_voice";
    public static final String OWNER_JIUHU_VOICE_PREVIEW = "xiaoyu:jiuhu_voice_preview";

    private static final List<String> ALL_OWNERS = List.of(
            OWNER_FALSE_REALM, OWNER_YAQI_BAN, OWNER_YAQI_MIST, OWNER_YAQI_ANIMAL, OWNER_TAIYUAN, OWNER_YOUHUN,
            OWNER_CHANGHONG_AURA, OWNER_CHANGHONG_PASSIVE, OWNER_BLESSING,
            OWNER_JIUHU_VOICE, OWNER_JIUHU_VOICE_PREVIEW);

    private static final List<Holder<MobEffect>> SHARED_EFFECTS = List.of(
            ModEffects.MOVE_BANED, ModEffects.CHAT_BAN, ModEffects.SKILL_BANED,
            ModEffects.USED_BANED, ModEffects.INVENTORY_BANED,
            ModEffects.VOICE_SILENCE, ModEffects.VOICE_HELIUM,
            ModEffects.NOSTALGIST_BACKWORLD,
            MobEffects.INVISIBILITY, MobEffects.MOVEMENT_SPEED,
            MobEffects.JUMP, MobEffects.SLOW_FALLING, MobEffects.GLOWING, MobEffects.NIGHT_VISION,
            MobEffects.DARKNESS, MobEffects.BLINDNESS);

    private static final Map<ResourceKey<Level>, UUID> ROUND_IDS = new ConcurrentHashMap<>();
    private static final Set<UUID> BODY_FLAGS_OWNED = ConcurrentHashMap.newKeySet();
    private static final Set<UUID> CAMERA_OWNED = ConcurrentHashMap.newKeySet();

    private static boolean armed = false;
    private static boolean wasRunning = false;
    private static boolean serverStoppedRegistered = false;

    private AddonRoundCleanup() {
    }

    public static void registerLifecycle() {
        if (serverStoppedRegistered) {
            return;
        }
        serverStoppedRegistered = true;
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            ROUND_IDS.clear();
            BODY_FLAGS_OWNED.clear();
            CAMERA_OWNED.clear();
            JiuhuVoice.clearAllPreviews();
            armed = false;
            wasRunning = false;
        });
    }

    /** 新一局开始时为指定维度签发全新的唯一回合令牌。 */
    public static UUID beginRound(ServerLevel level) {
        if (level == null) {
            return null;
        }
        UUID id = UUID.randomUUID();
        ROUND_IDS.put(level.dimension(), id);
        return id;
    }

    /** 当前维度正在运行对局的唯一回合令牌；未运行则返回 {@code null}。 */
    public static UUID roundId(ServerLevel level) {
        if (level == null) {
            return null;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(level);
        if (game == null || !game.isRunning()) {
            return null;
        }
        return ROUND_IDS.computeIfAbsent(level.dimension(), ignored -> UUID.randomUUID());
    }

    public static void markBodyFlagsOwned(ServerPlayer player) {
        if (player != null) {
            BODY_FLAGS_OWNED.add(player.getUUID());
        }
    }

    public static void releaseOwnedBodyFlags(ServerPlayer player) {
        if (player != null && BODY_FLAGS_OWNED.remove(player.getUUID())) {
            player.setInvisible(false);
            player.setInvulnerable(false);
            player.noPhysics = false;
        }
    }

    public static void markCameraOwned(ServerPlayer player) {
        if (player != null) {
            CAMERA_OWNED.add(player.getUUID());
        }
    }

    public static void releaseOwnedCamera(ServerPlayer player) {
        if (player != null && CAMERA_OWNED.remove(player.getUUID()) && player.connection != null) {
            player.setCamera(player);
            player.connection.send(new ClientboundSetCameraPacket(player));
        }
    }

    public static void tick(MinecraftServer server, boolean running) {
        if (server == null) {
            return;
        }
        if (running) {
            if (!wasRunning) {
                for (ServerLevel lvl : server.getAllLevels()) {
                    SREGameWorldComponent gw = SREGameWorldComponent.KEY.get(lvl);
                    if (gw != null && gw.isRunning()) {
                        ROUND_IDS.computeIfAbsent(lvl.dimension(), ignored -> UUID.randomUUID());
                    } else {
                        ROUND_IDS.remove(lvl.dimension());
                    }
                }
                Traitors.reset(server);
            }
            wasRunning = true;
            armed = true;
            return;
        }
        wasRunning = false;
        if (armed) {
            armed = false;
            ROUND_IDS.clear();
            fullSweep(server);
        }
    }

    private static void fullSweep(MinecraftServer server) {
        FalseRealmManager.clearAll();
        WanfaChatCast.clear();
        Traitors.clear();
        WanyeBloodMechanic.clearDeaths();
        WanfaTalismanCopiedItem.clearCooldowns();
        WanfaTalismanItem.clearCopyCooldowns();
        YaqiEvents.clearRoundAnimals(server);
        SkinBorrow.restoreIfRoundOver(server, false);
        DisguiseNames.restoreIfRoundOver(server, false);
        JiuhuGomoku.clearAll(server);
        JiuhuMechanics.cleanupRoundEnd(server);
        JiuhuVoice.clearAllPreviews(server);
        TaiyuanMechanics.clearAll(server);
        YouhunMechanics.clearAll(server);

        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            AddonRoles.clearRoundState(player);
            stripRoundEffects(player);
            releaseOwnedBodyFlags(player);
            releaseOwnedCamera(player);
        }
        AddonRoles.clearAll();
        BODY_FLAGS_OWNED.clear();
        CAMERA_OWNED.clear();
        XiaoyuAddon.LOGGER.info("[xiaoyu] 对局结束全量清扫完成（玩家 {} 名）",
                server.getPlayerList().getPlayers().size());
    }

    /** 仅剥除本模组声明/专属的效果，绝不误删其他系统或核心休息区的共享效果。 */
    public static void stripRoundEffects(ServerPlayer player) {
        if (player == null) {
            return;
        }
        player.removeEffect(XiaoyuEffects.HIDDEN);
        player.removeEffect(XiaoyuEffects.WRAITH);
        player.removeEffect(XiaoyuEffects.HELD);
        for (Holder<MobEffect> eff : SHARED_EFFECTS) {
            for (String owner : ALL_OWNERS) {
                EffectOwnershipApi.releaseAndRemoveIfOwned(player, eff, owner);
            }
        }
    }
}
