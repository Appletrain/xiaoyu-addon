package net.xiaoyu.addon.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.xiaoyu.addon.role.behavior.Traitors;
/**
 * 服务端 → 客户端：同步「倒戈者名单」（被万业真血拉到杀手侧的玩家）。
 *
 * <p>为什么必须同步：{@code mixin\TraitorFactionMixin} 改的是 {@code SREGameWorldComponent} 的阵营入口，
 * 而**这个组件客户端也有**（客户端读同一套接口判断「谁是杀手、谁能被本能标记」）。
 * 但客户端拿不到我们的 {@link net.xiaoyu.addon.role.behavior.Traitors} 静态表 ——
 * 不同步的话，服务端侧胜负/免小脑是对的，客户端仍把倒戈者当好人（本能不标红、结算分栏排错）。
 *
 * <p>发包时机：① 有人被拉起时广播给全场；② 玩家进服时补发一次全量。
 * 空表也要发（清场：对局结束 {@code Traitors.clear()} 之后进服的客户端不该继承旧名单）。
 *
 * @param ids 本局全部倒戈者的 UUID（顺序无关）
 */
public record TraitorListS2C(List<UUID> ids) implements CustomPacketPayload {

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("traitor_list");

    public static final CustomPacketPayload.Type<TraitorListS2C> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, TraitorListS2C> CODEC =
            StreamCodec.of(
                    (buf, payload) -> {
                        buf.writeVarInt(payload.ids().size());
                        for (UUID id : payload.ids()) {
                            buf.writeUUID(id);
                        }
                    },
                    buf -> {
                        int size = buf.readVarInt();
                        List<UUID> ids = new ArrayList<>(Math.max(size, 0));
                        for (int i = 0; i < size; i++) {
                            ids.add(buf.readUUID());
                        }
                        return new TraitorListS2C(List.copyOf(ids));
                    });

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
