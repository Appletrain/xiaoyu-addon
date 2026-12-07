package net.xiaoyu.addon.item;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.xiaoyu.addon.role.behavior.JiuhuMechanics;

/**
 * 酒狐蛋糕（设计 §8，用户定案 F1/F3）。
 *
 * <p>任何人（含杀手）右键使用都会**直接变成一只新的酒狐**，且这只新酒狐没有主人 ——
 * 原来那只酒狐的主人/好感/墓碑完全不受影响，两只可以共存。
 *
 * <p>为什么单独注册物品而不是复用原版蛋糕：用户明确「要注册新物品（防冲突）」，
 * 原版蛋糕还要能吃、还会被其他模组的「吃」逻辑抓走；这里做成不可食用的一次性道具，
 * 只在 {@link #use} 里触发转化，避免和食物任务/饱食度打架。
 */
public class JiuhuCakeItem extends Item {

    public JiuhuCakeItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        ItemStack stack = player.getItemInHand(hand);
        if (level.isClientSide()) {
            // 客户端先返回 success，否则服务端回包前手臂不会做使用动作
            return InteractionResultHolder.success(stack);
        }
        if (player instanceof ServerPlayer serverPlayer) {
            boolean transformed = JiuhuMechanics.transformIntoFox(serverPlayer);
            if (!transformed) {
                return InteractionResultHolder.fail(stack);
            }
            if (!serverPlayer.getAbilities().instabuild) {
                stack.shrink(1);
            }
        }
        return InteractionResultHolder.success(stack);
    }
}
