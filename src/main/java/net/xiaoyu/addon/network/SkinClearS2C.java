package net.xiaoyu.addon.network;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

import java.util.UUID;

/**
 * 服务端 → 客户端：**清除某玩家身上的「借来的皮肤」**。
 *
 * <h2>为什么必须单独发一条包</h2>
 * 官方 {@code SkinSplitPersonalityComponent} 的同步编码有坑：
 * <pre>
 * writeToSyncNbt:  if (skinToAppearAs != null) tag.putUUID("skin_to_appear_as", …);
 * readFromSyncNbt: if (tag.contains("skin_to_appear_as")) skinToAppearAs = …;
 * </pre>
 * 也就是说 **null 会被编码成"空 tag"，客户端读到空 tag 时什么都不做** ——
 * 「清空」这条同步根本传不过去。别人看着你恢复原皮，是因为对局重置时他们的实体被重建、
 * 组件跟着新建；而你**自己的实体不会重建**，本地那份组件永远留着旧 UUID。
 * 实机症状：对局结束后，自己第三人称看自己还是别人的皮肤，别人看你已经正常。
 *
 * <p>所以清除走这条显式包，客户端收到后直接 {@code clear()} 本地副本。
 */
public record SkinClearS2C(UUID target) implements CustomPacketPayload {

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("skin_clear");

    public static final CustomPacketPayload.Type<SkinClearS2C> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, SkinClearS2C> CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC, SkinClearS2C::target,
                    SkinClearS2C::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
