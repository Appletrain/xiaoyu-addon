package net.xiaoyu.addon.network;

import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

import java.nio.charset.StandardCharsets;

/**
 * 客户端 → 服务端：调度终端里按下「保存」后提交的整份配置。
 *
 * <p>只发 JSON，**全部校验都在服务端**（权限、角色是否存在、该角色是否允许进配置、范围钳制），
 * 与源 Mod 的 {@code MorphC2SPacket} 同思路：客户端永远只是「建议」。
 */
public record DispatchApplyC2S(String json) implements CustomPacketPayload {

    public static final int MAX_BYTES = 24 * 1024;

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("dispatch_apply");

    public static final CustomPacketPayload.Type<DispatchApplyC2S> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, DispatchApplyC2S> CODEC =
            StreamCodec.of(
                    (buffer, payload) -> {
                        String raw = payload == null || payload.json() == null ? "{}" : payload.json();
                        byte[] bytes = raw.getBytes(StandardCharsets.UTF_8);
                        if (bytes.length <= 0 || bytes.length > MAX_BYTES) {
                            throw new EncoderException("Dispatch submission exceeds the byte limit");
                        }
                        buffer.writeVarInt(bytes.length);
                        buffer.writeBytes(bytes);
                    },
                    buffer -> {
                        int length = buffer.readVarInt();
                        if (length <= 0 || length > MAX_BYTES || length != buffer.readableBytes()) {
                            throw new DecoderException("Invalid dispatch submission length");
                        }
                        byte[] bytes = new byte[length];
                        buffer.readBytes(bytes);
                        return new DispatchApplyC2S(new String(bytes, StandardCharsets.UTF_8));
                    });

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
