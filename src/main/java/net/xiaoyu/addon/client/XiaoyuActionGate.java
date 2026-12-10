package net.xiaoyu.addon.client;

import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
import org.agmas.noellesroles.init.ModItems;

/**
 * 「动作是否被禁止」的客户端判定（供 {@code BlockedActionMixin} 使用）。
 *
 * <p>为什么要客户端拦而不是服务端拦：
 * <ul>
 * <li>服务端拦（{@code UseItemCallback} 返回 FAIL）时，客户端**已经把使用动作做完并进了冷却**
 *     —— 于是出现"空白 CD"；</li>
 * <li>左键攻击（刀）**根本不走**那条路径，所以服务端拦不到，道具照样能砍人。</li>
 * </ul>
 * 只有在客户端把「使用道具」和「攻击」两个动作直接取消掉，才是真正的"不能用道具"：
 * 包不会发出、扣血不会发生、也不会有任何冷却。
 *
 * <p>**不影响的部分**（需求明确要保留的）：
 * <ul>
 * <li>右键<b>方块</b>（开门/开箱）走 {@code MultiPlayerGameMode#useItemOn}，不在本类拦截范围；</li>
 * <li>右键<b>实体</b>（游魂附身玩家/尸体）走 {@code #interact}，同样不受影响。</li>
 * </ul>
 *
 * <p><b>例外：烟雾弹</b> —— 用户 2026-10-20 定案「里世界可以用烟雾弹」，
 * 所以里世界状态下**手里是通用烟雾弹 {@code SMOKE_GRENADE} 时放行**。
 * <p>2026-12-10 上游删掉了 {@code SMOKE_PELLET}；幽鹭的 {@code YOULU_SMOKE} 是角色技能道具，
 * 用户 2026-12-10 明确「不算烟雾弹」，所以不放行。
 * <p>本类只对太渊生效：其它角色没有 {@code TaiyuanRoleData}，方法直接返回 {@code false}，
 * 其它角色进里世界（或任何状态）的背包/攻击行为不受这里影响。
 */
public final class XiaoyuActionGate {

    private XiaoyuActionGate() {
    }

    /**
     * 本地玩家此刻是否禁止「使用道具 / 攻击」。
     *
     * @param hand 正在使用的手（用于判定"是否拿着烟雾弹"）；
     *             {@code null} 表示攻击动作 —— 按主手判定
     */
    public static boolean isItemBlocked(InteractionHand hand) {
        Minecraft minecraft = Minecraft.getInstance();
        var self = minecraft.player;
        if (self == null) {
            return false;
        }
        // ① 妖姬：被变成动物 —— 道具一律禁用（含烟雾弹）
        try {
            if (AnimalDisguiseRenderer.isAnimal(self)) {
                return true;
            }
        } catch (Throwable ignored) {
            // 同步表异常不影响其它判断
        }
        // ② 游魂（独立角色）：靠自己的标记效果判断 —— 效果一定同步到客户端
        try {
            if (self.hasEffect(net.xiaoyu.addon.XiaoyuEffects.WRAITH)) {
                return true;
            }
        } catch (Throwable ignored) {
            // 效果未注册等异常不影响其它判断
        }
        // ③ 太渊：按状态
        TaiyuanRoleData data = TaiyuanClientSupport.localData();
        if (data == null) {
            return false;
        }
        InteractionHand usedHand = hand == null ? InteractionHand.MAIN_HAND : hand;
        ItemStack stack = self.getItemInHand(usedHand);
        return switch (data.getState()) {
            // 里世界：禁一切道具，**烟雾弹例外**（用户定案）
            case REALM -> !isSmoke(stack);
            // 附身 / 游魂 / 游魂附身：全部禁用
            case POSSESSING, GHOST, GHOST_HOLD -> true;
            // 正常 / 后遗结束：不拦
            default -> false;
        };
    }

    /** 兼容旧调用（按主手判定）。 */
    public static boolean isItemBlocked() {
        return isItemBlocked(null);
    }

    /** 是不是烟雾弹。 */
    private static boolean isSmoke(ItemStack stack) {
        return stack != null && !stack.isEmpty()
                && stack.is(ModItems.SMOKE_GRENADE);
    }
}
