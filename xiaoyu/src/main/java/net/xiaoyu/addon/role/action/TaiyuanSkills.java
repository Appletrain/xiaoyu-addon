package net.xiaoyu.addon.role.action;

import io.wifi.starrailexpress.api.NormalRole;
import io.wifi.starrailexpress.api.RoleSkill;
import io.wifi.starrailexpress.api.SRERole;
import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.XiaoyuAddon;

import java.util.List;

import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import net.xiaoyu.addon.role.catalog.TaiyuanRoles;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
/**
 * 太渊上卿的【G】技能。
 *
 * <p>**一个键、多种行为**（按当前状态分派）：
 * <table border="1">
 * <tr><th>状态</th><th>按 G</th></tr>
 * <tr><td>{@code NORMAL} / {@code REALM_LOCK}</td><td>标记身前 2 格内的一名玩家</td></tr>
 * <tr><td>{@code POSSESSING}</td><td>主动脱离附身 → 进入里世界</td></tr>
 * <tr><td>{@code NORMAL} + 按住 Shift + 能量 ≥ 300</td><td>释放大招【疯魔】</td></tr>
 * <tr><td>其它</td><td>无效（游魂/里世界禁止一切技能）</td></tr>
 * </table>
 *
 * <p>⚠️ Shift+G 没有新增键位：SRE 的技能请求只带"按了技能键"，服务端自己读
 * {@code player.isShiftKeyDown()}。这样符合源 Mod「尽量不新增按键」的约定。
 */
public final class TaiyuanSkills {

    public static final net.minecraft.resources.ResourceLocation SKILL_ID =
            XiaoyuAddon.id("taiyuan_g");

    private TaiyuanSkills() {
    }

    public static java.util.List<com.habitrain.core.api.role.v2.skill.RoleSkillSpec> specs() {
        if (definition == null) {
            definition = build();
        }
        return List.of(com.habitrain.core.api.role.v2.skill.RoleSkillSpec.of(definition));
    }

    private static RoleSkill.Definition definition;

    private static RoleSkill.Definition build() {
        return RoleSkill.skill(SKILL_ID, "skill.xiaoyu.taiyuan.g", ctx -> {
            ServerPlayer player = ctx.player();
            if (player == null || player.isSpectator()) {
                return false;
            }
            SREGameWorldComponent game = SREGameWorldComponent.KEY.get(player.level());
            if (game == null || !game.isRunning()) {
                return false;
            }
            // ⚠️ 2026-10-21 兼容：太渊转化成游魂后，旧的 TaiyuanRoleData **可能还在**
            //    （RoleData 按玩家存档，不随职业切换清空）。
            //    所以这里必须校验"当前真的是太渊"，否则游魂还能用标记/大招。
            if (!TaiyuanRoles.isTaiyuan(game, player)) {
                return false;
            }
            TaiyuanRoleData data = TaiyuanRoles.data(player);
            if (data == null) {
                return false;
            }
            // 里世界结束后的技能冷却
            if (data.getSkillCooldownTicks() > 0) {
                player.displayClientMessage(Component.translatable(
                        "message.xiaoyu.taiyuan.skill_cd",
                        Math.max(1, (data.getSkillCooldownTicks() + 19) / 20)), true);
                return false;
            }
            return handle(player, data, player.isShiftKeyDown());
        })
                // 真实门槛在状态机里（能量/状态），技能本身的冷却保持 0，避免误挡
                .cooldownSeconds(0)
                // 2026-10-25：HUD 行改为自绘四项列表（client\TaiyuanSkillListHud.java）。
                // 官方统一技能 HUD 画不出「Y 退出里世界」，所以这一行必须关掉，否则会重复显示。
                .showOnHud(false)
                .announceToSelf(true)
                .build();
    }

    /** 技能实际逻辑（也供事件层复用）。 */
    public static boolean handle(ServerPlayer player, TaiyuanRoleData data, boolean shift) {
        return switch (data.getState()) {
            case POSSESSING -> {
                // 主动脱离 → 里世界
                TaiyuanMechanics.detachToRealm(player, data);
                yield true;
            }
            case NORMAL, REALM_LOCK -> {
                if (shift) {
                    yield tryUltimate(player, data);
                }
                yield tryMark(player, data);
            }
            case GHOST, GHOST_HOLD -> {
                player.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable(
                                "message.xiaoyu.taiyuan.no_skill_in_ghost"), true);
                yield false;
            }
            case REALM -> {
                player.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable(
                                "message.xiaoyu.taiyuan.no_skill_in_realm"), true);
                yield false;
            }
        };
    }

    /** 标记：身前 {@link TaiyuanRoleData#MARK_RANGE} 格内、视线朝向的最近玩家。 */
    private static boolean tryMark(ServerPlayer player, TaiyuanRoleData data) {
        if (data.getMarks().size() >= TaiyuanRoleData.MARK_LIMIT) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable(
                            "message.xiaoyu.taiyuan.mark_full"), true);
            return false;
        }
        ServerPlayer target = findMarkTarget(player);
        if (target == null) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable(
                            "message.xiaoyu.taiyuan.mark_no_target"), true);
            return false;
        }
        if (data.isMarked(target.getUUID())) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable(
                            "message.xiaoyu.taiyuan.mark_dup"), true);
            return false;
        }
        data.addMark(target.getUUID());
        data.sync();
        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable(
                        "message.xiaoyu.taiyuan.mark_ok", target.getName(),
                        data.getMarks().size(), TaiyuanRoleData.MARK_LIMIT), true);
        XiaoyuAddon.LOGGER.debug("[太渊上卿] 标记 {} -> {}", player.getName().getString(),
                target.getName().getString());
        return true;
    }

    /** 找标记目标：**准星对准的那个玩家**（手感与监察员一致，但判定放在服务端）。
     *
     * <p>2026-10-25 二次修改：用户要求跟监察员一样用准星。
     * 监察员的做法是客户端读 {@code client.hitResult} 把 UUID 发上来、服务端只校验存活/冷却
     * （{@code ModPacketsReciever} 里零距离校验）。这里**不采纳**那种做法：太渊的标记会解锁
     * <b>远距离附身</b>，一个可伪造的 UUID 等于「隔着墙/半张图直接标记警长再 TP 进去」，
     * 作弊客户端随便发一个就能赢。所以改成在服务端重放同一条准星射线：手感一样，没有信任面。
     *
     * <p>reach 取实体交互距离（默认 3 格）而不是 2 格——准星能指到 3 格的目标，
     * 若服务端只认 2 格，会出现「准星明明对上了却提示没目标」。
     * 方块遮挡也算进射线里：被墙/玻璃/栅栏挡住时标不到，与准星看到的完全一致。 */
    public static ServerPlayer findMarkTarget(ServerPlayer player) {
        net.minecraft.server.level.ServerLevel level = player.serverLevel();
        net.minecraft.world.phys.Vec3 eye = player.getEyePosition();
        double reach = Math.max(TaiyuanRoleData.MARK_RANGE, player.entityInteractionRange());
        net.minecraft.world.phys.Vec3 end = eye.add(player.getViewVector(1.0f).scale(reach));
        // 准星被方块挡住时，射线只能走到挡住的位置
        net.minecraft.world.phys.BlockHitResult blockHit = level.clip(
                new net.minecraft.world.level.ClipContext(eye, end,
                        net.minecraft.world.level.ClipContext.Block.COLLIDER,
                        net.minecraft.world.level.ClipContext.Fluid.NONE, player));
        if (blockHit.getType() != net.minecraft.world.phys.HitResult.Type.MISS) {
            end = blockHit.getLocation();
        }
        ServerPlayer best = null;
        double bestSqr = Double.MAX_VALUE;
        for (ServerPlayer other : level.players()) {
            if (other == player) {
                continue;
            }
            // 附身中的太渊是 SPECTATOR，准星本来也拾取不到
            if (other.isSpectator()) {
                continue;
            }
            if (!io.wifi.starrailexpress.game.GameUtils.isPlayerAliveAndSurvival(other)) {
                continue;
            }
            java.util.Optional<net.minecraft.world.phys.Vec3> hit =
                    other.getBoundingBox().inflate(0.1D).clip(eye, end);
            if (hit.isEmpty()) {
                continue;   // 准星没对着这个人
            }
            double sqr = hit.get().distanceToSqr(eye);
            if (sqr < bestSqr) {
                bestSqr = sqr;
                best = other;
            }
        }
        return best;
    }

    /** 大招【疯魔】：能量 ≥ 300，且**非附身、非里世界**。 */
    private static boolean tryUltimate(ServerPlayer player, TaiyuanRoleData data) {
        if (!data.canUseUltimate()) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable(
                            "message.xiaoyu.taiyuan.ult_not_ready",
                            data.getEnergy(), TaiyuanRoleData.ULT_COST), true);
            return false;
        }
        data.consumeUltimate();
        var psycho = io.wifi.starrailexpress.cca.SREPlayerPsychoComponent.KEY.get(player);
        boolean started = psycho.startPsycho();
        if (started) {
            // 用户 2026-10-22：**只改太渊的疯魔音效**（其它角色不动）。
            // 逐人发声音包，声源在接收者自己身上 ⇒ 全维度都能听见（长虹仙同款）。
            broadcastFrenzySound(player);
        }
        if (!started) {
            player.displayClientMessage(
                    net.minecraft.network.chat.Component.translatable(
                            "message.xiaoyu.taiyuan.ult_failed"), true);
            // 失败就把能量退回去
            data.addEnergy(TaiyuanRoleData.ULT_COST);
            data.sync();
            return false;
        }
        data.sync();
        player.displayClientMessage(
                net.minecraft.network.chat.Component.translatable(
                        "message.xiaoyu.taiyuan.ult_start"), true);
        XiaoyuAddon.LOGGER.info("[太渊上卿] 大招疯魔: {}", player.getName().getString());
        return true;
    }
    /**
     * 疯魔音效的音量。
     *
     * <p>2026-10-24 用户：「疯魔声音改小到三分之一，有点吵」。原来是 1.0F 的满音量、
     * 且逐人发在接收者自己身上（无距离衰减），实际听感远超普通音效，所以直接砍到 1/3。
     */
    private static final float FRENZY_VOLUME = 1.0F / 3.0F;

    /**
     * 疯魔开启音效（仅太渊）。逐人发 {@code ClientboundSoundPacket}，
     * 声源坐标 = 接收者自身坐标 ⇒ 无距离衰减，全维度可听（与长虹仙一致）。
     */
    private static void broadcastFrenzySound(ServerPlayer player) {
        try {
            ServerLevel level = player.serverLevel();
            var sound = net.minecraft.core.registries.BuiltInRegistries.SOUND_EVENT.wrapAsHolder(
                    net.xiaoyu.addon.sound.AddonSounds.TAIYUAN_FRENZY);
            for (ServerPlayer viewer : level.players()) {
                viewer.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(
                        sound,
                        net.minecraft.sounds.SoundSource.PLAYERS,
                        viewer.getX(), viewer.getY(), viewer.getZ(),
                        FRENZY_VOLUME, 1.0F, viewer.getRandom().nextLong()));
            }
            XiaoyuAddon.LOGGER.info("[太渊上卿] 开启疯魔，已给 {} 名玩家播放音效",
                    level.players().size());
        } catch (Throwable t) {
            XiaoyuAddon.LOGGER.warn("[太渊上卿] 疯魔音效播放失败: {}", t.toString());
        }
    }
}