package net.xiaoyu.addon.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.XiaoyuEffects;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 「伪旁观」：附身中的太渊**不可被选中**，刀 / 枪 / 任何走射线选目标的武器都够不到他。
 *
 * <h2>为什么需要它</h2>
 * 附身时我们用「隐身 + 无敌 + 无碰撞 + 相机锁宿主」模拟旁观，但：
 * <ul>
 * <li>{@code setInvulnerable(true)} 只挡**伤害**，而官方刀/枪走的是
 *     {@code GameUtils.killPlayer(...)} **直接判死**，根本不看伤害；</li>
 * <li>{@code noPhysics} 只取消**碰撞**，**不取消命中箱**；</li>
 * <li>隐身只影响**渲染**，{@code isPickable()} 仍是 {@code true} ⇒ 客户端准星能选中、
 *     服务端射线能打中。结果就是「看不见但打得到」，替抗/强制脱离会被莫名触发。</li>
 * </ul>
 *
 * <h2>为什么注入 {@link LivingEntity} 而不是 {@link Player}</h2>
 * 一手核对 1.21.1 映射（{@code minecraft-merged-*.jar}）：{@code isPickable()} 声明在
 * {@code Entity} 与 {@code LivingEntity}，**{@code Player} 没有覆写**。
 * 往 {@code Player} 注入会找不到方法而启动即崩，所以注在 {@code LivingEntity} 上再用
 * {@code instanceof Player} 收窄。
 *
 * <h2>判定条件（关键：必须排除游魂）</h2>
 * <pre>
 * HIDDEN 有  &&  WRAITH 没有  ⇒  不可选中
 * </pre>
 * {@code xiaoyu:taiyuan_hidden} 覆盖「附身 / 里世界」，{@code xiaoyu:taiyuan_wraith} 只在
 * 游魂身上。游魂规则要求**可被击中**（只有致死伤害才算真死），若只判 {@code HIDDEN}
 * 会把游魂也变成打不到 —— 那驱逐机制就废了。
 *
 * <p>两端都能判定：依据是**同步过去的药水效果**，其它客户端同样知道谁处于附身状态，
 * 所以不需要额外的客户端状态同步，也不需要 {@code isSpectator}（官方把旁观算阵亡）。
 */
@Mixin(LivingEntity.class)
public abstract class UntargetableWhileHeldMixin {

    @Inject(method = "isPickable", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$untargetableWhileHeld(CallbackInfoReturnable<Boolean> cir) {
        if (!((Object) this instanceof Player player)) {
            return;
        }
        // HIDDEN 覆盖「太渊附身 / 太渊里世界 / 游魂」；WRAITH 只在游魂身上。
        // 游魂**未附身**时要可被选中（留反制空间），**附身后**（HELD）才不可选中。
        if (isHidden(player) && (!hasWraith(player) || hasHeld(player))) {
            cir.setReturnValue(false);
        }
    }

    private static boolean hasHeld(Player player) {
        return player.hasEffect(XiaoyuEffects.HELD);
    }

    private static boolean isHidden(Player player) {
        return player.hasEffect(XiaoyuEffects.HIDDEN);
    }

    private static boolean hasWraith(Player player) {
        return player.hasEffect(XiaoyuEffects.WRAITH);
    }
}
