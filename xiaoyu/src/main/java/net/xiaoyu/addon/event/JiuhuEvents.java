package net.xiaoyu.addon.event;

import io.wifi.starrailexpress.cca.SREGameWorldComponent;
import io.wifi.starrailexpress.event.OnPlayerDeath;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.block.AddonBlocks;
import net.xiaoyu.addon.block.JiuhuGomokuBlockEntity;
import net.xiaoyu.addon.entity.JiuhuTombstoneEntity;
import net.xiaoyu.addon.network.JiuhuBindC2S;
import net.xiaoyu.addon.role.behavior.JiuhuMechanics;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;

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
        // ---------- ① 分配职业 → 清背包（留钥匙信件）、清金币、登场台词 ----------
        org.agmas.harpymodloader.events.ModdedRoleAssigned.EVENT.register((player, role) -> {
            if (role == JiuhuRoles.JIUHU && player instanceof ServerPlayer sp) {
                JiuhuMechanics.onAssigned(sp);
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

        // ---------- ②b 右键棋盘的外圈（3×3 的其余 8 格） ----------
        // 棋盘本体只占 1 格：方块自己的 useWithoutItem 只会在点到这一格时触发，
        // 而渲染与 VoxelShape 是 3×3 —— 用户 m02299 反馈「9 格范围只有中间能落子」。
        // 这里兜住外圈：点到任意相邻格时，找周围 3×3 里真正的棋盘并转交。
        //
        // 搜索必须带 y：玩家点外圈时射线多半打在棋盘**正下方**那一格（地板），
        // 只扫同一层永远找不到棋盘（2026-11-30 实测「还是只有中间能下」就是这个原因）。
        UseBlockCallback.EVENT.register((player, world, hand, hitResult) -> {
            if (world.isClientSide() || !(player instanceof ServerPlayer sp)) {
                return InteractionResult.PASS;
            }
            BlockPos clicked = hitResult.getBlockPos();
            // 点到棋盘本体：交给方块自己的 useWithoutItem，避免重复落子
            if (world.getBlockState(clicked).is(AddonBlocks.JIUHU_GOMOKU)) {
                return InteractionResult.PASS;
            }
            for (int dy = -1; dy <= 1; dy++) {
                for (int dx = -1; dx <= 1; dx++) {
                    for (int dz = -1; dz <= 1; dz++) {
                        BlockPos candidate = clicked.offset(dx, dy, dz);
                        if (!world.getBlockState(candidate).is(AddonBlocks.JIUHU_GOMOKU)) {
                            continue;
                        }
                        if (world.getBlockEntity(candidate) instanceof JiuhuGomokuBlockEntity board) {
                            return board.onRightClick(sp, hitResult);
                        }
                    }
                }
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

        // ---------- ④ 阵亡：酒狐死 → 墓碑；主人死 → 解绑/墓碑失效 ----------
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
            } else {
                // 死的是别人：如果他是某个酒狐的主人，按「主人消失」处理
                JiuhuMechanics.onMasterGone(sp.getServer(), sp.getUUID());
            }
        });

        // ---------- ⑤ 退服：主人退服 = 主人消失 ----------
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                JiuhuMechanics.onMasterGone(server, handler.getPlayer().getUUID()));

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
