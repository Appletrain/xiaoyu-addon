package net.xiaoyu.addon.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import io.wifi.starrailexpress.api.GameMode;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.event.ForceDeathContext;
import org.spongepowered.asm.mixin.Mixin;

/**
 * 为同步 SRE 判死事件提供 forceDeath 上下文。
 *
 * <p>AllowPlayerDeath 与 AfterShield 事件没有 forceDeath 参数，而 SRE 会在强制阵亡时
 * 忽略它们的取消结果。太渊需要在事件中避免先转游魂再被强制阵亡，所以在完整调用范围
 * 内记录标记，并用 finally 保证嵌套判死或异常时都能恢复上下文。
 */
@Mixin(GameMode.class)
public abstract class ForceDeathContextMixin {

    @WrapMethod(method = "killPlayer(Lnet/minecraft/world/entity/player/Player;Z"
            + "Lnet/minecraft/world/entity/player/Player;Lnet/minecraft/resources/ResourceLocation;Z)V")
    private void xiaoyu$trackForceDeath(Player victim, boolean spawnBody, Player killer,
            ResourceLocation deathReason, boolean forceDeath, Operation<Void> original) {
        ForceDeathContext.push(victim, forceDeath);
        try {
            original.call(victim, spawnBody, killer, deathReason, forceDeath);
        } finally {
            ForceDeathContext.pop();
        }
    }
}
