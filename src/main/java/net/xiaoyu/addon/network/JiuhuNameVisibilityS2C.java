package net.xiaoyu.addon.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** 服务端按观察者视角同步酒狐外观名单与名称模糊名单。 */
public record JiuhuNameVisibilityS2C(List<UUID> foxIds, List<UUID> maskedNameIds)
        implements CustomPacketPayload {

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("jiuhu_name_visibility");
    public static final CustomPacketPayload.Type<JiuhuNameVisibilityS2C> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, JiuhuNameVisibilityS2C> CODEC =
            StreamCodec.of(
                    (buf, payload) -> {
                        writeIds(buf, payload.foxIds());
                        writeIds(buf, payload.maskedNameIds());
                    },
                    buf -> new JiuhuNameVisibilityS2C(readIds(buf), readIds(buf)));

    private static void writeIds(RegistryFriendlyByteBuf buf, List<UUID> ids) {
        buf.writeVarInt(ids.size());
        for (UUID id : ids) {
            buf.writeUUID(id);
        }
    }

    private static List<UUID> readIds(RegistryFriendlyByteBuf buf) {
        int size = buf.readVarInt();
        if (size < 0 || size > 4096) {
            throw new IllegalArgumentException("Invalid Jiuhu UUID list size: " + size);
        }
        List<UUID> ids = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            ids.add(buf.readUUID());
        }
        return List.copyOf(ids);
    }

    public JiuhuNameVisibilityS2C {
        foxIds = List.copyOf(foxIds);
        maskedNameIds = List.copyOf(maskedNameIds);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
