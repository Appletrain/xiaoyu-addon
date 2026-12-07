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
 * 服务端 → 客户端：调度终端的全量快照。
 *
 * @param json 快照 JSON，结构见 {@code DispatchTerminalAdmin#buildSnapshot()}
 * @param open true = 顺便让客户端弹窗（右键终端时）；false = 只是刷新已开着的界面（保存后回执）
 */
public record DispatchSnapshotS2C(String json, boolean open) implements CustomPacketPayload {

    public static final int MAX_PAYLOAD_BYTES = 1024 * 1024;

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("dispatch_snapshot");

    public static final CustomPacketPayload.Type<DispatchSnapshotS2C> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, DispatchSnapshotS2C> CODEC =
            StreamCodec.of(
                    (buffer, payload) -> {
                        String raw = payload == null || payload.json() == null ? "{}" : payload.json();
                        byte[] bytes = raw.getBytes(StandardCharsets.UTF_8);
                        if (bytes.length <= 0 || bytes.length > MAX_PAYLOAD_BYTES) {
                            throw new EncoderException("Dispatch snapshot exceeds byte limit: " + bytes.length);
                        }
                        buffer.writeVarInt(bytes.length);
                        buffer.writeBytes(bytes);
                        buffer.writeBoolean(payload != null && payload.open());
                    },
                    buffer -> {
                        int length = buffer.readVarInt();
                        int remaining = buffer.readableBytes();
                        if (length <= 0 || length > MAX_PAYLOAD_BYTES || length > remaining - 1) {
                            throw new DecoderException("Invalid dispatch snapshot length: " + length
                                    + " (readable=" + remaining + ")");
                        }
                        byte[] bytes = new byte[length];
                        buffer.readBytes(bytes);
                        boolean open = buffer.readBoolean();
                        return new DispatchSnapshotS2C(new String(bytes, StandardCharsets.UTF_8), open);
                    });

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
