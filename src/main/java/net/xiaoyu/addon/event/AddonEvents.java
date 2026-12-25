package net.xiaoyu.addon.event;

import io.wifi.starrailexpress.contract.combat.WeaponCombatEvents;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import net.xiaoyu.addon.item.AddonItems;
import net.xiaoyu.addon.item.SafeTimeGuard;
import com.habitrain.core.api.EffectOwnershipApi;
import io.wifi.starrailexpress.api.role.RoleRuntime;
import io.wifi.starrailexpress.api.data.RoleData;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREWorldBlackoutComponent;
import io.wifi.starrailexpress.event.OnPlayerDeathWithKiller;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.catalog.AddonRoles;
import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import net.xiaoyu.addon.role.state.ChanghongXianRoleData;

import net.xiaoyu.addon.role.action.AddonSkills;
import net.xiaoyu.addon.role.action.TaiyuanSpawnMusic;
import net.xiaoyu.addon.role.behavior.DisguiseNames;
import net.xiaoyu.addon.role.behavior.FalseRealmManager;
import net.xiaoyu.addon.role.behavior.GunDropGuard;
import net.xiaoyu.addon.role.behavior.SkinBorrow;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import net.xiaoyu.addon.role.behavior.TraitorKillReward;
import net.xiaoyu.addon.role.behavior.WanyeBloodMechanic;
import net.xiaoyu.addon.role.behavior.YouhunMechanics;
import net.xiaoyu.addon.role.catalog.YouhunRoles;
/** 对局结束时清理长虹仙状态与技能效果。毒箭命中由 WeaponCombatEvents.ARROW_HIT 在官方箭命中链路处理。 */
public final class AddonEvents {

    /**
     * 「破暗之光」的夜视时长（tick）= 5 秒。
     *
     * 用户 2026-09-15 改定：原为 10 秒 → **5 秒**，并改为「清除失明 + 清除黑暗（各一次）+ 夜视 5 秒」的组合。
     * 两条路径共用同一个常量与同一个施加方法 {@link #grantLightBlessing(ServerPlayer)}，但**作用范围不同**
     * （用户 2026-09-15 定案）：
     * <ol>
     * <li>【黑灯阵亡】—— 本类的 {@code OnPlayerDeathWithKiller} 钩子：**全体玩家**（逐个清各自身上的
     * 失明/黑暗 + 各自 5 秒夜视）；</li>
     * <li>【长虹贯日】觉醒技 —— {@code AddonSkills#buildChanghongGuanri}：**只有长虹仙自己**
     * （传的就是施法者本人，不再遍历 {@code level.players()}）。</li>
     * </ol>
     */
    public static final int BLESSING_NIGHT_VISION_TICKS = 20 * 5;

    private AddonEvents() {
    }

    /**
     * 给一名玩家施加「破暗之光」：清除失明 {@code BLINDNESS} 与黑暗 {@code DARKNESS} **各一次**，再给夜视 5 秒。
     *
     * 「清除一次就可以」（用户原话）= 只在施加的这一刻清一次，不做每 tick 反复清除 ——
     * 因此黑灯状态随后新施加的失明/黑暗仍会正常生效，不会出现「永久免疫黑暗」。
     */
    public static void grantLightBlessing(ServerPlayer target) {
        if (target == null) {
            return;
        }
        target.removeEffect(MobEffects.BLINDNESS);
        target.removeEffect(MobEffects.DARKNESS);
        target.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION,
                BLESSING_NIGHT_VISION_TICKS, 0, false, false, true));
        EffectOwnershipApi.claim(target, MobEffects.NIGHT_VISION, AddonRoundCleanup.OWNER_BLESSING);
    }

    public static void register() {
        net.xiaoyu.addon.role.action.TaiyuanSpawnMusic.register();   // 太渊开局音乐（DIO 同款）
        net.xiaoyu.addon.role.behavior.FalseRealmManager.register();   // 高小弟 · 假世真界（快照 + 回溯）
        net.xiaoyu.addon.role.behavior.WanyeBloodMechanic.register();  // 荒 · 万业真血（右键尸体拉起）
        net.xiaoyu.addon.role.behavior.GunDropGuard.register();        // 死亡掉枪兜底（官方只扫主背包，副手会漏）
        net.xiaoyu.addon.role.behavior.TraitorKillReward.register(); // 倒戈者击杀 +25 金币（官方只认角色对象，发不到）
        net.xiaoyu.addon.item.WanfaChatCast.register();       // 万法符 · 文本技能（电报员/广播员）的聊天输入通道
        WeaponCombatEvents.ALLOW_POISON_ARROW.register((shooter, arrowStack) -> {
            if (shooter == null || !AddonItems.isPoisonArrow(arrowStack)) return false;
            var game = SREGameWorldComponent.KEY.getNullable(shooter.level());
            return game != null && game.isRole(shooter, AddonRoles.CHANGHONG_XIAN);
        });
        WeaponCombatEvents.ARROW_HIT.register((shooter, victim, arrow) -> {
            if (!AddonItems.isPoisonArrow(arrow.getPickupItemStackOrigin())
                    || SafeTimeGuard.isBanned(shooter) || SafeTimeGuard.isBanned(victim)) return false;
            var game = SREGameWorldComponent.KEY.get(shooter.serverLevel());
            if (!game.isRole(shooter, AddonRoles.CHANGHONG_XIAN)) return false;
            GameUtils.killPlayer(victim, true, shooter, GameConstants.DeathReasons.ARROW);
            return true;
        });

        // 【黑灯阵亡 → 全体破暗之光（清失明/黑暗一次 + 夜视 5 秒）】用户定义的两个条件必须**同时**满足：
        //   ① 按下技能键（G / 【日月转轮】）之后的 20 秒内阵亡；
        //   ② 阵亡发生时处于关灯（黑灯）状态。
        //
        // ⚠️ 必须挂**源 Mod 自己的死亡事件**，绝不能用 Fabric 的 AFTER_DEATH。
        // 原因（一手核对源码）：源 Mod 的"死亡"根本不是原版死亡 —— GameMode.killPlayer() 里只有
        //      serverPlayerEntity.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);   // GameMode.java:720
        // 既没有 setHealth(0)，也没有 kill()/die()，所以 LivingEntity.die() 不会被调用，
        // AFTER_DEATH 永远不触发（实机现象：黑灯阵亡后全体没有夜视 = 钩子一次都没执行）。
        // 源 Mod 的可靠死亡回调（死亡已成定局）是 OnPlayerDeath / OnPlayerDeathWithKiller，
        // 触发点唯一：GameMode.java:738 / :740。
        OnPlayerDeathWithKiller.EVENT.register((victimPlayer, killer, deathReason) -> {
            if (RoleRuntime.inLobby() || !(victimPlayer instanceof ServerPlayer victim)) {
                return;
            }
            // 先做「阵亡收尾」：停【日月转轮】跟随光环 + 撤掉我们点亮过的高亮 + 清觉醒/窗口倒计时。
            // 用户 2026-09-15：源 Mod 的阵亡 = 变旁观者（血量还在），角色 tick 会继续跑，
            // 不显式收尾的话「阵亡后持续高亮的效果还在」。
            // ⚠️ 与下面「黑灯阵亡 → 破暗之光」完全独立：那条链的条件与行为一行未动。
            AddonRoles.clearSpectatorState(victim);

            ChanghongXianRoleData data = RoleData.getNullable(ChanghongXianRoleData.class, victim);
            if (data == null || data.isBlackoutDeathHandled()) {
                return;   // 不是长虹仙，或本局已经触发过（只触发一次，避免重复刷夜视）
            }
            if (!AddonRoles.isWithinMoonSunWindow(victim)) {
                return;   // 条件一不满足：不在「释放后 20 秒内」
            }
            ServerLevel level = victim.serverLevel();
            if (!SREWorldBlackoutComponent.KEY.get(level).isBlackoutActive()) {
                return;   // 条件二不满足：事发时没有关灯
            }

            data.markBlackoutDeathHandled();
            data.sync();

            int granted = 0;
            for (ServerPlayer target : level.players()) {
                // 清除失明/黑暗各一次 + 夜视 5 秒（与觉醒技共用同一实现）
                grantLightBlessing(target);
                target.displayClientMessage(
                        Component.translatable("message.xiaoyu.changhong.blackout_night_vision"), false);
                granted++;
            }
            XiaoyuAddon.LOGGER.info("[黑灯阵亡] 条件满足，破暗之光（清失明/黑暗各一次 + 夜视 {}tick）: 长虹仙={} 受惠人数={}",
                    BLESSING_NIGHT_VISION_TICKS, victim.getName().getString(), granted);
        });

        // 合并公共 END_SERVER_TICK 扫描：单次判别对局运行态并依次维护长虹/太渊/游魂/妖姬与局末清扫
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            boolean anyRunning = false;
            boolean checkPassive = AddonRoles.hasTrackedPassive();
            for (ServerLevel level : server.getAllLevels()) {
                SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
                boolean levelRunning = gameWorld != null && gameWorld.isRunning();
                if (levelRunning) {
                    anyRunning = true;
                } else if (checkPassive) {
                    for (ServerPlayer player : level.players()) {
                        if (AddonRoles.clearRoundState(player)) {
                            XiaoyuAddon.LOGGER.info("[鱼跃龙门] 对局已结束，已清除被动/觉醒状态 player={}",
                                    player.getName().getString());
                        }
                    }
                }
            }

            net.xiaoyu.addon.role.behavior.SkinBorrow.restoreIfRoundOver(server, anyRunning);
            net.xiaoyu.addon.role.behavior.DisguiseNames.restoreIfRoundOver(server, anyRunning);
            net.xiaoyu.addon.role.behavior.TaiyuanMechanics.sweepLeakedState(server);
            net.xiaoyu.addon.role.behavior.TaiyuanMechanics.maintainPossessions(server);
            net.xiaoyu.addon.role.behavior.TaiyuanMechanics.reconcileHostChat(server);
            AddonRoundCleanup.tick(server, anyRunning);

            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (!player.hasEffect(net.xiaoyu.addon.XiaoyuEffects.WRAITH)) {
                    continue;
                }
                SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(player.level());
                boolean stillWraith = gameWorld != null && gameWorld.isRunning()
                        && net.xiaoyu.addon.role.catalog.YouhunRoles.isYouhun(gameWorld, player);
                if (!stillWraith) {
                    net.xiaoyu.addon.role.behavior.YouhunMechanics.clear(player);
                    XiaoyuAddon.LOGGER.info("[游魂] 兜底清理残留状态: {}",
                            player.getName().getString());
                }
            }

            YaqiEvents.tickAnimals(server);
        });

        XiaoyuAddon.LOGGER.info("[xiaoyu] 事件注册完成: 对局结束状态清理");
    }
}
