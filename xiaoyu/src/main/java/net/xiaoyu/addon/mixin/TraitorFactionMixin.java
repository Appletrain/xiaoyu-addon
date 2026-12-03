package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.role.Traitors;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.UUID;

/**
 * 「倒戈者」的阵营判定：保留原职业，只按玩家把「他算哪边的人」改掉。
 *
 * <h2>为什么改这几处（2026-11-01 用户定案：方案 B）</h2>
 * 官方的阵营是挂在 {@code SRERole} 对象上的（{@code canUseKiller()} / {@code isNeutralForKiller()}），
 * 而技能表也挂在同一个角色对象上 ⇒ 「换职业」和「保留技能」互斥。用户要保留技能，所以反过来：
 * **不换职业，只在读取点按玩家改写**。
 *
 * <p>胜负判定不看角色，而是每 tick 数两个人头（{@code SREMurderGameMode#tickServerGameLoop:697-715}）：
 * {@code canIncreaseSurvivingInnocents(player)} 与 {@code canIncreaseSurvivingKillers(player)}。
 * 把这两处按玩家改写，倒戈者就算在杀手那边：他活着不会让杀手「以为已经杀光好人」，
 * 好人死光后杀手能赢，而他自己阵亡则从杀手那边减人头。
 *
 * <p>{@code isKillerTeam(...)} 一并改写，是为了让官方那些「按阵营」的功能
 * （语音频道、陷阱识别、部分技能的目标过滤等）把他当同伙；{@code canSeeKillerTeammate}
 * 让他的本能把杀手标成队友（客户端渲染仍以角色对象为准，见 README 的已知差异）。
 *
 * <p>全部 {@code HEAD} + {@code cancellable}：只在我们这张表命中时短路，官方逻辑一行不动。
 */
@Mixin(SREGameWorldComponent.class)
public abstract class TraitorFactionMixin {

    @Inject(method = "canIncreaseSurvivingInnocents", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorNotCountedAsInnocent(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (Traitors.isTraitor(player)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "canIncreaseSurvivingKillers", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorCountedAsKiller(ServerPlayer player, CallbackInfoReturnable<Boolean> cir) {
        if (Traitors.isTraitor(player)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "isKillerTeam(Ljava/util/UUID;)Z", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorIsKillerTeamByUuid(UUID id, CallbackInfoReturnable<Boolean> cir) {
        if (Traitors.isTraitor(id)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "isKillerTeam(Lnet/minecraft/world/entity/player/Player;)Z", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorIsKillerTeamByPlayer(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (Traitors.isTraitor(player)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "isKillerTeamStatic", at = @At("HEAD"), cancellable = true)
    private static void xiaoyu$traitorIsKillerTeamStatic(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (Traitors.isTraitor(player)) {
            cir.setReturnValue(true);
        }
    }

    /**
     * 倒戈者不再算「好人一侧」。
     *
     * <p>为什么连 {@code isInnocent} 也要改：官方「谁是友军」有两套读法 ——
     * 胜负走 {@code canIncreaseSurviving*}（上面已改），而**第三方与统计走这个按玩家查的
     * {@code isInnocent(Player|UUID)}**。小脑榜 mod（{@code Train double-kghua} 的
     * {@code com.kghua.npcai.server.DeathEventHandler}）就是拿
     * {@code isKillerTeam(killer)} + {@code isInnocent(victim)} + {@code isInnocent(killer)}
     * 判「KILLER_TEAMKILL」，不改这里的话：倒戈者刀好人虽然不挨小脑（{@code canXiaonao} 已豁免），
     * 但仍会被记进小脑榜、并累计那套惩罚计数 —— 玩家看到的是一次「假误杀」。
     *
     * <p>改了之后：killer 侧 {@code isKillerTeam=true}、{@code isInnocent=false}，
     * 两个 teamkill 分支都不成立 ⇒ 这一刀算「正常击杀」，不计榜、不触发 teamkill mcfunction。
     */
    @Inject(method = "isInnocent(Ljava/util/UUID;)Z", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorNotInnocentByUuid(UUID id, CallbackInfoReturnable<Boolean> cir) {
        if (Traitors.isTraitor(id)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "isInnocent(Lnet/minecraft/world/entity/player/Player;)Z", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorNotInnocentByPlayer(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (Traitors.isTraitor(player)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "canSeeKillerTeammate", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorSeesKillerTeammates(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (Traitors.isTraitor(player)) {
            cir.setReturnValue(true);
        }
    }

    /**
     * 倒戈者不能捡枪（杀手一侧的规则）。
     *
     * <p>官方只在 {@code ItemEntityMixin} 里查这一处（{@code canPickUpRevolver(player)}），
     * 而它最终读角色对象的 {@code ableToPickUpRevolver}（好人默认 true）。倒戈者保留原职业
     * ⇒ 仍然能捡枪，等于「杀手中立还能拿左轮」，这是 2026-11-01 用户实测报的第一个问题。
     */
    @Inject(method = "canPickUpRevolver", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$traitorCannotPickUpRevolver(Player player, CallbackInfoReturnable<Boolean> cir) {
        if (Traitors.isTraitor(player)) {
            cir.setReturnValue(false);
        }
    }
}
