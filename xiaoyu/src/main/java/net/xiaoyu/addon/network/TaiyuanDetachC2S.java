package net.xiaoyu.addon.network;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.xiaoyu.addon.XiaoyuAddon;

/**
 * 客户端 → 服务端：太渊上卿附身中按 G 主动脱离进入里世界，或在里世界中按 G（/可选退出键）提前结束里世界。
 *
 * <p>为什么要单独一个包：
 * <ul>
 *   <li>附身是真正的旁观者，官方技能链对旁观者会直接 return；</li>
 *   <li>里世界挂有 {@code SKILL_BANED}，官方技能链与客户端 {@code MobEffectKeyMixin} 都会拦截技能键。</li>
 * </ul>
 * 携带显式 {@link Action}（脱离进里世界 / 退出里世界），服务端按当前状态严格校验，
 * 避免网络延迟下连续按 G 时把刚进入的 15 秒里世界误取消。
 */
public record TaiyuanDetachC2S(Action action) implements CustomPacketPayload {

    public enum Action {
        /** 附身中按 G：主动脱离附身并进入 15 秒里世界。 */
        DETACH_TO_REALM(0),
        /** 里世界中按 G（或玩家自绑的里世界退出键）：提前结束里世界。 */
        EXIT_REALM(1),
        /**
         * 「按当前状态该做什么就做什么」。
         *
         * <p>为什么需要它：客户端手里的 {@link net.xiaoyu.addon.role.state.TaiyuanRoleData#getState()}
         * 是同步值，附身/进入里世界的那一瞬间可能还没到，按状态挑动作会挑错——按了 G
         * 要么一个包都不发（状态还是 NORMAL），要么把「脱离」发成「退出」。改成把决定权
         * 交给服务端（状态唯一权威），客户端只负责「我按了」。
         */
        AUTO(2);

        private final int wireId;

        Action(int wireId) {
            this.wireId = wireId;
        }

        public int wireId() {
            return wireId;
        }

        public static Action fromWireId(int wireId) {
            for (Action value : values()) {
                if (value.wireId == wireId) {
                    return value;
                }
            }
            return null;
        }
    }

    public static final ResourceLocation PAYLOAD_ID = XiaoyuAddon.id("taiyuan_detach");

    public static final CustomPacketPayload.Type<TaiyuanDetachC2S> ID =
            new CustomPacketPayload.Type<>(PAYLOAD_ID);

    public static final StreamCodec<RegistryFriendlyByteBuf, TaiyuanDetachC2S> CODEC =
            StreamCodec.of(
                    (buf, payload) -> buf.writeVarInt(payload.action() == null ? -1 : payload.action().wireId()),
                    buf -> new TaiyuanDetachC2S(Action.fromWireId(buf.readVarInt())));

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return ID;
    }
}
