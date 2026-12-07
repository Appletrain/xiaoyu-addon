package net.xiaoyu.addon.network;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

import java.util.UUID;

/**
 * 客户端 → 服务端：酒狐在 E 面板里点了某个「喂过我的人」的头像，请求认主。
 *
 * <p>和太渊的 {@link TaiyuanPossessC2S} 同一套做法：客户端只发目标 UUID，
 * 服务端做全部权威校验（是不是酒狐、有没有主人、目标是否真的喂过我、目标是否还活着）。
 */
public record JiuhuBindC2S(UUID target) implements CustomPacketPayload {

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("jiuhu_bind");

    public static final CustomPacketPayload.Type<JiuhuBindC2S> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, JiuhuBindC2S> CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC, JiuhuBindC2S::target,
                    JiuhuBindC2S::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
