package net.xiaoyu.addon.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

/**
 * 服务端 → 客户端：假世真界「倒带」的灰窗遮罩开关。
 *
 * <p>为什么不逐帧发轨迹：倒带的位置已经在服务端逐 tick 传送回放了（真人倒带，不是假人残影），
 * 客户端只需要知道「现在开始播遮罩、什么时候结束」。再发一份轨迹只会多一个不一致来源。
 *
 * <p>客户端自己倒计时，服务端提前打断时补一个 {@link #STOP}（开会/回合结束/掉人）。
 *
 * @param phase {@link #START} 开始倒带 / {@link #STOP} 提前结束 / {@link #DONE} 自然结束（播放淡出）
 * @param ticks 持续 tick（只有 START 用得上）
 */
public record FalseRealmFxS2C(int phase, int ticks) implements CustomPacketPayload {

    /** 倒带开始：遮罩开始播。 */
    public static final int START = 0;
    /** 提前结束：立刻收遮罩（中断路径）。 */
    public static final int STOP = 1;
    /** 自然结束：让遮罩把淡出播完再收。 */
    public static final int DONE = 2;

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("false_realm_fx");

    public static final CustomPacketPayload.Type<FalseRealmFxS2C> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, FalseRealmFxS2C> CODEC =
            StreamCodec.composite(
                    ByteBufCodecs.VAR_INT, FalseRealmFxS2C::phase,
                    ByteBufCodecs.VAR_INT, FalseRealmFxS2C::ticks,
                    FalseRealmFxS2C::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
