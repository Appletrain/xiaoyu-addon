package net.xiaoyu.addon.role.behavior;

import io.wifi.starrailexpress.contract.economy.EconomyEvents.LedgerCategory;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.event.OnPlayerDeathWithKiller;
import io.wifi.starrailexpress.event.ShouldGiveKillerBalance;
import io.wifi.starrailexpress.util.TrueFalseResult;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 倒戈者的击杀金币（2026-11-03 用户要求：每击杀一名玩家 +25）。
 *
 * <p>为什么不能直接用官方那条「杀手击杀奖励」：
 * <ul>
 *   <li>官方在 {@code GameMode#killPlayer} 里靠 {@code shouldGiveKillerBalance} 判断，
 *       默认实现读的是<b>角色对象</b>的 {@code canEarnKillerCoinAwardsFromKills()}，
 *       而这个字段在 {@code SRERole} 构造器里是 {@code canUseKiller && !isInnocent && !isNeutrals}。
 *       倒戈者走的是方案 B（保留原职业），角色层面仍是好人 ⇒ 官方永远不发这份钱。</li>
 *   <li>金额也不受我们控制：官方发的是 {@code OnGiveKillerBalance} 事件结果 +
 *       {@code SREConfig.moneyPerKill}。用户要的是固定 25，所以整段跳过、由这里自己发。</li>
 * </ul>
 *
 * <p>做法：{@link ShouldGiveKillerBalance} 对倒戈者返回 {@link TrueFalseResult#FALSE}
 * （官方那段 addToBalance 不执行），再在 {@link OnPlayerDeathWithKiller} 里自己加 25。
 * 两个事件都在官方发钱那段之前触发（{@code GameMode.java:738/740} vs 758-773），
 * 所以不会出现「官方发一次、我们再发一次」。
 */
public final class TraitorKillReward {
    private static final Logger LOGGER = LoggerFactory.getLogger("xiaoyu");

    /** 倒戈者每击杀一名玩家获得的金币（用户定案 2026-11-03）。 */
    public static final int KILL_INCOME = 25;

    private TraitorKillReward() {
    }

    public static void register() {
        ShouldGiveKillerBalance.EVENT.register((victim, killer, deathReason) ->
                killer instanceof ServerPlayer sp && Traitors.isTraitor(sp)
                        ? TrueFalseResult.FALSE
                        : TrueFalseResult.PASS);

        OnPlayerDeathWithKiller.EVENT.register((victim, killer, deathReason) -> {
            if (!(killer instanceof ServerPlayer sp) || !Traitors.isTraitor(sp)) {
                return;
            }
            if (victim == killer) {
                return;
            }
            // 回合结束后的收尾伤害不该进钱包（结算画面里点杀人也会走这条链）。
            if (!SREGameWorldComponent.KEY.get(sp.level()).isRunning()) {
                return;
            }
            SREPlayerShopComponent.KEY.get(sp).award(KILL_INCOME, LedgerCategory.MODIFIER_EFFECT);
            LOGGER.info("[荒] 倒戈者击杀 +{} 金币：killer={} victim={}", KILL_INCOME,
                    sp.getName().getString(), victim.getName().getString());
        });
    }
}
