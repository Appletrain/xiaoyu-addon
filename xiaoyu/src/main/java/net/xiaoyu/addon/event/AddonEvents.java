package net.xiaoyu.addon.event;

import io.wifi.starrailexpress.SRE;
import io.wifi.starrailexpress.api.data.RoleData;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.cca.SREWorldBlackoutComponent;
import io.wifi.starrailexpress.event.OnPlayerDeathWithKiller;
import io.wifi.starrailexpress.game.GameConstants;
import io.wifi.starrailexpress.game.GameUtils;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.Arrow;
import net.minecraft.world.item.ItemStack;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.item.AddonItems;
import net.xiaoyu.addon.role.catalog.AddonRoles;
import net.xiaoyu.addon.role.state.ChanghongXianRoleData;

import net.xiaoyu.addon.role.action.AddonSkills;
import net.xiaoyu.addon.role.action.TaiyuanSpawnMusic;
import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import net.xiaoyu.addon.role.behavior.DisguiseNames;
import net.xiaoyu.addon.role.behavior.FalseRealmManager;
import net.xiaoyu.addon.role.behavior.GunDropGuard;
import net.xiaoyu.addon.role.behavior.SkinBorrow;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import net.xiaoyu.addon.role.behavior.TraitorKillReward;
import net.xiaoyu.addon.role.behavior.WanyeBloodMechanic;
import net.xiaoyu.addon.role.behavior.YouhunMechanics;
import net.xiaoyu.addon.role.catalog.TaiyuanRoles;
import net.xiaoyu.addon.role.catalog.YouhunRoles;
/**
 * 长虹仙的毒箭击杀（参考源 Mod 游侠 ELF 的实现，但不用 Mixin）+ 对局结束时的状态清理。
 *
 * 源 Mod 游侠的实现（一手核对）：{@code org/agmas/noellesroles/mixin/roles/elf/ArrowMixin.java:84-88}
 * <pre>
 * if (SREGameWorldComponent.KEY.get(serverPlayer.serverLevel()).isRole(serverPlayer, ModRoles.ELF)) {
 *     GameUtils.killPlayer(player, true, serverPlayer, SRE.id("arrow"));   // 命中即阵亡，死因=箭矢
 * }
 * </pre>
 * 要点：① 命中即阵亡（**不等中毒跳伤致死**）；② **无阵营过滤** —— 所以好人阵营的游侠射杀平民时，
 * 源 Mod 的误杀反噬（{@code OnTeammateKilledTeammate} → XiaoNaoHandler → shot_innocent）会照常把射手自己带走，
 * 这正是用户要求保留的行为，因此这里**不做任何阵营判断**；
 * ③ 命中后把箭 discard 掉。
 *
 * 本模组的等价实现（Mixin-free）：Fabric 的 {@code ServerLivingEntityEvents.ALLOW_DAMAGE}
 * 在伤害结算前回调，等价于源 Mod 在 {@code onHitEntity} HEAD 处的注入；返回 false 取消原版伤害。
 *
 * 死因：按用户要求「改成原版合适的文案」，**直接复用源 Mod 自己的箭矢死因**
 * {@code GameConstants.DeathReasons.ARROW}（= {@code starrailexpress:arrow}）：
 * <ul>
 * <li>死亡提示模板 {@code message.death_reason.prefix} = 「[你的死因] %s」→ 显示「被箭射死」；</li>
 * <li>击杀日志里该死因在 {@code GameReplayData.DEATH_REASON_TO_ITEM} 映射到原版箭，
 * 于是显示成「&lt;击杀者&gt; 用 箭 击中了 &lt;目标&gt;」，与源 Mod 其他弓弩职业完全一致。</li>
 * </ul>
 */
public final class AddonEvents {

    /**
     * 毒箭击杀的死因 —— 复用源 Mod 自己的箭矢死因（{@code starrailexpress:arrow}）。
     * 不再使用自定义 id，避免出现「用 使用毒箭击杀了 击中了 …」这种读不通的拼接。
     */
    public static final ResourceLocation POISON_ARROW_DEATH_REASON = GameConstants.DeathReasons.ARROW;

    /**
     * 是否「任意箭」都触发击杀。
     * 源 Mod 游侠对**任意** Arrow 都击杀（含普通箭）；用户要求的是「毒箭」造成阵亡，
     * 因此默认 false（只认毒箭）。改成 true 即完全对齐游侠。
     */
    public static final boolean KILL_WITH_ANY_ARROW = false;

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
    }

    public static void register() {
        net.xiaoyu.addon.role.action.TaiyuanSpawnMusic.register();   // 太渊开局音乐（DIO 同款）
        net.xiaoyu.addon.role.behavior.FalseRealmManager.register();   // 高小弟 · 假世真界（快照 + 回溯）
        net.xiaoyu.addon.role.behavior.WanyeBloodMechanic.register();  // 荒 · 万业真血（右键尸体拉起）
        net.xiaoyu.addon.role.behavior.GunDropGuard.register();        // 死亡掉枪兜底（官方只扫主背包，副手会漏）
        net.xiaoyu.addon.role.behavior.TraitorKillReward.register(); // 倒戈者击杀 +25 金币（官方只认角色对象，发不到）
        net.xiaoyu.addon.item.WanfaChatCast.register();       // 万法符 · 文本技能（电报员/广播员）的聊天输入通道
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            // 与源 Mod 一致：大厅不处理
            if (SRE.isLobby) {
                return true;
            }
            if (!(entity instanceof ServerPlayer victim) || victim.isSpectator()) {
                return true;
            }

            // 只处理「箭矢命中玩家」
            Entity direct = source.getDirectEntity();
            if (!(direct instanceof Arrow arrow)) {
                return true;
            }
            if (!(arrow.getOwner() instanceof ServerPlayer shooter)) {
                return true;
            }
            if (shooter.getUUID().equals(victim.getUUID())) {
                return true;
            }

            // 射手必须是长虹仙
            SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(shooter.serverLevel());
            if (!gameWorld.isRole(shooter, AddonRoles.CHANGHONG_XIAN)) {
                return true;
            }

            // 安全时间（开局）：官方靠给物品上冷却来禁攻击，我们的弓不在那张表里，
            // 由 ChanghongBowItem 自己拦拉弓；这里再兜一道 —— 安全时间前射出的箭在飞，
            // 落地命中时若射手已在安全时间内，就不再判死（只留普通箭伤）。
            if (net.xiaoyu.addon.item.SafeTimeGuard.isBanned(shooter)) {
                return true;
            }

            // 默认只认毒箭（游侠是任意箭，见 KILL_WITH_ANY_ARROW）
            if (!KILL_WITH_ANY_ARROW) {
                ItemStack origin = arrow.getPickupItemStackOrigin();
                if (!AddonItems.isPoisonArrow(origin)) {
                    return true;
                }
            }

            // 命中即阵亡。不做阵营过滤 —— 误杀平民的反噬交给源 Mod 自己处理（与游侠完全一致）
            GameUtils.killPlayer(victim, true, shooter, POISON_ARROW_DEATH_REASON);
            arrow.discard();

            XiaoyuAddon.LOGGER.info("[毒箭击杀] victim={} shooter={} deathReason={}",
                    victim.getName().getString(), shooter.getName().getString(), POISON_ARROW_DEATH_REASON);

            // 取消这次普通箭矢伤害（阵亡已经由 killPlayer 走了源 Mod 的完整死亡流程）
            return false;
        });

        // 【黑灯阵亡 → 全体破暗之光（清失明/黑暗一次 + 夜视 5 秒）】用户定义的两个条件必须**同时**满足：
        //   ① 按下技能键（G / 【日月转轮】）之后的 20 秒内阵亡；
        //   ② 阵亡发生时处于关灯（黑灯）状态。
        //
        // ⚠️ 必须挂**源 Mod 自己的死亡事件**，绝不能用 Fabric 的 ServerLivingEntityEvents.AFTER_DEATH。
        // 原因（一手核对源码）：源 Mod 的"死亡"根本不是原版死亡 —— GameMode.killPlayer() 里只有
        //      serverPlayerEntity.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);   // GameMode.java:720
        // 既没有 setHealth(0)，也没有 kill()/die()，所以 LivingEntity.die() 不会被调用，
        // AFTER_DEATH 永远不触发（实机现象：黑灯阵亡后全体没有夜视 = 钩子一次都没执行）。
        // 源 Mod 的可靠死亡回调（死亡已成定局）是 OnPlayerDeath / OnPlayerDeathWithKiller，
        // 触发点唯一：GameMode.java:738 / :740。
        OnPlayerDeathWithKiller.EVENT.register((victimPlayer, killer, deathReason) -> {
            if (SRE.isLobby || !(victimPlayer instanceof ServerPlayer victim)) {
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

        // 对局结束（含大厅 / 结算后）时清除长虹仙的本局临时状态：
        // 被动【鱼跃龙门】的跳跃效果 + 觉醒技【长虹贯日】的剩余时间，避免残留到下一局
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!AddonRoles.hasTrackedPassive()) {
                return;
            }
            for (ServerLevel level : server.getAllLevels()) {
                SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
                if (gameWorld != null && gameWorld.isRunning()) {
                    continue; // 对局进行中：保留被动
                }
                for (ServerPlayer player : level.players()) {
                    if (AddonRoles.clearRoundState(player)) {
                        XiaoyuAddon.LOGGER.info("[鱼跃龙门] 对局已结束，已清除被动/觉醒状态 player={}",
                                player.getName().getString());
                    }
                }
            }
        });

        // 夺舍皮肤：对局结束后**必定复原**（用户 2026-10-22：实测结束后自己仍看到别人的皮肤）
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            boolean running = false;
            for (ServerLevel level : server.getAllLevels()) {
                SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
                if (gameWorld != null && gameWorld.isRunning()) {
                    running = true;
                    break;
                }
            }
            net.xiaoyu.addon.role.behavior.SkinBorrow.restoreIfRoundOver(server, running);
            // 夺舍假名：同一时机复原（准星 HUD 里显示的是宿主的名字）
            net.xiaoyu.addon.role.behavior.DisguiseNames.restoreIfRoundOver(server, running);
            // 职业漂移兜底：角色 tick 是按"当前职业"分发的，职业一换 TaiyuanRoles.tick
            // 就不再执行 —— 所以每 tick 用全局循环补一刀（只在身上还有我们标记时动手）。
            net.xiaoyu.addon.role.behavior.TaiyuanMechanics.sweepLeakedState(server);
            // 附身者是真旁观者：角色 tick 会不会分发给旁观者不确定，这里独立兜一次
            net.xiaoyu.addon.role.behavior.TaiyuanMechanics.maintainPossessions(server);
            // 宿主禁言校准：附身中禁言、解除后立刻恢复
            net.xiaoyu.addon.role.behavior.TaiyuanMechanics.reconcileHostChat(server);
            // 对局结束的统一清扫：太渊/游魂的附身残留（隐身/无敌/无碰撞/相机/缩小的体型）、
            // 妖姬的动物形态、长虹仙的光环、夺舍皮肤、以及本模组挂过的所有效果。
            // 为什么放在统一入口：旧写法只清「当前职业还是他」的人，换职业/刚阵亡/刚好脱离的
            // 全会漏，用户实测「很多效果结束对局还会残留，语音连接就是一个」（2026-10-24）。
            net.xiaoyu.addon.role.behavior.AddonRoundCleanup.tick(server, running);
        });
        // 游魂：**兜底清理**。游魂是独立角色，但以下情况 tick 不会再进来：
        //   · 回合结束 / 回到大厅
        //   · 职业被别的 mod 换掉
        //   · 玩家死亡后被传送
        // 只要身上还挂着游魂标记效果、却已经不是游魂角色，就把残留状态（隐身/相机/禁移）清干净。
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerLevel level : server.getAllLevels()) {
                SREGameWorldComponent gameWorld = SREGameWorldComponent.KEY.get(level);
                boolean running = gameWorld != null && gameWorld.isRunning();
                for (ServerPlayer player : level.players()) {
                    if (!player.hasEffect(net.xiaoyu.addon.XiaoyuEffects.WRAITH)) {
                        continue;
                    }
                    boolean stillWraith = running
                            && net.xiaoyu.addon.role.catalog.YouhunRoles.isYouhun(gameWorld, player);
                    if (!stillWraith) {
                        net.xiaoyu.addon.role.behavior.YouhunMechanics.clear(player);
                        XiaoyuAddon.LOGGER.info("[游魂] 兜底清理残留状态: {}",
                                player.getName().getString());
                    }
                }
            }
        });

        // 妖姬：动物形态推进 + 黑雾/变形状态收尾。每 tick 只在有变形者时才做事。
        ServerTickEvents.END_SERVER_TICK.register(YaqiEvents::tickAnimals);

        XiaoyuAddon.LOGGER.info("[xiaoyu] 事件注册完成: 毒箭击杀（死因 {}）+ 对局结束状态清理",
                POISON_ARROW_DEATH_REASON);
    }
}
