package net.xiaoyu.addon.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

/**
 * 服务端 → 客户端：推送「破解进度」（对视 / 蹲守）。
 *
 * <p>为什么要有这个包：进度是**按观察者分别累计**的（服务端 {@code WATCH} 表），
 * 以前是 {@code displayClientMessage(…, true)} 打到行动栏 —— 每秒刷 4 次、夹在物品栏上方，
 * 玩家根本看不清还剩多久。现在改成一条 HUD 进度条，服务端每次采样（每 5 tick）推一次。
 *
 * @param kind  {@link #EYE} 对视 / {@link #CROUCH} 蹲守
 * @param ticks 已累计 tick；{@code 0} = 立即清空进度条
 * @param total 达成所需的 tick
 */
public record TaiyuanWatchS2C(int kind, int ticks, int total) implements CustomPacketPayload {

    public static final int EYE = 0;
    public static final int CROUCH = 1;

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("taiyuan_watch");

    public static final CustomPacketPayload.Type<TaiyuanWatchS2C> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, TaiyuanWatchS2C> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, TaiyuanWatchS2C::kind,
                    ByteBufCodecs.VAR_INT, TaiyuanWatchS2C::ticks,
                    ByteBufCodecs.VAR_INT, TaiyuanWatchS2C::total,
                    TaiyuanWatchS2C::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
