package net.xiaoyu.addon.network;

import io.netty.buffer.Unpooled;
import io.netty.handler.codec.DecoderException;
import io.netty.handler.codec.EncoderException;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.RegistryFriendlyByteBuf;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DispatchCodecTest {

    private static RegistryFriendlyByteBuf newBuf() {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), RegistryAccess.EMPTY);
    }

    @Test
    void applyCodecRoundTripsValidJson() {
        String payloadJson = "{\"session\":\"abc\",\"revision\":3,\"roles\":[],\"modifiers\":[]}";
        RegistryFriendlyByteBuf buf = newBuf();
        DispatchApplyC2S.CODEC.encode(buf, new DispatchApplyC2S(payloadJson));

        DispatchApplyC2S decoded = DispatchApplyC2S.CODEC.decode(buf);
        assertEquals(payloadJson, decoded.json());
        assertEquals(0, buf.readableBytes());
    }

    @Test
    void applyCodecRejectsOversizedAndMalformedLength() {
        String oversized = "{\"pad\":\"" + "a".repeat(DispatchApplyC2S.MAX_BYTES) + "\"}";
        assertThrows(EncoderException.class,
                () -> DispatchApplyC2S.CODEC.encode(newBuf(), new DispatchApplyC2S(oversized)));

        RegistryFriendlyByteBuf zeroLen = newBuf();
        zeroLen.writeVarInt(0);
        assertThrows(DecoderException.class, () -> DispatchApplyC2S.CODEC.decode(zeroLen));

        RegistryFriendlyByteBuf tooLong = newBuf();
        tooLong.writeVarInt(DispatchApplyC2S.MAX_BYTES + 1);
        tooLong.writeZero(16);
        assertThrows(DecoderException.class, () -> DispatchApplyC2S.CODEC.decode(tooLong));

        RegistryFriendlyByteBuf trailingBytes = newBuf();
        byte[] body = "{}".getBytes(StandardCharsets.UTF_8);
        trailingBytes.writeVarInt(body.length);
        trailingBytes.writeBytes(body);
        trailingBytes.writeByte(0x7F);
        assertThrows(DecoderException.class, () -> DispatchApplyC2S.CODEC.decode(trailingBytes));
    }

    @Test
    void snapshotCodecRoundTripsAndRejectsTruncatedOrOversized() {
        String snapJson = "{\"revision\":7,\"roles\":[],\"modifiers\":[]}";
        RegistryFriendlyByteBuf buf = newBuf();
        DispatchSnapshotS2C.CODEC.encode(buf, new DispatchSnapshotS2C(snapJson, true));

        DispatchSnapshotS2C decoded = DispatchSnapshotS2C.CODEC.decode(buf);
        assertEquals(snapJson, decoded.json());
        assertTrue(decoded.open());
        assertEquals(0, buf.readableBytes());

        RegistryFriendlyByteBuf bufClosed = newBuf();
        DispatchSnapshotS2C.CODEC.encode(bufClosed, new DispatchSnapshotS2C(snapJson, false));
        assertFalse(DispatchSnapshotS2C.CODEC.decode(bufClosed).open());

        RegistryFriendlyByteBuf missingOpenFlag = newBuf();
        byte[] bytes = snapJson.getBytes(StandardCharsets.UTF_8);
        missingOpenFlag.writeVarInt(bytes.length);
        missingOpenFlag.writeBytes(bytes);
        assertThrows(DecoderException.class, () -> DispatchSnapshotS2C.CODEC.decode(missingOpenFlag));

        RegistryFriendlyByteBuf declaredTooLarge = newBuf();
        declaredTooLarge.writeVarInt(DispatchSnapshotS2C.MAX_PAYLOAD_BYTES + 1);
        declaredTooLarge.writeZero(8);
        assertThrows(DecoderException.class, () -> DispatchSnapshotS2C.CODEC.decode(declaredTooLarge));
    }
}
