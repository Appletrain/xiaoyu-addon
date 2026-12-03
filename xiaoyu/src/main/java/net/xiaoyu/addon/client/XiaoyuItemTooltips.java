package net.xiaoyu.addon.client;

import net.fabricmc.fabric.api.client.item.v1.ItemTooltipCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.item.AddonItems;

/**
 * 为附属模组的物品挂上描述（tooltip）。
 *
 * 为什么需要这个类：语言文件里写了 {@code item.xiaoyu.<id>.desc} 并**不会自动显示** ——
 * 描述必须是物品自己（或某个 tooltip 回调）把它加进 tooltip 行里。
 * 源 Mod 的做法见 {@code io.wifi.starrailexpress.client.util.TMMItemTooltips}：
 * {@code ItemTooltipCallback.EVENT.register((itemStack, tooltipContext, tooltipType, tooltipList) -> ...)}
 * 再用 {@code TextUtils.getTooltipForItem(item, style)} 追加描述。
 * 本类用同样的回调 + 我们自己的键（避免与源 Mod 耦合）。
 *
 * 颜色用原版物品描述的灰色（{@code ChatFormatting.GRAY}）。
 */
public final class XiaoyuItemTooltips {

    /** 描述文字颜色 —— 原版物品介绍就是灰色 */
    private static final ChatFormatting DESC_COLOR = ChatFormatting.GRAY;

    private XiaoyuItemTooltips() {
    }

    public static void register() {
        ItemTooltipCallback.EVENT.register((stack, tooltipContext, tooltipFlag, tooltipLines) -> {
            String descKey = descKeyOf(stack);
            if (descKey != null) {
                tooltipLines.add(Component.translatable(descKey).withStyle(DESC_COLOR));
            }
        });

        XiaoyuAddon.LOGGER.info("[xiaoyu] 客户端初始化: 物品描述 tooltip 已注册（长虹弓 / 加强版长虹弓 / 仙弓灵矢 / 毒箭）");
    }

    /**
     * 物品 → 描述键。语言文件里三个键都必须存在（校验器会做完整性断言）。
     */
    private static String descKeyOf(ItemStack stack) {
        if (stack.is(AddonItems.CHANGHONG_BOW)) {
            return "item.xiaoyu.changhong_bow.desc";
        }
        if (stack.is(AddonItems.CHANGHONG_BOW_PLUS)) {
            return "item.xiaoyu.changhong_bow_plus.desc";
        }
        if (stack.is(AddonItems.XIAN_ARROW)) {
            return "item.xiaoyu.xian_arrow.desc";
        }
        if (AddonItems.isPoisonArrow(stack)) {
            return "item.xiaoyu.poison_arrow.desc";
        }
        return null;
    }
}
