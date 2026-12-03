package net.xiaoyu.addon.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

/**
 * 客户端 → 服务端：附身中按 G **主动脱离**，进入里世界。
 *
 * <p>为什么要单独一个包：附身现在是真正的旁观者，官方技能链对旁观者会直接 return，
 * 原来的「G 走角色技能」这条路在附身期间不一定还能触发。所以脱离改成自己的按键 + 自己的包，
 * 不依赖技能分发。服务端仍然做全部权威校验（是不是太渊、是不是在附身中）。
 */
public record TaiyuanDetachC2S() implements CustomPacketPayload {

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("taiyuan_detach");

    public static final CustomPacketPayload.Type<TaiyuanDetachC2S> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, TaiyuanDetachC2S> CODEC =
            StreamCodec.unit(new TaiyuanDetachC2S());

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
