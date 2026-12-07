package net.xiaoyu.addon.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

/**
 * 服务端 → 客户端：一次性特效提示（目前只有「替抗」）。
 *
 * <p>为什么不用 title：替抗发生在一瞬间，原版 title 会占住屏幕中央 4 秒、还会顶掉别的 title
 * （游魂附身时正好也在打 title）。这里用一条轻量的屏幕边框闪光 + 中央短字，
 * 明确、不挡视线、也不和 title 抢位置。
 *
 * @param kind {@link #ABSORB} 替宿主挡下伤害
 */
public record TaiyuanFxS2C(int kind) implements CustomPacketPayload {

    /** 替抗：太渊替宿主吃下这一刀。 */
    public static final int ABSORB = 0;

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("taiyuan_fx");

    public static final CustomPacketPayload.Type<TaiyuanFxS2C> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, TaiyuanFxS2C> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, TaiyuanFxS2C::kind,
                    TaiyuanFxS2C::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
