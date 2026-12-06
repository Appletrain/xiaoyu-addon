package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.api.GameMode;
import io.wifi.starrailexpress.stats.PlayerStats;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.role.behavior.Traitors;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.ArrayList;
import java.util.List;

/**
 * 倒戈者的击杀不再计入官方的「友军击杀」统计（{@code PlayerStats#totalTeamKills} 与按职业的那份）。
 *
 * <h2>为什么会被记上</h2>
 * {@code GameMode#killPlayer} 判友军击杀只看**角色对象**（{@code GameMode.java:664}：
 * {@code killerRole.isInnocent() && victimRole.isInnocent()}）。倒戈者保留原职业（方案 B），
 * 角色层面就是「好人杀好人」，于是 {@code isTeamKill = true}，紧跟的
 * {@code incrementTotalTeamKills()} / {@code incrementTeamKillsAsRole()} 各 +1
 * （{@code GameMode.java:669-673}）。这是纯统计，不影响胜负与小脑榜，
 * 但玩家在统计面板里会看到自己不存在的「友军击杀」。
 *
 * <h2>做法</h2>
 * 不动分类逻辑（那要多处 Redirect，脆），只在两个计数调用点拦一下：
 * 用调用栈记住本次 {@code killPlayer} 的凶手（事件回调里可能嵌套 {@code killPlayer}，
 * 所以用栈而不是单个字段），凶手在 {@link Traitors} 名单里就跳过计数。
 *
 * <p>注意这里**不**拦 {@code OnTeammateKilledTeammate} 事件：它的两个监听方
 * （{@code XiaoNaoHandler}、{@code LeatherPigPlayerComponent}）已经由
 * {@code TraitorXiaoNaoMixin} 与阵营改写各管各的，多拦一处反而更容易漏。
 */
@Mixin(GameMode.class)
public abstract class TraitorTeamKillStatMixin {

    /** 本次 killPlayer 的凶手；允许 null（环境伤害/自然死亡）。嵌套调用用栈保存。 */
    @Unique
    private static final ThreadLocal<List<Player>> XIAOYU_KILL_STACK = ThreadLocal.withInitial(ArrayList::new);

    /** 本次 killPlayer 的受害者（与凶手栈同进同出）：平民杀倒戈者也不该给凶手记「友军击杀」。 */
    @Unique
    private static final ThreadLocal<List<Player>> XIAOYU_VICTIM_STACK = ThreadLocal.withInitial(ArrayList::new);

    @Inject(method = "killPlayer", at = @At("HEAD"))
    private void xiaoyu$pushKiller(Player victim, boolean spawnBody, Player killer, ResourceLocation deathReason,
            boolean forceDeath, CallbackInfo ci) {
        XIAOYU_KILL_STACK.get().add(killer);
        XIAOYU_VICTIM_STACK.get().add(victim);
    }

    @Inject(method = "killPlayer", at = @At("RETURN"))
    private void xiaoyu$popKiller(Player victim, boolean spawnBody, Player killer, ResourceLocation deathReason,
            boolean forceDeath, CallbackInfo ci) {
        List<Player> killStack = XIAOYU_KILL_STACK.get();
        if (!killStack.isEmpty()) {
            killStack.remove(killStack.size() - 1);
        }
        List<Player> victimStack = XIAOYU_VICTIM_STACK.get();
        if (!victimStack.isEmpty()) {
            victimStack.remove(victimStack.size() - 1);
        }
    }

    @Redirect(method = "killPlayer",
            at = @At(value = "INVOKE",
                    target = "Lio/wifi/starrailexpress/stats/PlayerStats;incrementTotalTeamKills()V"))
    private void xiaoyu$skipTotalTeamKills(PlayerStats stats) {
        if (xiaoyu$isTraitorInvolved()) {
            return;
        }
        stats.incrementTotalTeamKills();
    }

    @Redirect(method = "killPlayer",
            at = @At(value = "INVOKE",
                    target = "Lio/wifi/starrailexpress/stats/PlayerStats$RoleStats;incrementTeamKillsAsRole()V"))
    private void xiaoyu$skipRoleTeamKills(PlayerStats.RoleStats roleStats) {
        if (xiaoyu$isTraitorInvolved()) {
            return;
        }
        roleStats.incrementTeamKillsAsRole();
    }

    /**
     * 凶手或受害者任一在倒戈者名单里就跳过计数。
     *
     * <p>凶手是倒戈者 → 他杀好人本来就不算友军击杀；受害者是倒戈者 → 平民杀他也不是友军击杀
     * （2026-11-02 用户实测：平民杀倒戈者会被记成误杀/友军击杀）。
     */
    @Unique
    private static boolean xiaoyu$isTraitorInvolved() {
        List<Player> killStack = XIAOYU_KILL_STACK.get();
        Player killer = killStack.isEmpty() ? null : killStack.get(killStack.size() - 1);
        if (killer != null && Traitors.isTraitor(killer.getUUID())) {
            return true;
        }
        List<Player> victimStack = XIAOYU_VICTIM_STACK.get();
        Player victim = victimStack.isEmpty() ? null : victimStack.get(victimStack.size() - 1);
        return victim != null && Traitors.isTraitor(victim.getUUID());
    }
}
