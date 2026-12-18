package net.xiaoyu.addon;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.api.WorldInteractionRules;
import io.wifi.starrailexpress.api.GameMode;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.event.ForceDeathContext;
import net.xiaoyu.addon.event.ExternalDeaths;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerTaskComponent;
import io.wifi.starrailexpress.cca.SREPlayerTaskComponent.Task;
import io.wifi.starrailexpress.contract.client.PlayerDimensionsAndRenderApi;
import io.wifi.starrailexpress.contract.economy.QuestEvents;
import io.wifi.starrailexpress.contract.match.PlayerRuleEvents;
import io.wifi.starrailexpress.game.GameConstants;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import net.xiaoyu.addon.role.behavior.Traitors;
import net.xiaoyu.addon.role.behavior.YouhunMechanics;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;
import java.util.UUID;
import java.util.function.UnaryOperator;

public final class XiaoyuGameRules {
    private static UnaryOperator<SRERole> display = UnaryOperator.identity();

    public static void installDisplay(UnaryOperator<SRERole> formatter) { display = formatter; }

    static void register() {
        WorldInteractionRules.registerPrivateVoice(TaiyuanMechanics::voicePartnerOf, (sender, receiver) -> {
            UUID from = TaiyuanMechanics.voicePartnerOf(sender);
            UUID to = TaiyuanMechanics.voicePartnerOf(receiver);
            if (from == null && to == null) return null;
            if (receiver.getUUID().equals(from) || sender.getUUID().equals(to)) return false;
            if (TaiyuanMechanics.isPossessing(receiver) && !PlayerParticipation.isActive(sender)) return true;
            if (TaiyuanMechanics.isPossessing(sender) && !PlayerParticipation.isActive(receiver)) return true;
            if (from != null) return true;
            return null;
        });
        org.agmas.noellesroles.init.XiaoNaoHandler.registerReason(net.xiaoyu.addon.item.SanzhenSwordItem.DEATH_REASON);
        GameMode.registerDeathScope(new GameMode.DeathScope() {
            @Override public void enter(Player victim, boolean forced) { ForceDeathContext.push(victim, forced); }
            @Override public void exit() { ForceDeathContext.pop(); }
        });
        WorldInteractionRules.registerExternalDeath(ExternalDeaths::routeHuang);
        WorldInteractionRules.registerExternalDeath(ExternalDeaths::routeJiuhu);
        WorldInteractionRules.registerExternalDeath(ExternalDeaths::routeTaiyuan);
        WorldInteractionRules.registerUntargetable(entity -> entity instanceof Player player
                && player.hasEffect(XiaoyuEffects.HIDDEN)
                && (!player.hasEffect(XiaoyuEffects.WRAITH) || player.hasEffect(XiaoyuEffects.HELD)));
        SREGameWorldComponent.registerAllegiance(new SREGameWorldComponent.Allegiance() {
            public boolean converted(Level world, UUID id) {
                return world.isClientSide() ? Traitors.onClient(id) : Traitors.isTraitor(id);
            }
            public SRERole display(SRERole role) { return display.apply(role); }
        });
        PlayerRuleEvents.FULL_MOOD.register(Traitors::isTraitor);
        PlayerRuleEvents.COUNTS_AS_ALIVE.register(TaiyuanMechanics::isPossessingBody);
        PlayerRuleEvents.HIDE_FROM.register((target, viewer) -> target.hasEffect(XiaoyuEffects.HIDDEN)
                && !(viewer != null && viewer.isCreative() && viewer.hasPermissions(2)));
        PlayerRuleEvents.ALLOW_PICKUP.register((player, stack) -> !(player instanceof ServerPlayer server)
                || (!TaiyuanMechanics.isPossessingBody(server) && !YouhunMechanics.isHoldingBody(server)));
        PlayerDimensionsAndRenderApi.DIMENSIONS.register((player, pose, dimensions) -> JiuhuRoles.isJiuhu(player)
                ? dimensions.withEyeHeight(JiuhuRoles.JIUHU_EYE_HEIGHT) : dimensions);
        QuestEvents.ADJUST_REWARD.register((player, task, amount, parallel) ->
                player instanceof ServerPlayer && Traitors.isTraitor(player)
                        ? (int) (25 * (parallel ? GameConstants.PARALLEL_TASK_REWARD_MULTIPLIER : 1f)) : amount);
        SREPlayerTaskComponent.registerTaskBias((player, active, disabled) -> {
            if (!(player instanceof ServerPlayer server) || !JiuhuRoles.isJiuhu(server)
                    || server.getRandom().nextFloat() >= .5f) return null;
            boolean eat = !active.contains(Task.EAT) && (disabled == null || !disabled.contains(Task.EAT.name()));
            boolean drink = !active.contains(Task.DRINK) && (disabled == null || !disabled.contains(Task.DRINK.name()));
            if (eat && drink) return server.getRandom().nextBoolean() ? Task.EAT : Task.DRINK;
            return eat ? Task.EAT : drink ? Task.DRINK : null;
        });
    }
}
