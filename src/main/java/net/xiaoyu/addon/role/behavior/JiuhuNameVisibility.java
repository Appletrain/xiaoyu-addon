package net.xiaoyu.addon.role.behavior;

import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.xiaoyu.addon.network.JiuhuNameVisibilityS2C;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 给每位客户端下发酒狐外观与名称显示所需的最小视图状态。 */
public final class JiuhuNameVisibility {

    private JiuhuNameVisibility() {
    }

    public static void register() {
        io.wifi.starrailexpress.event.OnGameStarted.EVENT.register(JiuhuNameVisibility::syncLevel);
        io.wifi.starrailexpress.event.OnGameEnd.EVENT.register((level, game) -> clearLevel(level));

        org.agmas.harpymodloader.events.ModdedRoleAssigned.EVENT.register((player, role) -> {
            if (player instanceof ServerPlayer serverPlayer) {
                syncLevel(serverPlayer.serverLevel());
            }
        });
        org.agmas.harpymodloader.events.ModdedRoleRemoved.EVENT.register((player, role) -> {
            if (player instanceof ServerPlayer serverPlayer) {
                syncLevel(serverPlayer.serverLevel());
            }
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                server.execute(() -> syncPlayer(handler.player)));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                syncLevel(handler.player.serverLevel()));
    }

    private static void syncLevel(ServerLevel level) {
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(level);
        List<ServerPlayer> players = level.players();
        List<UUID> foxIds = new ArrayList<>();
        if (game != null && game.isRunning()) {
            for (ServerPlayer target : players) {
                if (JiuhuRoles.isJiuhu(game, target)) {
                    foxIds.add(target.getUUID());
                }
            }
        }
        for (ServerPlayer viewer : players) {
            send(viewer, foxIds, shouldMaskNames(game, viewer) ? foxIds : List.of());
        }
    }

    private static void syncPlayer(ServerPlayer viewer) {
        ServerLevel level = viewer.serverLevel();
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(level);
        List<UUID> foxIds = new ArrayList<>();
        if (game != null && game.isRunning()) {
            for (ServerPlayer target : level.players()) {
                if (JiuhuRoles.isJiuhu(game, target)) {
                    foxIds.add(target.getUUID());
                }
            }
        }
        send(viewer, foxIds, shouldMaskNames(game, viewer) ? foxIds : List.of());
    }

    private static boolean shouldMaskNames(SREGameWorldComponent game, ServerPlayer viewer) {
        if (game == null || !game.isRunning()) {
            return false;
        }
        SRERole role = game.getRole(viewer);
        return role != null && !role.isVigilanteTeam()
                && (game.isKillerTeam(viewer) || role.isNeutrals());
    }

    private static void clearLevel(ServerLevel level) {
        for (ServerPlayer viewer : level.players()) {
            send(viewer, List.of(), List.of());
        }
    }

    private static void send(ServerPlayer viewer, List<UUID> foxIds, List<UUID> maskedNameIds) {
        ServerPlayNetworking.send(viewer, new JiuhuNameVisibilityS2C(foxIds, maskedNameIds));
    }
}
