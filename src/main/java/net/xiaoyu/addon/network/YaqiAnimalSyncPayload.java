package net.xiaoyu.addon.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;
import net.xiaoyu.addon.role.state.AnimalForm;

import java.util.UUID;

/**
 * 服务端 → 客户端：同步「某玩家当前是哪种动物形态」。
 *
 * <p>{@code ordinal < 0} 表示**解除**变形（恢复人形）。用负数而不是单独一个包，
 * 是为了让「开始 / 换物种 / 结束」走同一条通路，客户端只需一处逻辑。
 *
 * <p>为什么需要这个包：动物模型是**客户端渲染**的（照搬源 Mod 皮革噶得的做法 ——
 * 客户端用 {@code EntityType.PIG.create(level)} 造一只不入世界的假实体，只借它的模型）。
 * 客户端必须知道"谁是动物、是哪种"，而受害者不是妖姬，
 * 拿不到妖姬的 {@code RoleData}，所以只能由服务端显式广播。
 *
 * <p>用广播（`sendToAll`）而不是按距离发：变形是全场可见的状态，
 * 远处的玩家也该看到那只鸡/猪/猫/狗。
 */
public record YaqiAnimalSyncPayload(UUID player, int ordinal) implements CustomPacketPayload {

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("yaqi_animal_sync");

    public static final CustomPacketPayload.Type<YaqiAnimalSyncPayload> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, YaqiAnimalSyncPayload> CODEC =
            StreamCodec.composite(
                    net.minecraft.core.UUIDUtil.STREAM_CODEC, YaqiAnimalSyncPayload::player,
                    net.minecraft.network.codec.ByteBufCodecs.VAR_INT, YaqiAnimalSyncPayload::ordinal,
                    YaqiAnimalSyncPayload::new);

    /** 构造一条「开始/变更」同步。 */
    public static YaqiAnimalSyncPayload of(UUID player, AnimalForm form) {
        return new YaqiAnimalSyncPayload(player, form.ordinal());
    }

    /** 构造一条「解除」同步。 */
    public static YaqiAnimalSyncPayload cleared(UUID player) {
        return new YaqiAnimalSyncPayload(player, -1);
    }

    /** 该同步是否表示解除变形。 */
    public boolean isCleared() {
        return ordinal < 0;
    }

    /** 解析成物种（仅在未解除时有意义）。 */
    public AnimalForm form() {
        return AnimalForm.byOrdinal(ordinal);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
