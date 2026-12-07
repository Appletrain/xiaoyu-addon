package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.api.RoleMethodDispatcher;
import io.wifi.starrailexpress.cca.SREPlayerShopComponent;
import io.wifi.starrailexpress.game.GameConstants;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * 倒戈者做任务的金币按杀手侧发（2026-11-02 用户定案）。
 *
 * <p>官方 {@code RoleMethodDispatcher#callOnFinishQuest} 按角色对象分流：
 * <pre>
 * if (role.isInnocent() || role.isNeutrals())       → 本人拿 civilianTaskReward（默认 50）+ 连击奖励
 * else if (role.isKiller() &amp;&amp; 非中立)            → 场上每个杀手拿 killerTaskIncome（默认 5）
 * </pre>
 * 倒戈者走方案 B（保留原平民职业），角色对象仍是好人 ⇒ 走了第一支，每完成一个任务拿 50。
 * 用户要求「做任务给的金币和杀手一样」，所以在这里把「本人那一份」替换成固定的 25 金币
 * （2026-11-02 第一轮照抄 killerTaskIncome（默认 5）→ 用户改成 20 → 2026-11-03 改成 25）。
 *
 * <p>为什么写死 25 而不是继续读配置：这是「倒戈者」这一个状态的经济口径，和杀手的
 * {@code killerTaskIncome} 是两件事；服主改杀手收入时不该顺带改掉倒戈者。并列任务倍率照旧吃。
 * 也不再分给其他杀手（那些人的收入走他们自己的任务/击杀）。
 *
 * <p>为什么是 {@code @Redirect} 而不是 {@code @Inject(cancellable)}：本方法除了发钱，
 * 还要调 {@code ProgressionDataManager.onRoundQuestFinished} 与 {@code role.onFinishQuest}（角色自己的任务钩子），
 * 整段取消会把这两件一起吞掉。只改这一次 {@code addToBalance} 调用，其余流程原样保留。
 *
 * <p>注意：{@code star_rail_express} 5.0.0 将杀手分红的 {@code forEach} lambda 展开成了同方法内的普通 {@code for} 循环，
 * 方法体内共有两次 {@code addToBalance(I)V} 调用；必须显式限定 {@code ordinal = 0}，
 * 只拦截本人那一次，不误伤循环内给场上杀手发放的 {@code killerTaskIncome}。
 */
@Mixin(RoleMethodDispatcher.class)
public class TraitorTaskRewardMixin {

    /** 倒戈者每完成一个任务的收入（用户 2026-11-03 定案：20 → 25）。 */
    private static final int TRAITOR_TASK_INCOME = 25;

    @Redirect(method = "callOnFinishQuest(Lnet/minecraft/world/entity/player/Player;Ljava/lang/String;IZ)V",
            at = @At(value = "INVOKE",
                    target = "Lio/wifi/starrailexpress/cca/SREPlayerShopComponent;addToBalance(I)V",
                    ordinal = 0))
    private static void xiaoyu$traitorTaskIncome(SREPlayerShopComponent shop, int amount, Player player,
                                                 String quest, int taskStreak, boolean isParallelTask) {
        if (!(player instanceof ServerPlayer) || !Traitors.isTraitor(player)) {
            shop.addToBalance(amount);
            return;
        }
        float multiplier = isParallelTask ? GameConstants.PARALLEL_TASK_REWARD_MULTIPLIER : 1.0F;
        int income = (int) (TRAITOR_TASK_INCOME * multiplier);
        if (income > 0) {
            shop.addToBalance(income);
        }
    }
}
