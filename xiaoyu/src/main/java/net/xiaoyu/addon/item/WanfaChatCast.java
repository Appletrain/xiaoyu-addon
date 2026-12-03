package net.xiaoyu.addon.item;

import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;

/**
 * 「文本技能」的聊天输入通道 —— 万法符与倒戈者的继承技能共用。
 *
 * <p>模仿者的电报员 / 广播员技能要用玩家输入的文本当参数（官方靠客户端屏幕发包）。
 * 我们没有那个屏幕，所以退一步：触发时提示「请在聊天框输入内容」→
 * 下一条聊天消息被本条拦截当作技能参数（**不广播到公共聊天**），施放后移除等待态。
 *
 * <p>为什么不用 Mixin / 自定义包：Fabric 的 {@code ServerMessageEvents.ALLOW_CHAT_MESSAGE}
 * 就能拿到消息文本并把这条聊天「吃掉」，够用了。
 *
 * <p>2026-10-31 改：等待态里不再只存「符纸手位」，而是存一个 {@code BiConsumer}，
 * 这样倒戈者的继承技能（没有物品、没有手位）也能复用同一条通道。
 */
public final class WanfaChatCast {

    /** 等待玩家输入文本的最长时间（tick）——30 秒。 */
    private static final int TIMEOUT_TICKS = 20 * 30;

    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    private record Pending(ResourceLocation roleId, BiConsumer<ServerPlayer, String> onText, long expireAt) {
    }

    private WanfaChatCast() {
    }

    /** 万法符入口：施放时用同一只手位，施放完扣掉那张符。 */
    public static void expect(ServerPlayer caster, ResourceLocation roleId, InteractionHand hand) {
        expect(caster, roleId,
                (sender, text) -> WanfaTalismanCopiedItem.cast(sender, roleId, hand, text),
                "message.xiaoyu.gao_xiaodi.talisman_need_text");
    }

    /**
     * 通用入口（倒戈者的继承技能走这条）。
     *
     * @param promptKey 提示文案的翻译键（会带一个 {@code %s}：剩余秒数）
     */
    public static void expect(ServerPlayer caster, ResourceLocation roleId,
                              BiConsumer<ServerPlayer, String> onText, String promptKey) {
        PENDING.put(caster.getUUID(),
                new Pending(roleId, onText, caster.level().getGameTime() + TIMEOUT_TICKS));
        caster.displayClientMessage(
                Component.translatable(promptKey, 30).withStyle(ChatFormatting.YELLOW), false);
    }

    /** 对局结束/掉线清理（避免跨局残留）。 */
    public static void clear() {
        PENDING.clear();
    }

    public static void register() {
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, sender, params) -> {
            Pending pending = PENDING.remove(sender.getUUID());
            if (pending == null) {
                return true; // 没在等，正常聊天
            }
            if (sender.level().getGameTime() > pending.expireAt()) {
                sender.displayClientMessage(
                        Component.translatable("message.xiaoyu.gao_xiaodi.talisman_text_timeout")
                                .withStyle(ChatFormatting.RED), true);
                return true; // 超时了，这句话当普通聊天
            }
            String text = message.signedContent();
            if (text == null || text.isBlank()) {
                return true;
            }
            pending.onText().accept(sender, text);
            return false; // 吃掉这条聊天，别广播出去
        });
    }
}
