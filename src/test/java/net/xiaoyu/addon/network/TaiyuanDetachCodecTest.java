package net.xiaoyu.addon.network;

import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.xiaoyu.addon.role.behavior.TaiyuanMechanics;
import net.xiaoyu.addon.role.state.TaiyuanRoleData;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class TaiyuanDetachCodecTest {

    private static RegistryFriendlyByteBuf newBuf() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
    }

    @Test
    void codecRoundTripsBothActionsAndRejectsUnknownWireId() {
        for (TaiyuanDetachC2S.Action action : TaiyuanDetachC2S.Action.values()) {
            RegistryFriendlyByteBuf buf = newBuf();
            TaiyuanDetachC2S.CODEC.encode(buf, new TaiyuanDetachC2S(action));

            TaiyuanDetachC2S decoded = TaiyuanDetachC2S.CODEC.decode(buf);
            assertEquals(action, decoded.action());
            assertEquals(0, buf.readableBytes());
        }

        RegistryFriendlyByteBuf invalid = newBuf();
        invalid.writeVarInt(99);
        assertNull(TaiyuanDetachC2S.CODEC.decode(invalid).action());
    }

    @Test
    void resolveDetachActionEnforcesStrictStateMatching() {
        assertEquals(TaiyuanDetachC2S.Action.DETACH_TO_REALM,
                TaiyuanMechanics.resolveDetachAction(
                        TaiyuanRoleData.State.POSSESSING,
                        TaiyuanDetachC2S.Action.DETACH_TO_REALM));

        // 延迟连按 G 时，残留的 DETACH_TO_REALM 不能误取消刚进入的里世界
        assertNull(TaiyuanMechanics.resolveDetachAction(
                TaiyuanRoleData.State.REALM,
                TaiyuanDetachC2S.Action.DETACH_TO_REALM));

        // 里世界中显式按 G（或独立退出键）发 EXIT_REALM 才允许提前退出
        assertEquals(TaiyuanDetachC2S.Action.EXIT_REALM,
                TaiyuanMechanics.resolveDetachAction(
                        TaiyuanRoleData.State.REALM,
                        TaiyuanDetachC2S.Action.EXIT_REALM));

        // 非里世界状态不接受 EXIT_REALM；常态与游魂状态均拒绝任何脱离动作
        assertNull(TaiyuanMechanics.resolveDetachAction(
                TaiyuanRoleData.State.POSSESSING,
                TaiyuanDetachC2S.Action.EXIT_REALM));
        assertNull(TaiyuanMechanics.resolveDetachAction(
                TaiyuanRoleData.State.NORMAL,
                TaiyuanDetachC2S.Action.DETACH_TO_REALM));
        assertNull(TaiyuanMechanics.resolveDetachAction(
                TaiyuanRoleData.State.NORMAL,
                TaiyuanDetachC2S.Action.EXIT_REALM));
        assertNull(TaiyuanMechanics.resolveDetachAction(
                TaiyuanRoleData.State.REALM_LOCK,
                TaiyuanDetachC2S.Action.EXIT_REALM));
        assertNull(TaiyuanMechanics.resolveDetachAction(
                TaiyuanRoleData.State.POSSESSING,
                null));
    }
}
