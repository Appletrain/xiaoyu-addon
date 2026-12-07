package net.xiaoyu.addon.item;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.xiaoyu.addon.admin.DispatchTerminalAdmin;

import java.util.List;

/**
 * 调度终端：右键打开「角色刷新概率」配置界面。
 *
 * <p>为什么做成物品而不是命令/快捷键：用户明确要求「别人不会误触」——
 * 物品只能由持有人在手上右键，覆盖进配置也不会因为手滑按到某个键就弹出来；
 * 每次右键都由服务端再验一次 **habitrain_core 的菜单门禁**
 * （{@code MenuGateApi#isBlocked}，与核心自己的配置菜单同一道闸，由服主在后台用
 * {@code /habi_api menugate enable} + {@code /habi_api menugate add <玩家>} 开关），
 * 所以就算有人把物品塞给普通玩家也打不开。
 *
 * <p>界面里改的是官方 {@code SpawnInfoConfig} / {@code NoellesRolesConfig}，**下一局生效**，
 * 本局已经摇出来的 {@code ROLE_MAX} 不受影响（用户 2026-10-26 已确认这个语义）。
 */
public class DispatchTerminalItem extends Item {

    public DispatchTerminalItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        // 只在服务端发快照：权限判定、配置读取都在那边；客户端拿到包后再开屏。
        if (!level.isClientSide && player instanceof ServerPlayer serverPlayer) {
            DispatchTerminalAdmin.openFor(serverPlayer);
        }
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> tooltip, TooltipFlag flag) {
        tooltip.add(Component.translatable("item.xiaoyu.dispatch_terminal.desc").withStyle(ChatFormatting.GRAY));
    }
}
