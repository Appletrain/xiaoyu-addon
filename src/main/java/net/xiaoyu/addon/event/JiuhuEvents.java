package net.xiaoyu.addon.event;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.event.OnGameEnd;
import io.wifi.starrailexpress.event.OnGameStarted;
import io.wifi.starrailexpress.event.OnPlayerDeath;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import org.agmas.harpymodloader.component.WorldModifierComponent;
import org.agmas.harpymodloader.events.ModifierAssigned;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.entity.JiuhuTombstoneEntity;
import net.xiaoyu.addon.network.JiuhuBindC2S;
import net.xiaoyu.addon.role.behavior.JiuhuMechanics;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;

import net.xiaoyu.addon.role.action.JiuhuGomoku;
import net.xiaoyu.addon.role.action.JiuhuVoice;
/**
 * 酒狐的事件接线（只做「判断 + 转交」，规则都在 {@link JiuhuMechanics}）。
 *
 * <p>死亡部分严格遵守工程 §4 铁律：走 **A 官方判死**，只在 {@code OnPlayerDeath}
 * （判死之后、已是旁观者）里善后，不碰 {@code ALLOW_DAMAGE}，不自己判死。
 */
public final class JiuhuEvents {

    private JiuhuEvents() {
    }

    public static void register() {
        net.xiaoyu.addon.role.behavior.JiuhuNameVisibility.register();
        // 普通随机分配由 cannotBeAppliedTo 过滤，这里拦截强制分配与游戏中手动改修饰符。
        ModifierAssigned.EVENT.register((player, modifier) -> {
            if (!(player instanceof ServerPlayer sp)
                    || modifier != pro.fazeclan.river.stupid_express.constants.SEModifiers.JEB_
                    || !JiuhuRoles.isJiuhu(SREGameWorldComponent.KEY.get(sp.level()), sp)) {
                return;
            }
            WorldModifierComponent modifiers = WorldModifierComponent.KEY.get(sp.level());
            modifiers.removeModifier(sp.getUUID(), modifier);
            XiaoyuAddon.LOGGER.warn("[xiaoyu] 已阻止 JEB_ 分配给酒狐: {}", sp.getGameProfile().getName());
        });

        OnGameStarted.EVENT.register(JiuhuMechanics::startRound);
        OnGameEnd.EVENT.register((level, game) -> JiuhuMechanics.endRound(level));
        ServerLifecycleEvents.SERVER_STOPPING.register(JiuhuMechanics::clearRounds);
        // ---------- ① 分配 / 移除职业 → 初始化与离席清理 ----------
        org.agmas.harpymodloader.events.ModdedRoleAssigned.EVENT.register((player, role) -> {
            if (role == JiuhuRoles.JIUHU && player instanceof ServerPlayer sp) {
                JiuhuMechanics.onAssigned(sp);
                sp.refreshDimensions();
            }
        });
        org.agmas.harpymodloader.events.ModdedRoleRemoved.EVENT.register((player, role) -> {
            if (role == JiuhuRoles.JIUHU && player instanceof ServerPlayer sp) {
                JiuhuMechanics.onFoxRoleRemoved(sp);
                sp.refreshDimensions();
            }
        });

        // ---------- ② 右键：喂食 / 复活 ----------
        UseEntityCallback.EVENT.register((player, world, hand, entity, hitResult) -> {
            if (entity instanceof JiuhuTombstoneEntity tomb) {
                if (world.isClientSide() || !(player instanceof ServerPlayer sp)) {
                    return InteractionResult.PASS;
                }
                return JiuhuMechanics.tryRevive(sp, tomb);
            }
            if (entity instanceof Player target
                    && JiuhuRoles.isJiuhu(SREGameWorldComponent.KEY.get(target.level()), target)) {
                ItemStack held = player.getItemInHand(hand);
                boolean edible = JiuhuMechanics.isEdibleOrDrinkable(held);
                if (world.isClientSide()) {
                    // 客户端也必须「吃掉」这次交互：否则原版会继续走 useItem，喂食者把自己的食物吃了。
                    // 客户端不知道酒狐饿不饿，所以这里只按「手里是吃的」判断，真正的判定在服务端。
                    return edible ? InteractionResult.SUCCESS : InteractionResult.PASS;
                }
                if (!(player instanceof ServerPlayer sp) || !edible || !(target instanceof ServerPlayer fox)) {
                    return InteractionResult.PASS;
                }
                return JiuhuMechanics.tryFeed(sp, fox, held);
            }
            return InteractionResult.PASS;
        });

        // ---------- ③ 酒狐不能自己吃喝（只能被喂） ----------
        UseItemCallback.EVENT.register((player, world, hand) -> {
            ItemStack stack = player.getItemInHand(hand);
            if (world.isClientSide() || !(player instanceof ServerPlayer sp)) {
                return net.minecraft.world.InteractionResultHolder.pass(stack);
            }
            if (!JiuhuRoles.isJiuhu(SREGameWorldComponent.KEY.get(sp.level()), sp)) {
                return net.minecraft.world.InteractionResultHolder.pass(stack);
            }
            if (JiuhuMechanics.isEdibleOrDrinkable(stack)) {
                sp.displayClientMessage(
                        net.minecraft.network.chat.Component.translatable("message.xiaoyu.jiuhu.no_self_eat"), true);
                return net.minecraft.world.InteractionResultHolder.fail(stack);
            }
            return net.minecraft.world.InteractionResultHolder.pass(stack);
        });

        // ---------- ④ 阵亡：酒狐死 → 墓碑；若死者兼任别只酒狐的主人也触发解绑/墓碑失效 ----------
        OnPlayerDeath.EVENT.register((victim, deathReason) -> {
            if (!(victim instanceof ServerPlayer sp)) {
                return;
            }
            SREGameWorldComponent game = SREGameWorldComponent.KEY.get(sp.level());
            if (game == null) {
                return;
            }
            if (JiuhuRoles.isJiuhu(game, sp)) {
                JiuhuMechanics.onFoxDeath(sp);
            }
            // 不论死者是不是另一只酒狐：只要他是任何酒狐的主人，都按「主人消失」处理
            JiuhuMechanics.onMasterGone(sp.getServer(), sp.getUUID());
        });

        // ---------- ⑤ 连接事件：退服清棋盘/试听/认主；重连补清离线期间失效状态 ----------
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer sp = handler.getPlayer();
            net.xiaoyu.addon.role.action.JiuhuVoice.stopPreview(sp);
            net.xiaoyu.addon.role.action.JiuhuGomoku.clearBoard(sp);
            JiuhuMechanics.onMasterGone(server, sp.getUUID());
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) ->
                JiuhuMechanics.onPlayerJoin(handler.getPlayer()));

        // ---------- ⑥ E 面板点头像 → 认主 ----------
        ServerPlayNetworking.registerGlobalReceiver(JiuhuBindC2S.ID, (payload, context) -> {
            ServerPlayer sender = context.player();
            sender.server.execute(() -> JiuhuMechanics.bindMaster(sender, payload.target()));
        });

        // ---------- ⑦ 每秒一次：刷到吃喝任务时主动索要 ----------
        // 只在"刚刷到"那一刻喊一句，靠 tickBegging 里的 BEGGING 表做边沿检测。
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 20 != 0) {
                return;
            }
            JiuhuMechanics.tickBegging(server);
            // 变声：每 5 秒给活着的酒狐补一次氦气效果（官方插件负责真正的变调）
            net.xiaoyu.addon.role.action.JiuhuVoice.tick(server);
        });

        XiaoyuAddon.LOGGER.info("[xiaoyu] 酒狐事件已注册：喂食 / 墓碑复活 / 禁自吃喝 / 认主");
    }
}
