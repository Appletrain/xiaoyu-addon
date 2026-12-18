package net.xiaoyu.addon.event;

import io.wifi.starrailexpress.contract.match.PlayerParticipation;
import com.habitrain.core.api.EffectOwnershipApi;
import io.wifi.starrailexpress.api.role.RoleRuntime;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.event.AfterShieldAllowPlayerDeath;
import io.wifi.starrailexpress.event.AfterShieldAllowPlayerDeathWithKiller;
import io.wifi.starrailexpress.event.AllowPlayerDeath;
import io.wifi.starrailexpress.event.AllowPlayerDeathWithKiller;
import io.wifi.starrailexpress.event.OnPlayerDeath;
import io.wifi.starrailexpress.event.OnPlayerDeathWithKiller;
import io.wifi.starrailexpress.game.GameUtils;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.XiaoyuEffects;
import net.xiaoyu.addon.role.behavior.AddonRoundCleanup;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import org.agmas.noellesroles.init.ModEffects;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
import net.xiaoyu.addon.role.catalog.TaiyuanRoles;
import net.xiaoyu.addon.role.behavior.YouhunMechanics;
import net.xiaoyu.addon.role.state.YouhunRoleData;
import net.xiaoyu.addon.role.catalog.YouhunRoles;

/**
 * 太渊上卿的服务端事件。
 *
 * <h2>死亡拦截（游魂的核心）</h2>
 * <ul>
 * <li>太渊受到官方判死且护盾结算后仍会阵亡 → 转成独立游魂角色（25 秒）。</li>
 * <li>旧版 {@code GHOST} / {@code GHOST_HOLD} 状态不再生成，保留分支只为兼容与清理。</li>
 * </ul>
 * 因为只有 `AllowPlayerDeath*` 会在"会致死"时才触发，**非致死伤害（摔一下、被打退）
 * 天然不会进游魂** —— 正好符合用户 2026-10-20 的确认。
 *
 * <h2>伤害拦截</h2>
 * <ul>
 * <li>宿主被附身时挨打 → 太渊替他抗一次（宿主不掉血），太渊转游魂。</li>
 * <li>里世界中的太渊 → 免伤（不可被攻击）。</li>
 * <li>里世界 / 后遗中的太渊 → 打不出伤害（禁刀枪）。</li>
 * </ul>
 */
public final class TaiyuanEvents {

    /**
     * <h2>⚠️ 术语约定（用户 2026-10-22 明确）</h2>
     * 本工程里两种"伤害"必须分清，改代码时不要混：
     * <table border="1">
     * <tr><th>叫法</th><th>来源</th><th>走的事件</th></tr>
     * <tr><td><b>「伤害 / 阵亡」</b></td>
     *     <td>官方 mod 的**刀右键**（{@code KnifeItem.use → releaseUsing → role.onUseKnife}）、
     *         枪的 {@code GunShootPayload}、警棍/骨杖的 {@code AttackEntityCallback}</td>
     *     <td>{@code GameUtils.killPlayer(...)} ⇒
     *         {@code AllowPlayerDeathWithKiller} / {@code AllowPlayerDeath}</td></tr>
     * <tr><td><b>「原版伤害」</b></td>
     *     <td>左键近战打掉血、摔伤、火、范围伤害等 MC 原生血量结算</td>
     *     <td>{@code ServerLivingEntityEvents.ALLOW_DAMAGE}</td></tr>
     * </table>
     *
     * <p>两者**都要拦**，且规则要一致：
     * <ul>
     * <li>里世界：两种都无效（免伤 + 免死）；</li>
     * <li>附身/替抗：非杀手 → 替抗转游魂；杀手 → 里世界。</li>
     * </ul>
     */

    private TaiyuanEvents() {
    }

    public static void register() {
        // ---------- ① 致死：有击杀者 ----------
        AllowPlayerDeathWithKiller.EVENT.register((victim, killer, deathReason) -> {
            if (victim == null || victim.level() == null || RoleRuntime.inLobby()) {
                return true;
            }
            // 强制阵亡会忽略取消结果；先跳过宿主替抗和旧状态转换，留给阵亡后清理。
            if (ForceDeathContext.isForced(victim)) {
                return true;
            }
            // ★ 被附身的宿主被杀 —— **只在这里判定，不拦伤害**。
            //   用户 2026-10-21：这游戏的击杀是"直接判死"（刀/警棍左键、处决、巫毒），
            //   不是血量机制，所以拦截点必须在死亡事件上。
            //   · 杀手杀 → 宿主真死，太渊进里世界
            //   · 非杀手（平民/警长/中立）杀 → 太渊替他挡下，宿主不死，太渊转游魂
            if (victim instanceof ServerPlayer hostSp && TaiyuanMechanics.isPossessed(hostSp)) {
                ServerPlayer ty = TaiyuanMechanics.resolvePlayer(hostSp.serverLevel(),
                        TaiyuanMechanics.possessorOf(hostSp));
                TaiyuanRoleData tyDbg = ty == null ? null : TaiyuanRoles.data(ty);
                XiaoyuAddon.LOGGER.info(
                        "[太渊上卿] 宿主致死事件: host={} killer={} 真杀手={} 太渊={} 太渊状态={}",
                        hostSp.getName().getString(),
                        killer == null ? "null" : killer.getName().getString(),
                        killer instanceof ServerPlayer kd && TaiyuanMechanics.isTrueKiller(kd),
                        ty == null ? "null" : ty.getName().getString(),
                        tyDbg == null ? "null" : tyDbg.getState());
                if (ty != null && tyDbg != null
                        && tyDbg.getState() == TaiyuanRoleData.State.POSSESSING
                        && hostSp.getUUID().equals(tyDbg.getPossessTarget())) {
                    if (killer instanceof ServerPlayer killerSp
                            && !TaiyuanMechanics.isTrueKiller(killerSp)) {
                        if (TaiyuanMechanics.absorbForHost(ty, hostSp, killerSp)) {
                            return false;   // 宿主不死，太渊已成功转游魂
                        }
                        XiaoyuAddon.LOGGER.error(
                                "[太渊上卿] 替抗转游魂失败，放行宿主原阵亡: host={} taiyuan={}",
                                hostSp.getName().getString(), ty.getName().getString());
                        return true;
                    }
                    // 杀手 / 环境致死：宿主死，太渊被迫脱离进入里世界
                    TaiyuanMechanics.detachToRealm(ty, tyDbg);
                }
            }
            // 游魂附身期间：**本体不会被打死**（只能靠对视/蹲守/宿主死亡打断）
            Boolean wraithHandled = handleWraithDeath(victim);
            if (wraithHandled != null) {
                return wraithHandled;
            }
            // 太渊自己作为受害者
            Boolean handled = handleTaiyuanDeath(victim, killer instanceof ServerPlayer kp ? kp : null);
            if (handled != null) {
                return handled;
            }
            // 能量不在"判死前"给：这个事件是**可取消**的，宽容/护盾等监听器可能随后否掉这次死亡，
            // 那样就会出现"只是打中/没死也 +50"。真正的击杀能量改挂 OnPlayerDeathWithKiller。
            return true;
        });

        // ---------- ①b 击杀确认之后：给能量 ----------
        // 用户 2026-10-24：只有真的把目标打死才 +50（击中未致死、被免死吞掉都不算）。
        OnPlayerDeathWithKiller.EVENT.register((victim, killer, deathReason) -> {
            if (!(killer instanceof ServerPlayer sp) || victim == null) {
                return;
            }
            if (RoleRuntime.inLobby()) {
                return;
            }
            TaiyuanMechanics.onKill(sp, victim);
        });

        // ---------- ② 致死：无击杀者（环境/摔死等） ----------
        // ⚠️ 这里**只处理游魂附身免死**，不再处理太渊本体：
        //    这个事件不带 killer，若在这里判太渊，会把「被杀手打死的附身太渊」
        //    误判成 killer==null ⇒ 走「替抗转游魂」分支（应为里世界）。
        //    太渊本体的死亡统一交给带 killer 的 ① 与护盾后的 ⑦。
        AllowPlayerDeath.EVENT.register((player, deathReason) -> {
            if (player == null || player.level() == null || RoleRuntime.inLobby()) {
                return true;
            }
            if (ForceDeathContext.isForced(player)) {
                return true;
            }
            if (player instanceof ServerPlayer sp && !TaiyuanMechanics.isReallyDying(sp)) {
                SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
                if (TaiyuanRoles.isTaiyuan(game, sp)) {
                    TaiyuanRoleData data = TaiyuanRoles.data(sp);
                    if (data != null && data.getState() == TaiyuanRoleData.State.REALM) {
                        return false;
                    }
                }
            }
            Boolean wraithHandled = handleWraithDeath(player);
            return wraithHandled == null || wraithHandled;
        });

        // ---------- ③ 伤害拦截 ----------
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (entity == null || entity.level() == null || RoleRuntime.inLobby()) {
                return true;
            }
            if (entity instanceof ServerPlayer sp) {
                SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
                // (a) 里世界中的太渊：不可被攻击
                if (TaiyuanRoles.isTaiyuan(game, sp)) {
                    TaiyuanRoleData data = TaiyuanRoles.data(sp);
                    if (data != null && data.getState() == TaiyuanRoleData.State.REALM) {
                        return false;
                    }
                    // 用户 2026-10-21：**打在本体上的攻击 = 打在宿主上**。
                    // 附身时本体每 tick 被传送到宿主位置，`noPhysics` 不取消命中箱，
                    // 所以枪/刀可能先命中本体 —— 这里按"等效命中宿主"处理并转发伤害。
                    if (data != null && data.getState() == TaiyuanRoleData.State.POSSESSING) {
                        return TaiyuanMechanics.handleBodyHit(sp, data, source, amount);
                    }
                }
                // (b) 宿主挨打：**这里不再拦伤害** —— 替抗/脱离统一由死亡事件判定
                //     （用户 2026-10-21：本玩法是"直接判死"，不是血量机制，
                //      拦伤害只会让宿主既不死亡也不掉血，状态就很怪）。

                // (b2) 游魂**附身期间**：本体不可被攻击。
                //      理由：游魂已经"出去了"，打这具空壳没有意义；
                //      打破附身只能靠对视 10 秒 / 蹲守 10 秒（或宿主死亡）。
                if (YouhunRoles.isYouhun(game, sp)) {
                    YouhunRoleData yh = YouhunRoles.data(sp);
                    if (yh != null && yh.getState() == YouhunRoleData.State.HOLD) {
                        return false;
                    }
                }
            }
            // (c) 里世界 / 后遗中的太渊：打不出伤害
            if (source.getEntity() instanceof ServerPlayer attacker) {
                SREGameWorldComponent game = SREGameWorldComponent.KEY.get(attacker.level());
                if (TaiyuanRoles.isTaiyuan(game, attacker)) {
                    TaiyuanRoleData data = TaiyuanRoles.data(attacker);
                    if (data != null && (data.getState() == TaiyuanRoleData.State.REALM
                            || data.getState() == TaiyuanRoleData.State.REALM_LOCK)) {
                        return false;
                    }
                }
            }
            return true;
        });

        // ---------- ④ 游魂右键玩家 / 尸体 → 附身 ----------
        // ⚠️ 2026-10-21：游魂已是**独立角色**（xiaoyu:youhun），不再是太渊的 GHOST 状态。
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (world.isClientSide() || !(player instanceof ServerPlayer sp)) {
                return InteractionResult.PASS;
            }
            // ⚠️ 伪旁观的**服务端**兜底：附身中的太渊不可被任何人交互/攻击。
            //    第一道在客户端（`UntargetableWhileHeldMixin` 让 `isPickable()` 返回 false，
            //    准星直接选不中）；这一道防的是"客户端选中了/别的模组自己发了攻击包"。
            if (isUntouchableTaiyuan(entity)) {
                return InteractionResult.FAIL;
            }
            SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
            // 里世界中的太渊：**不能对实体做任何交互**（刀的击杀就是右键充能后松开）
            if (TaiyuanRoles.isTaiyuan(game, sp)) {
                TaiyuanRoleData tyData = TaiyuanRoles.data(sp);
                if (tyData != null && (tyData.getState() == TaiyuanRoleData.State.REALM
                        || tyData.getState() == TaiyuanRoleData.State.REALM_LOCK)) {
                    return InteractionResult.FAIL;
                }
            }
            if (!YouhunRoles.isYouhun(game, sp)) {
                return InteractionResult.PASS;
            }
            YouhunRoleData youhun = YouhunRoles.data(sp);
            if (youhun == null) {
                return InteractionResult.PASS;
            }
            boolean corpse = entity instanceof io.wifi.starrailexpress.content.entity.PlayerBodyEntity;
            if (!corpse && !(entity instanceof Player)) {
                return InteractionResult.PASS;
            }
            if (YouhunMechanics.startHold(sp, youhun, entity)) {
                return InteractionResult.SUCCESS;
            }
            return InteractionResult.PASS;
        });

        // ---------- ④b 左键攻击守卫：里世界中打不出伤害 ----------
        // 警棍 / 骨杖 / 其它近战件的击杀走 AttackEntityCallback，
        // 这条在伤害结算**之前**跑，所以必须单独拦。
        net.fabricmc.fabric.api.event.player.AttackEntityCallback.EVENT.register(
                (player, world, hand, entity, hitResult) -> {
                    if (world.isClientSide() || !(player instanceof ServerPlayer sp)) {
                        return InteractionResult.PASS;
                    }
                    // 左键攻击 → 目标是附身中的太渊：直接取消（服务端硬拦，不依赖客户端拾取）
                    if (isUntouchableTaiyuan(entity)) {
                        return InteractionResult.FAIL;
                    }
                    SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
                    if (!TaiyuanRoles.isTaiyuan(game, sp)) {
                        return InteractionResult.PASS;
                    }
                    TaiyuanRoleData data = TaiyuanRoles.data(sp);
                    if (data != null && (data.getState() == TaiyuanRoleData.State.REALM
                            || data.getState() == TaiyuanRoleData.State.REALM_LOCK)) {
                        return InteractionResult.FAIL;
                    }
                    return InteractionResult.PASS;
                });
        // ---------- ⑤ 物品使用拦截：禁道具，但**不碰开门** ----------
        // 为什么不用 USED_BANED：源 Mod 的 MobEffectKeyMixin 在 keyUse 上会把
        // "对方块使用（开门/开箱）"一起压制（仅怀旧者里世界有特例），于是门开不了。
        // 这里只拦「真正使用手里的道具」；右键方块走 useItemOn，不经过本回调。
        // 烟雾弹在里世界 / 后遗里**允许使用**（用户定案：只能购买与使用烟雾弹）。
        net.fabricmc.fabric.api.event.player.UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer sp)) {
                return net.minecraft.world.InteractionResultHolder.pass(player.getItemInHand(hand));
            }
            SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
            if (!TaiyuanRoles.isTaiyuan(game, sp)) {
                return net.minecraft.world.InteractionResultHolder.pass(sp.getItemInHand(hand));
            }
            TaiyuanRoleData data = TaiyuanRoles.data(sp);
            if (data == null) {
                return net.minecraft.world.InteractionResultHolder.pass(sp.getItemInHand(hand));
            }
            // 里世界只放行通用烟雾弹：2026-12-10 上游删了 SMOKE_PELLET；
            // 幽鹭的 YOULU_SMOKE 是角色技能道具，用户定案「不算烟雾弹」，不放行
            boolean smoke = sp.getItemInHand(hand).is(org.agmas.noellesroles.init.ModItems.SMOKE_GRENADE);
            boolean block = switch (data.getState()) {
                case POSSESSING, GHOST, GHOST_HOLD -> true;
                case REALM, REALM_LOCK -> !smoke;
                default -> false;
            };
            return block
                    ? net.minecraft.world.InteractionResultHolder.fail(sp.getItemInHand(hand))
                    : net.minecraft.world.InteractionResultHolder.pass(sp.getItemInHand(hand));
        });

        // ---------- ⑥ 背包点头像 → 附身 / 切换宿主 ----------
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.registerGlobalReceiver(
                net.xiaoyu.addon.network.TaiyuanPossessC2S.ID,
                (payload, context) -> {
                    ServerPlayer sender = context.player();
                    if (sender == null) {
                        return;
                    }
                    SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sender.level());
                    if (game == null || !game.isRunning()) {
                        return;
                    }
                    if (!TaiyuanRoles.isTaiyuan(game, sender)) {
                        return;
                    }
                    TaiyuanRoleData data = TaiyuanRoles.data(sender);
                    if (data == null) {
                        return;
                    }
                    // 只能在「正常 / 已附身」时发起（切换 = 重新附身）；禁止真死旁观者借附身自我复活
                    if (data.getState() == TaiyuanRoleData.State.NORMAL) {
                        if (!PlayerParticipation.isActive(sender) || sender.isSpectator()) {
                            return;
                        }
                    } else if (data.getState() == TaiyuanRoleData.State.POSSESSING) {
                        if (sender.isSpectator() && !TaiyuanMechanics.isPossessionSpectator(sender)) {
                            return;
                        }
                    } else {
                        return;
                    }
                    if (data.getState() == TaiyuanRoleData.State.POSSESSING
                            && !data.isSwitchReady()) {
                        sender.displayClientMessage(
                                net.minecraft.network.chat.Component.translatable(
                                        "message.xiaoyu.taiyuan.switch_cd",
                                        (data.getSwitchCooldownTicks() + 19) / 20), true);
                        return;
                    }
                    java.util.UUID targetId = payload.target();
                    if (!data.isMarked(targetId)) {
                        return;   // 只能附身已标记的人
                    }
                    ServerPlayer host = TaiyuanMechanics.resolvePlayer(sender.serverLevel(), targetId);
                    if (host == null) {
                        return;
                    }
                    boolean switching = data.getState() == TaiyuanRoleData.State.POSSESSING;
                    if (TaiyuanMechanics.possess(sender, host, data) && switching) {
                        data.startSwitchCooldown();
                        data.sync();
                    }
                });

        // ---------- ⑥b 附身中按 G → 脱离进入里世界；里世界中按 G（/可选退出键）→ 提前结束里世界 ----------
        // 附身者是真旁观者且里世界挂 SKILL_BANED：官方技能链都会直接 return，所以统一改走本包。
        net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.registerGlobalReceiver(
                net.xiaoyu.addon.network.TaiyuanDetachC2S.ID,
                (payload, context) -> {
                    ServerPlayer sender = context.player();
                    if (sender == null || payload.action() == null) {
                        return;
                    }
                    if (sender.hasEffect(ModEffects.TAROT_ASSEMBLY)
                            || (sender.hasEffect(ModEffects.TIME_STOP)
                            && !org.agmas.noellesroles.content.effects.TimeStopEffect.canMovePlayers
                                    .contains(sender.getUUID()))) {
                        return;
                    }
                    SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sender.level());
                    if (game == null || !game.isRunning() || !TaiyuanRoles.isTaiyuan(game, sender)) {
                        return;
                    }
                    TaiyuanRoleData data = TaiyuanRoles.data(sender);
                    if (data == null) {
                        return;
                    }
                    if (sender.isSpectator() && !TaiyuanMechanics.isPossessionSpectator(sender)) {
                        return;
                    }
                    TaiyuanMechanics.handleDetachRequest(sender, data, payload.action());
                });

        // ---------- ⑦ 护盾之后：太渊「真正会死」的这一刻 → 转游魂 ----------
        // 挂 AfterShield*（官方扣完护盾之后才触发）的好处：
        //   · 有盾时官方会先扣盾并 return，这两个事件根本不会触发 ⇒ 不可能「盾没碎就变游魂」；
        //   · 盾扣完仍会死 ⇒ 这里把死亡取消并转游魂，语义就是「护盾扛了一刀，第二刀才化魂」；
        //   · 不需要自己判断普通盾 / 弱效盾 / 疯魔护甲，新增护盾类型也自动兼容。
        // 注意：`forceKillPlayer`（会议、冻死、饿死、处决等）会强制 canDeath，取消无效 ——
        //       这类死法仍按真死亡处理，这是官方语义，不要在这里硬改。
        AfterShieldAllowPlayerDeath.EVENT.register((victim, deathReason) ->
                handlePostShieldTaiyuanDeath(victim, null));
        AfterShieldAllowPlayerDeathWithKiller.EVENT.register((victim, killer, deathReason) ->
                handlePostShieldTaiyuanDeath(victim,
                        killer instanceof ServerPlayer kp ? kp : null));

        // ---------- ⑧ 阵亡后清理附身残留 ----------
        // 为什么必须有：`forceKillPlayer`（会议处决、外部插件）会无视 ⑦ 的 false 直接判死，
        // 于是一个已经是旁观者的太渊还挂着 POSSESSED_BY / 锁在宿主的相机 / 0.45 体型。
        // 后果是「死人替宿主挡刀」+ 死后视角跟着宿主跑。
        OnPlayerDeath.EVENT.register((victim, deathReason) -> {
            if (!(victim instanceof ServerPlayer sp) || sp.level() == null) {
                return;
            }
            SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
            if (game == null) {
                return;
            }
            if (TaiyuanRoles.isTaiyuan(game, sp)) {
                TaiyuanMechanics.cleanupAfterDeath(sp);
            } else if (YouhunRoles.isYouhun(game, sp)) {
                YouhunMechanics.clear(sp);   // 游魂阵亡：相机/隐身/移动锁收回（幂等）
            }
            // 若死者是正在被附身的宿主（如 forceKillPlayer / 环境死），立刻脱离/释放映射并解禁言
            TaiyuanMechanics.onHostDeath(sp);
            YouhunMechanics.onHostDeath(sp);
        });

        // ---------- ⑧b 断线与停服：释放太渊/游魂与宿主的双向占用 ----------
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer sp = handler.getPlayer();
            TaiyuanMechanics.onPlayerDisconnect(sp);
            YouhunMechanics.onPlayerDisconnect(sp);
        });
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer joiner = handler.getPlayer();
            if (joiner == null) {
                return;
            }
            SREGameWorldComponent game = SREGameWorldComponent.KEY.get(joiner.level());
            boolean running = game != null && game.isRunning();
            boolean activeHost = running
                    && (TaiyuanMechanics.isPossessed(joiner) || YouhunMechanics.isHeldHost(joiner));
            boolean activeYouhun = running && YouhunRoles.isYouhun(game, joiner);
            if (!activeHost && !activeYouhun) {
                EffectOwnershipApi.releaseAndRemoveIfOwned(
                        joiner, ModEffects.CHAT_BAN, AddonRoundCleanup.OWNER_TAIYUAN);
                EffectOwnershipApi.releaseAndRemoveIfOwned(
                        joiner, ModEffects.CHAT_BAN, AddonRoundCleanup.OWNER_YOUHUN);
            }
            if (!running) {
                joiner.removeEffect(XiaoyuEffects.HIDDEN);
                joiner.removeEffect(XiaoyuEffects.WRAITH);
                joiner.removeEffect(XiaoyuEffects.HELD);
                for (String owner : new String[] { AddonRoundCleanup.OWNER_TAIYUAN, AddonRoundCleanup.OWNER_YOUHUN }) {
                    EffectOwnershipApi.releaseAndRemoveIfOwned(joiner, ModEffects.MOVE_BANED, owner);
                    EffectOwnershipApi.releaseAndRemoveIfOwned(joiner, ModEffects.SKILL_BANED, owner);
                    EffectOwnershipApi.releaseAndRemoveIfOwned(joiner, ModEffects.USED_BANED, owner);
                    EffectOwnershipApi.releaseAndRemoveIfOwned(joiner, ModEffects.NOSTALGIST_BACKWORLD, owner);
                    EffectOwnershipApi.releaseAndRemoveIfOwned(joiner, MobEffects.INVISIBILITY, owner);
                    EffectOwnershipApi.releaseAndRemoveIfOwned(joiner, MobEffects.MOVEMENT_SPEED, owner);
                }
            }
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            TaiyuanMechanics.clearAll(server);
            YouhunMechanics.clearAll(server);
        });

        // ---------- ⑨ 职业被移除（教父/赌徒/傀儡师/鹈鹕…）→ 立刻清理 ----------
        // ⚠️ 这是本轮修的关键：角色 tick 按"当前职业"分发，职业一换，TaiyuanRoles.tick
        //    就再也不会执行 —— 写在它里面的「检测职业丢失」永远等不到。
        //    所以必须挂官方换职业时**必定触发**的 ModdedRoleRemoved。
        org.agmas.harpymodloader.events.ModdedRoleRemoved.EVENT.register((player, removedRole) -> {
            if (!(player instanceof ServerPlayer sp)) {
                return;
            }
            if (removedRole == TaiyuanRoles.TAIYUAN) {
                TaiyuanRoleData data = TaiyuanRoles.data(sp);
                if (data != null) {
                    TaiyuanMechanics.onRoleLost(sp, data);
                } else {
                    TaiyuanMechanics.cleanupRoleLost(sp);   // 没有 RoleData 也照样清禁制/滤镜/身体
                }
            } else if (removedRole == YouhunRoles.YOUHUN) {
                YouhunMechanics.clear(sp);
            }
        });
    }

    /**
     * 护盾结算之后的太渊阵亡判定：转游魂并取消真死。
     *
     * <p>返回 {@code false} = 取消死亡；{@code true} = 放行（不是太渊 / 已在真死流程 / 不该管）。
     */
    private static boolean handlePostShieldTaiyuanDeath(Player victim, ServerPlayer killer) {
        if (!(victim instanceof ServerPlayer sp)) {
            return true;
        }
        // forceKillPlayer 会忽略 AfterShield 的取消值，强制阵亡必须保持真实阵亡。
        if (ForceDeathContext.isForced(sp)) {
            return true;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
        // 已经转成游魂（第一次调用就改了职业）⇒ 第二次调用直接放行，天然去重
        if (!TaiyuanRoles.isTaiyuan(game, sp)) {
            return true;
        }
        if (TaiyuanMechanics.isReallyDying(sp)) {
            return true;
        }
        TaiyuanRoleData data = TaiyuanRoles.data(sp);
        if (data == null) {
            return true;
        }
        TaiyuanRoleData.State state = data.getState();
        // 附身中 / 里世界在 ① 已处理过（里世界免疫、附身走替抗或里世界），这里不重复
        if (state == TaiyuanRoleData.State.POSSESSING
                || state == TaiyuanRoleData.State.REALM) {
            return true;
        }
        if (state == TaiyuanRoleData.State.GHOST || state == TaiyuanRoleData.State.GHOST_HOLD) {
            return true;
        }
        XiaoyuAddon.LOGGER.info("[太渊上卿] 护盾结算后仍会死 → 转游魂: {} (state={})",
                sp.getName().getString(), state);
        if (!TaiyuanMechanics.enterGhost(sp, data, killer)) {
            XiaoyuAddon.LOGGER.error("[太渊上卿] 转游魂失败，放行原阵亡: {}",
                    sp.getName().getString());
            return true;
        }
        return false;
    }

    /**
     * 太渊自己受到致死伤害时的处理。
     *
     * @return {@code null} 表示"不是太渊，别管"；
     *         {@code true} 放行死亡；{@code false} 取消死亡
     */
    /**
     * 游魂的死亡拦截（用户 2026-10-21）。
     *
     * <p>真正能杀死游魂的只有三条路：
     * <ol>
     * <li>15 秒内没附身（{@code YouhunMechanics.die("wraith_timeout")}）；</li>
     * <li>附身期间被对视 10 秒 / 蹲守 10 秒（{@code die("eye_contact" / "crouch_watch")}）；</li>
     * <li>附身的宿主死亡（{@code die("hold_host_dead")}）。</li>
     * </ol>
     * 这些都是**代码主动调用** {@code GameUtils.killPlayer}，不会走这里的外部击杀。
     * 所以本方法只负责：**外部来源打不死"附身中"的游魂**。
     *
     * @return {@code null} 表示不是附身中的游魂（交给其它逻辑）
     */
    /**
     * 该实体是不是「附身中的太渊」。
     *
     * <p>用于交互/攻击的服务端硬拦：客户端那边虽然已经靠 {@code isPickable()=false}
     * 让他选不中，但只要攻击包真的发到服务端（别的模组、作弊客户端、或者状态同步晚了一拍），
     * 这里仍然要把 `<b>打在本体上</b>` 这件事挡掉。
     */
    private static boolean isUntouchableTaiyuan(net.minecraft.world.entity.Entity target) {
        if (!(target instanceof ServerPlayer sp) || sp.level() == null) {
            return false;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
        if (!TaiyuanRoles.isTaiyuan(game, sp)) {
            return false;
        }
        return TaiyuanMechanics.isUntouchableBody(target);
    }

    private static Boolean handleWraithDeath(Player victim) {
        if (!(victim instanceof ServerPlayer sp)) {
            return null;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
        if (!YouhunRoles.isYouhun(game, sp)) {
            return null;
        }
        YouhunRoleData yh = YouhunRoles.data(sp);
        if (yh == null || yh.getState() != YouhunRoleData.State.HOLD) {
            return null;   // 未附身：正常可被杀
        }
        XiaoyuAddon.LOGGER.debug("[游魂] 附身期间本体被攻击，已免死: {}",
                sp.getName().getString());
        return false;
    }

    private static Boolean handleTaiyuanDeath(Player victim, ServerPlayer killer) {
        if (!(victim instanceof ServerPlayer sp)) {
            return null;
        }
        SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
        if (!TaiyuanRoles.isTaiyuan(game, sp)) {
            return null;
        }
        // ⚠️ 正在「真死亡」流程中：必须放行，否则会被当成"首次致死"再转游魂（死循环）
        if (TaiyuanMechanics.isReallyDying(sp)) {
            return true;
        }
        TaiyuanRoleData data = TaiyuanRoles.data(sp);
        if (data == null) {
            return null;
        }
        TaiyuanRoleData.State state = data.getState();
        // 护盾不再是我们的判断项（交给官方扣），所以这里只记状态与击杀者
        XiaoyuAddon.LOGGER.info("[太渊上卿] 死亡判定(扣盾前): player={} state={} killer={}",
                sp.getName().getString(), state,
                killer == null ? "null" : killer.getName().getString());
        // 用户 2026-10-21：**里世界必须无敌** —— 有些击杀绕过伤害结算直接判死，
        // 所以死亡拦截这里也要挡一次，而不是只靠 ALLOW_DAMAGE。
        if (state == TaiyuanRoleData.State.REALM) {
            return false;
        }
        // 用户 2026-10-21：**附身中的本体不能被打死** —— 他来这一趟就是替宿主挡刀的，
        // 所以直接被击杀时一律转游魂（取消死亡）。这条必须在护盾判定**之前**，
        // 否则只要身上带一点护甲，就会被别人直接打死（之前的 bug）。
        if (state == TaiyuanRoleData.State.POSSESSING) {
            // 2026-10-23 用户实测：附身中的本体仍会被"打到"并因此转形态（游魂 / 里世界）——
            // 玩法上等于"能打中一个看不见、选不中的本体"。既然定位是「旁观式、没有实体」，
            // 这里就直接**静默取消**、状态不变；该分流的是"宿主被杀"（另一个分支）。
            XiaoyuAddon.LOGGER.info(
                    "[太渊上卿] 附身中本体被直杀（本体应不可选中），已静默取消: {} killer={}",
                    sp.getName().getString(),
                    killer == null ? "null" : killer.getName().getString());
            return false;
        }
        if (state == TaiyuanRoleData.State.GHOST || state == TaiyuanRoleData.State.GHOST_HOLD) {
            // 旧版残留状态：真死（留尸体）—— 放行，并清理状态
            XiaoyuAddon.LOGGER.debug("[太渊上卿] 游魂期真死: {}", sp.getName().getString());
            data.setState(TaiyuanRoleData.State.NORMAL, 0);
            data.sync();
            return true;
        }
        // 常态 / 后遗：**先放行**，交给官方把护盾结算完。
        // 官方 `GameMode.killPlayer` 的顺序是：
        //   AllowPlayerDeath* → 扣普通护盾 / 弱效护盾 / 疯魔护甲 → AfterShieldAllowPlayerDeath*
        // 所以「先碎盾、盾碎完再转游魂」这件事**不需要我们预判护盾种类**，
        // 只要把转游魂挂到 AfterShield* 上即可（见 ⑦）。
        // （旧实现在这里自己预判护盾，漏了弱效护盾 ⇒ 带着盾直接变游魂。）
        return true;
    }
}
