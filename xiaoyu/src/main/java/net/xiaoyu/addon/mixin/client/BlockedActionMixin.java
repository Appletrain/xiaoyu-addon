package net.xiaoyu.addon.mixin.client;

import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.xiaoyu.addon.client.XiaoyuActionGate;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 在**客户端源头**禁掉「使用道具」与「攻击」两个动作。
 *
 * <h2>为什么必须在这一层拦</h2>
 * 用户 2026-10-20 反馈：服务端拦（{@code UseItemCallback} 返回 FAIL）有两个毛病：
 * <ul>
 * <li><b>凭空产生冷却</b>：客户端已经跑完使用逻辑并进了 CD，服务端才拒绝；</li>
 * <li><b>拦不到攻击</b>：左键砍人走 {@code attack}，根本不经过使用回调，刀照样能砍。</li>
 * </ul>
 * 这里直接取消客户端动作本身 ⇒ 包不会发出、不会扣血、不会有任何冷却。
 *
 * <h2>刻意**不拦**的两条（需求明确要求保留）</h2>
 * <ul>
 * <li>{@code useItemOn}（右键方块）= 开门 / 开箱 —— 不在注入范围内，照常可用；</li>
 * <li>{@code interact}（右键实体）= 游魂附身玩家 / 尸体 —— 同样不受影响。</li>
 * </ul>
 *
 * <p><b>例外：烟雾弹</b> —— 里世界状态下手里拿着烟雾弹时**放行**（用户定案）。
 *
 * <p>服务端仍保留一道 {@code UseItemCallback} 兜底（防作弊客户端），
 * 但正常客户端根本不会发出这些包，所以不会再有"空白 CD"。
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class BlockedActionMixin {

    /** 禁「使用手里道具」（右键用枪 / 消耗品 / 药水…）。 */
    @Inject(method = "useItem", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$blockUseItem(Player player, InteractionHand hand,
            CallbackInfoReturnable<InteractionResult> cir) {
        if (XiaoyuActionGate.isItemBlocked(hand)) {
            cir.setReturnValue(InteractionResult.PASS);
        }
    }

    /** 禁「左键攻击」（刀 / 近战）。 */
    @Inject(method = "attack", at = @At("HEAD"), cancellable = true)
    private void xiaoyu$blockAttack(Player player, Entity target, CallbackInfo ci) {
        if (XiaoyuActionGate.isItemBlocked(null)) {
            ci.cancel();
        }
    }
}
