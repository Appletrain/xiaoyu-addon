package net.xiaoyu.addon.network;

import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

import java.util.UUID;

import net.xiaoyu.addon.role.behavior.SkinBorrow;
/**
 * 服务端 → 客户端：告诉客户端「这名玩家头顶的名字该显示成什么」。
 *
 * <h2>为什么要自己发包，而不是照抄变形者</h2>
 * 官方变形者（{@code morphling}）改名是**纯客户端**的：客户端读它自己的
 * {@code MorphlingPlayerComponent.disguise}，再用 {@code ClientSkinCache} 把名字换成伪装者。
 * 我们夺舍用的是官方 {@code SkinSplitPersonalityComponent}（{@code SkinBorrow}），
 * 那个组件和「双重人格」修饰符**共用** —— 如果客户端按它改名，
 * 双重人格玩家的名字也会跟着变，等于偷偷改了别的修饰符的行为。
 * 所以夺舍的假名走我们自己的包，只对我们改过的人生效。
 *
 * <h2>为什么名字是字符串而不是 UUID</h2>
 * 宿主可能已经死了（附身尸体夺舍），此时它已不在玩家列表、
 * {@code ClientSkinCache} 里未必还有它的 profile；服务端拿到的名字才是可靠的。
 *
 * @param target 被改名的玩家（夺舍者）
 * @param name   要显示的名字；**空串 = 清除**（对局结束 / 复原时发这个）
 */
public record DisguiseNameS2C(UUID target, String name) implements CustomPacketPayload {

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("disguise_name");

    public static final CustomPacketPayload.Type<DisguiseNameS2C> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, DisguiseNameS2C> CODEC =
            StreamCodec.composite(
                    UUIDUtil.STREAM_CODEC, DisguiseNameS2C::target,
                    ByteBufCodecs.STRING_UTF8, DisguiseNameS2C::name,
                    DisguiseNameS2C::new);

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
