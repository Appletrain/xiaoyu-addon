package net.xiaoyu.addon.mixin;

import io.wifi.starrailexpress.cca.SREPlayerTaskComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.role.catalog.JiuhuRoles;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.Map;
import java.util.Set;

/**
 * 酒狐专属：把「吃东西 / 喝水」两类任务的刷新权重抬到约 50%（小鱼 2026-12-06）。
 *
 * <p>为什么走 Mixin：官方的任务池选择写在 {@code generateTaskInternal} 内部（先按
 * {@code 1/timesGotten} 与心情算权重，再轮盘赌），没有任何事件或 API 能改权重；
 * 这里在方法返回处直接替换结果，只作用于酒狐，其他角色一律放行。
 *
 * <p>为什么不改 {@code timesGotten}：那是跨角色共享的统计，改它会污染别人的任务曲线。
 */
@Mixin(SREPlayerTaskComponent.class)
public abstract class JiuhuTaskBiasMixin {

    /** 目标概率：约一半的刷新给出 EAT / DRINK。 */
    @Unique
    private static final float XIAOYU$CONSUME_CHANCE = 0.5F;

    @Shadow
    @Final
    private Map<SREPlayerTaskComponent.Task, SREPlayerTaskComponent.TrainTask> tasks;

    @Shadow
    @Final
    private Player player;

    @Shadow
    private Set<String> getDisabledTasks() {
        throw new AssertionError();
    }

    @Shadow
    private SREPlayerTaskComponent.TrainTask createTaskInstance(SREPlayerTaskComponent.Task task) {
        throw new AssertionError();
    }

    @Inject(method = "generateTaskInternal", at = @At("RETURN"), cancellable = true)
    private void xiaoyu$biasConsumeTasks(CallbackInfoReturnable<SREPlayerTaskComponent.TrainTask> cir) {
        if (!(player instanceof ServerPlayer serverPlayer) || !JiuhuRoles.isJiuhu(serverPlayer)) {
            return;
        }
        if (serverPlayer.getRandom().nextFloat() >= XIAOYU$CONSUME_CHANCE) {
            return;
        }
        // 已经在做的任务不会再刷（官方同样跳过），被禁用的也要跳过
        Set<String> disabledTasks = getDisabledTasks();
        boolean eatFree = !tasks.containsKey(SREPlayerTaskComponent.Task.EAT)
                && (disabledTasks == null || !disabledTasks.contains(SREPlayerTaskComponent.Task.EAT.name()));
        boolean drinkFree = !tasks.containsKey(SREPlayerTaskComponent.Task.DRINK)
                && (disabledTasks == null || !disabledTasks.contains(SREPlayerTaskComponent.Task.DRINK.name()));
        if (!eatFree && !drinkFree) {
            return;
        }
        SREPlayerTaskComponent.Task pick;
        if (eatFree && drinkFree) {
            pick = serverPlayer.getRandom().nextBoolean()
                    ? SREPlayerTaskComponent.Task.EAT
                    : SREPlayerTaskComponent.Task.DRINK;
        } else {
            pick = eatFree ? SREPlayerTaskComponent.Task.EAT : SREPlayerTaskComponent.Task.DRINK;
        }
        cir.setReturnValue(createTaskInstance(pick));
    }
}
