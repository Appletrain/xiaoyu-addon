package net.xiaoyu.addon.item;

import com.habitrain.core.api.MatchRestStateApi;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.event.OnGameEnd;
import io.wifi.starrailexpress.event.OnGameStarted;
import io.wifi.starrailexpress.event.OnPlayerDeathWithKiller;
import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import org.agmas.harpymodloader.events.ModdedRoleRemoved;

import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

/**
 * 「文本技能」的聊天输入通道 —— 万法符与倒戈者的继承技能共用。
 */
public final class WanfaChatCast {

    private static final int TIMEOUT_TICKS = 20 * 30;

    private static final Map<UUID, Pending> PENDING = new ConcurrentHashMap<>();

    private record Pending(
            ServerLevel level,
            UUID roundId,
            SRERole role,
            Predicate<ServerPlayer> canCast,
            BiConsumer<ServerPlayer, String> onText,
            long expireAt) {
    }

    private WanfaChatCast() {
    }

    public static void expect(ServerPlayer caster, Predicate<ServerPlayer> canCast,
                              BiConsumer<ServerPlayer, String> onText, String promptKey) {
        if (caster == null || canCast == null || onText == null) {
            return;
        }
        ServerLevel level = caster.serverLevel();
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(level);
        UUID roundId = AddonRoundCleanup.roundId(level);
        SRERole role = game == null ? null : game.getRole(caster);
        if (game == null || !game.isRunning() || roundId == null || role == null
                || !PlayerParticipation.isActive(caster) || MatchRestStateApi.isResting(caster)) {
            return;
        }
        PENDING.put(caster.getUUID(), new Pending(
                level,
                roundId,
                role,
                canCast,
                onText,
                level.getGameTime() + TIMEOUT_TICKS));
        caster.displayClientMessage(
                Component.translatable(promptKey, 30).withStyle(ChatFormatting.YELLOW), false);
    }

    public static void clear() {
        PENDING.clear();
    }

    public static void register() {
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            if (handler.getPlayer() != null) {
                PENDING.remove(handler.getPlayer().getUUID());
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> clear());
        OnGameStarted.EVENT.register(level -> clear());
        OnGameEnd.EVENT.register((level, gameWorld) -> clear());
        OnPlayerDeathWithKiller.EVENT.register((victim, killer, reason) -> {
            if (victim != null) {
                PENDING.remove(victim.getUUID());
            }
        });
        ModdedRoleRemoved.EVENT.register((player, role) -> {
            if (player != null) {
                PENDING.remove(player.getUUID());
            }
        });
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            if (sender == null) {
                return true;
            }
            Pending pending = PENDING.remove(sender.getUUID());
            if (pending == null) {
                return true;
            }
            if (sender.level().getGameTime() > pending.expireAt()) {
                sender.displayClientMessage(
                        Component.translatable("message.xiaoyu.gao_xiaodi.talisman_text_timeout")
                                .withStyle(ChatFormatting.RED), true);
                return true;
            }
            String text = message.signedContent();
            if (text == null || text.isBlank()) {
                return true;
            }
            ServerLevel level = sender.serverLevel();
            SREGameWorldComponent game = SREGameWorldComponent.KEY.get(level);
            UUID liveRound = AddonRoundCleanup.roundId(level);
            if (sender.level() != pending.level()
                    || liveRound == null || !Objects.equals(pending.roundId(), liveRound)
                    || game == null || !game.isRunning()
                    || !Objects.equals(game.getRole(sender), pending.role())
                    || !PlayerParticipation.isActive(sender)
                    || MatchRestStateApi.isResting(sender)
                    || !pending.canCast().test(sender)) {
                return true;
            }
            pending.onText().accept(sender, text);
            return false;
        });
    }
}
