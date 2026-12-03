package net.xiaoyu.addon.network;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

import java.util.UUID;

/**
 * 客户端 → 服务端：太渊上卿在背包里点了某个**已标记**玩家的头像，
 * 请求附身（或切换）到该玩家身上。
 *
 * <p>仿照源 Mod 的 {@code MorphC2SPacket} / 阿蒙的 {@code AmonSelectTargetC2SPacket}：
 * 客户端只发目标 UUID，**服务端做全部权威校验**（是不是太渊、对局是否进行、
 * 目标是否在标记列表里、切换冷却是否就绪、当前状态是否允许附身）。
 */
public record TaiyuanPossessC2S(UUID target) implements CustomPacketPayload {

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("taiyuan_possess");

    public static final CustomPacketPayload.Type<TaiyuanPossessC2S> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, TaiyuanPossessC2S> CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC, TaiyuanPossessC2S::target,
                    TaiyuanPossessC2S::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
