package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.api.SRERole;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 倒戈者不吃「小脑惩罚」。
 *
 * <p>官方判定在 {@code GameMode} 里：杀手与受害者**角色**都是好人时，会触发
 * {@code OnTeammateKilledTeammate}（{@code GameMode.java:664-668}）；{@code XiaoNaoHandler}
 * 再查 {@code killerRole.canXiaonao(...)} 决定要不要罚（{@code XiaoNaoHandler.java:85-86}）。
 * 倒戈者保留平民职业 ⇒ 角色层面他就是「好人杀好人」。
 *
 * <p>这里不去改 {@code GameMode} 那段内联判定（那要 Redirect 事件调用点，脆），
 * 而是改 {@code SRERole#canXiaonao} 的返回值：倒戈者作为凶手一律返回 {@code true} = 豁免，
 * 官方管线随后照旧处理其它豁免（游客、家族、复仇者、配置开关）。
 */
@Mixin(SRERole.class)
public class TraitorXiaoNaoMixin {

    @Inject(method = "canXiaonao", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorExemptFromXiaoNao(Player victim, Player killer, ResourceLocation deathReason,
            CallbackInfoReturnable<Boolean> cir) {
        if (killer instanceof ServerPlayer serverKiller && Traitors.isTraitor(serverKiller)) {
            cir.setReturnValue(true);
        }
    }

    /**
     * 反过来：**别人杀了倒戈者**也不该吃小脑。
     *
     * <p>2026-11-02 用户实测报障：「被荒复活的人，别的平民玩家杀了倒戈者，别的玩家算作小脑」。
     * 原因是官方只看角色对象（{@code GameMode.java:664} 双方 {@code isInnocent()} ⇒ 友军击杀），
     * 倒戈者保留平民职业 ⇒ 平民杀他在角色层面就是「好人杀好人」。
     *
     * <p>{@code XiaoNaoHandler} 在 {@code :83} 会先问一句「受害者算不算小脑对象」：
     * {@code if (victimRole.canBeXiaonao(victim, killer, reason)) return;}。
     * 所以这里让倒戈者作为受害者时返回 {@code true}（= 豁免），整条惩罚链（含小脑榜计数、
     * 违规记分板）就被官方自己跳过了，不用去改那段 lambda。
     */
    @Inject(method = "canBeXiaonao", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorVictimNotXiaoNao(Player victim, Player killer, ResourceLocation deathReason,
            CallbackInfoReturnable<Boolean> cir) {
        if (victim != null && Traitors.isTraitor(victim.getUUID())) {
            cir.setReturnValue(true);
        }
    }

    /**
     * 倒戈者的冲刺时间改成无限（= 杀手一侧的规则）。
     *
     * <p>官方的体力限制在 {@code PlayerEntityMixin#tmm$limitSprint}（{@code aiStep} 头部）里读
     * {@code role.getMaxSprintTime(player)}，**两端都会跑**：客户端那份我们已经在
     * {@code TraitorDisplayRole} 里换成副本（无限），但服务端仍拿真实职业（比如锁匠的有限值），
     * 于是「客户端不画体力条、服务端跑到时限照样把你掐停」——两边不一致。
     *
     * <p>这里直接按玩家身份改返回值：倒戈者一律 {@link Integer#MAX_VALUE}，
     * 官方那段逻辑见到这个值就直接 return，不扣体力也不掐冲刺。
     */
    @Inject(method = "getMaxSprintTime(Lnet/minecraft/world/entity/player/Player;)I", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorInfiniteSprint(Player player, CallbackInfoReturnable<Integer> cir) {
        if (player != null && Traitors.isTraitor(player.getUUID())) {
            cir.setReturnValue(Integer.MAX_VALUE);
        }
    }
}
