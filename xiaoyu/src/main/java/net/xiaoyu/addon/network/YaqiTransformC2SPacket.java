package net.xiaoyu.addon.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

import java.util.UUID;

/**
 * 客户端 → 服务端：妖姬在背包里点了一名玩家的头像，请求把 TA 变成动物。
 *
 * <p>对应需求「打开背包点击一名玩家头像」。客户端只负责**发意图**，
 * 服务端在 {@link net.xiaoyu.addon.event.YaqiEvents} 里做全部权威校验：
 * 发起者是不是妖姬、对局是否进行、目标是否合法、冷却是否就绪。
 * 客户端说的任何东西都不被信任。
 *
 * <p>参考实现：源 Mod 的 {@code MorphC2SPacket}（变形者点头像）也是只传目标 UUID。
 */
public record YaqiTransformC2SPacket(UUID target) implements CustomPacketPayload {

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("yaqi_transform");

    public static final CustomPacketPayload.Type<YaqiTransformC2SPacket> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, YaqiTransformC2SPacket> CODEC =
            StreamCodec.composite(
                    net.minecraft.core.UUIDUtil.STREAM_CODEC, YaqiTransformC2SPacket::target,
                    YaqiTransformC2SPacket::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
