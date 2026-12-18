package net.xiaoyu.addon.item;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import io.wifi.starrailexpress.content.item.api.SREItemProperties.DropRevolverWhenDead;
import io.wifi.starrailexpress.content.item.api.SREItemProperties.LeftClickKillable;
import io.wifi.starrailexpress.game.GameUtils;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.SwordItem;
import net.minecraft.world.item.Tiers;
import net.xiaoyu.addon.XiaoyuAddon;
import org.agmas.noellesroles.init.ModEffects;

/**
 * 三真剑 —— 高小弟的开局武器（2026-10-31 用户定案：「物品的机制就用绯想之剑」）。
 *
 * <p>实现照抄官方 {@code org.agmas.noellesroles.content.item.ScarletPerceptionSwordItem}
 * （绯想之剑），只换音效与刀面材质：
 * <ul>
 * <li>{@link #onTryHurt} 里判满蓄力、扣枪械同款冷却、{@link GameUtils#killPlayer} 直接判死；</li>
 * <li>{@link #onServerAttack} 返回 {@code true}，把原版近战结算让回给 vanilla
 * （此时目标已判死，原版那一下打在旁观者身上不会二次生效）——官方同款写法，别改成 false，
 * 否则 `ServerPlayerEntityMixin` 会在我们判死之后 `ci.cancel()`，看起来是「砍了不掉血」的怪现象。</li>
 * </ul>
 *
 * <p><b>阵亡掉落（2026-11-02 用户要求）</b>：和绯想之剑一样实现
 * {@link DropRevolverWhenDead} —— 官方 {@code NRDeathEvents} 的 {@code OnPlayerDeath}
 * 会把它从背包里清掉并换成一把左轮掉在地上。之前漏了这个接口，所以「高小弟死了不掉枪」；
 * 这不是死因、也不是阵营的问题，纯粹是物品没进官方那张掉落名单。
 *
 * <p>误杀平民的惩罚不用自己写：判死走的是官方 {@code killPlayer}，
 * 阵营判定会把「好人杀好人」转成凶手判死（`shot_innocent`）。
 *
 * <p><b>小脑惩罚（2026-11-01 修）</b>：死因必须让
 * {@code XiaoNaoHandler.isXiaoNaoReason} 认可，否则它直接跳过、警长误杀好人可以免罚。
 * 原先是物品 id（path = {@code sanzhen_sword}）落在硬白名单外 —— 这就是「高小弟没有小脑惩罚」的根因。
 * 现在仍用我们自己的死因 {@link #DEATH_REASON}（尸体提示才显示「三真剑」而不是别人的武器），
 * 由 {@code XiaoNaoWhitelistMixin} 把这一个 id 补进官方判定：改白名单是本工程唯一能做、
 * 又不篡改官方配置/惩罚流程的位置（没有对应事件，见该 Mixin 的注释）。
 */
public class SanzhenSwordItem extends SwordItem implements LeftClickKillable, DropRevolverWhenDead {

    /** 三真剑的阵亡原因。尸体提示读 {@code death_reason.<namespace>.<path>}，见 lang 两份。 */
    public static final ResourceLocation DEATH_REASON = XiaoyuAddon.id("sanzhen_sword");

    /**
     * 命中后的冷却（tick）：20 秒 = 400 tick（2026-11-02 用户定案）。
     *
     * <p>原来是 {@code GameConstants.getRevolverDefaultTicks()}（= 配置项 {@code revolverCooldown} × 20，
     * 本服配的是 15 秒）。改成写死之后，别人改左轮冷却不会再顺带改掉这把剑的节奏；
     * 要调整就改这一个常量。
     *
     * <p>实现方式与枪一致：{@code Player#getCooldowns().addCooldown(item, ticks)} —— 原版物品冷却表，
     * 快捷栏里那圈的灰色回填就是它，判死前的 {@code isOnCooldown(this)} 也读同一份。
     */
    public static final int COOLDOWN_TICKS = 20 * 20;

    public SanzhenSwordItem(Properties properties) {
        // 与绯想之剑同档位（金）；伤害值官方就是这么配的，不额外加攻击力。
        super(Tiers.GOLD, properties);
    }

    @Override
    public void postHurtEnemy(ItemStack itemStack, LivingEntity livingEntity, LivingEntity le) {
        // 判死由 onTryHurt 完成，不用原版后置结算
    }

    @Override
    public InteractionResult onTryHurt(Player attacker, Entity targetE, ItemStack mainhandItem) {
        if (!(targetE instanceof Player target)) {
            return InteractionResult.FAIL;
        }
        if (!PlayerParticipation.isActive(attacker) || !PlayerParticipation.isActive(target)) {
            return InteractionResult.FAIL;
        }
        // 开局安全时间（2026-11-02 用户要求「仿照绯想之剑」）：
        // 官方没有给物品用「能不能打」的事件，它靠 GameUtils#addItemCooldowns 在安全时间里
        // 给 `starrailexpress` / `stupidexpress` / `noellesroles` 三个命名空间的全部物品 + 枪械标签
        // 统一上冷却，绯想之剑正是因此打不出来（它在 noellesroles 里，被那条 forEach 挂上冷却）。
        // 我们的物品是 `xiaoyu:` 命名空间，不在那张表里 ⇒ 必须自己判一次，否则安全时间能一刀带走。
        if (attacker.hasEffect(ModEffects.SAFE_TIME)) {
            return InteractionResult.FAIL;
        }
        if (attacker.getCooldowns().isOnCooldown(this)) {
            return InteractionResult.FAIL;
        }
        if (attacker.getAttackStrengthScale(0.75F) < 1F) {
            return InteractionResult.FAIL;
        }
        if (attacker instanceof ServerPlayer serverAttacker && target instanceof ServerPlayer serverTarget) {
            if (!serverAttacker.isCreative()) {
                // 与枪同款冷却（原版物品冷却表）：三真剑是「能一刀带走」的武器，必须有节奏限制
                serverAttacker.getCooldowns().addCooldown(this, COOLDOWN_TICKS);
            }
            GameUtils.killPlayer(serverTarget, true, serverAttacker, DEATH_REASON);
            serverAttacker.level().playSound(null, serverAttacker.blockPosition(),
                    SoundEvents.BLAZE_SHOOT, SoundSource.PLAYERS, 2.5f, 0.55f);
        }
        return InteractionResult.PASS;
    }

    @Override
    public boolean onServerAttack(ServerPlayer serverAttacker, ServerPlayer serverTarget, ItemStack mainhandItem) {
        // true = 让原版逻辑继续（官方绯想之剑同款）；判死已经在 onTryHurt 里做完了
        return true;
    }
}
