package net.xiaoyu.addon.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

import java.nio.charset.StandardCharsets;

/**
 * 服务端 → 客户端：调度终端的全量快照。
 *
 * <p>为什么不用 {@code ByteBufCodecs.STRING_UTF8}：它默认上限 32767 字节，
 * 而快照包含**所有已注册角色**（本模组 + 别的 addon + JSON 自定义角色），角色多时会超。
 * 这里自己按 VarInt + UTF-8 字节数组编码，没有长度天花板。
 *
 * @param json 快照 JSON，结构见 {@code DispatchTerminalAdmin#buildSnapshot()}
 * @param open true = 顺便让客户端弹窗（右键终端时）；false = 只是刷新已开着的界面（保存后回执）
 */
public record DispatchSnapshotS2C(String json, boolean open) implements CustomPacketPayload {

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("dispatch_snapshot");

    public static final CustomPacketPayload.Type<DispatchSnapshotS2C> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, DispatchSnapshotS2C> CODEC =
            StreamCodec.of(
                    (buffer, payload) -> {
                        byte[] bytes = payload.json().getBytes(StandardCharsets.UTF_8);
                        buffer.writeVarInt(bytes.length);
                        buffer.writeBytes(bytes);
                        buffer.writeBoolean(payload.open());
                    },
                    buffer -> {
                        byte[] bytes = new byte[buffer.readVarInt()];
                        buffer.readBytes(bytes);
                        return new DispatchSnapshotS2C(new String(bytes, StandardCharsets.UTF_8),
                                buffer.readBoolean());
                    });

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
