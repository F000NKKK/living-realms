package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;

import io.github.f000nkkk.livingrealms.platform.ui.UiRequest;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class WandUiRequestCodecTest {

    private static final UUID TICKET = new UUID(Long.MIN_VALUE, Long.MAX_VALUE);
    private static final UiRequest<WandUiAction> OPEN = new UiRequest<WandUiAction>(TICKET, WandUiAction.Simple.OPEN);

    @Test
    void preservesTicketAndActionWithStablePrefix() {
        assertArrayEquals(ByteBuffer.allocate(18).putLong(Long.MIN_VALUE).putLong(Long.MAX_VALUE)
                .put((byte) 1).put((byte) 0).array(), WandUiRequestCodec.encode(OPEN));
        for (var action : List.<WandUiAction>of(WandUiAction.Simple.OPEN, new WandUiAction.Mode(RealmWandMode.EDIT),
                new WandUiAction.Type(new NamespacedId("test", "road"), true),
                new WandUiAction.Target(WandUiAction.Operation.CONFIRM_EDIT, new UUID(7, 9), new Revision(42)))) {
            var request = new UiRequest<WandUiAction>(TICKET, action);
            assertEquals(request, WandUiRequestCodec.decode(WandUiRequestCodec.encode(request)));
        }
        var max = new UiRequest<WandUiAction>(TICKET,
                new WandUiAction.Type(new NamespacedId("x", "a".repeat(253)), false));
        assertEquals(273, WandUiRequestCodec.MAX_BYTES);
        assertEquals(273, WandUiRequestCodec.encode(max).length);
        assertEquals(max, WandUiRequestCodec.decode(WandUiRequestCodec.encode(max)));
    }

    @Test
    void readinessAnnouncementHasReservedZeroTicketAndStableTag() {
        assertEquals(new UUID(0, 0), WandUiAction.HELLO_TICKET);
        var hello = new UiRequest<WandUiAction>(WandUiAction.HELLO_TICKET, WandUiAction.Simple.HELLO);
        assertArrayEquals(ByteBuffer.allocate(18).putLong(0).putLong(0)
                .put((byte) 1).put((byte) 20).array(), WandUiRequestCodec.encode(hello));
        assertEquals(hello, WandUiRequestCodec.decode(WandUiRequestCodec.encode(hello)));
    }

    @Test
    void advancedOpeningCarriesItsOwnNonce() {
        var request = new UiRequest<WandUiAction>(TICKET, WandUiAction.Simple.ADVANCED_OPEN);
        assertArrayEquals(ByteBuffer.allocate(18).putLong(Long.MIN_VALUE).putLong(Long.MAX_VALUE)
                .put((byte) 1).put((byte) 23).array(), WandUiRequestCodec.encode(request));
        assertEquals(request, WandUiRequestCodec.decode(WandUiRequestCodec.encode(request)));
    }

    @Test
    void typedDecodePreservesNestedErrorsAndTicket() {
        assertTrue(WandUiRequestCodec.decodeResult(null).isErrAnd(e -> e == UiError.PACKET_LENGTH));
        assertTrue(WandUiRequestCodec.decodeResult(new byte[17]).isErrAnd(e -> e == UiError.PACKET_LENGTH));
        assertTrue(WandUiRequestCodec.decodeResult(new byte[274]).isErrAnd(e -> e == UiError.PACKET_LENGTH));
        var bytes = WandUiRequestCodec.encode(OPEN);
        assertTrue(WandUiRequestCodec.decodeResult(bytes).isOkAnd(OPEN::equals));
        bytes[16] = 2;
        assertTrue(WandUiRequestCodec.decodeResult(bytes).isErrAnd(e -> e == UiError.PACKET_VERSION));
        bytes[16] = 1;
        bytes[17] = 24;
        assertTrue(WandUiRequestCodec.decodeResult(bytes).isErrAnd(e -> e == UiError.PACKET_LENGTH));
        bytes[17] = 25;
        assertTrue(WandUiRequestCodec.decodeResult(bytes).isErrAnd(e -> e == UiError.PACKET_LENGTH));
        bytes[17] = 26;
        assertTrue(WandUiRequestCodec.decodeResult(bytes).isErrAnd(e -> e == UiError.PACKET_TAG));
        var target = new UiRequest<WandUiAction>(TICKET, new WandUiAction.Target(
                WandUiAction.Operation.INSPECT, new UUID(7, 9), new Revision(42)));
        assertTrue(WandUiRequestCodec.decodeResult(WandUiRequestCodec.encode(target)).isOkAnd(target::equals));
        var type = new UiRequest<WandUiAction>(TICKET,
                new WandUiAction.Type(new NamespacedId("test", "road"), true));
        assertTrue(WandUiRequestCodec.decodeResult(WandUiRequestCodec.encode(type)).isOkAnd(type::equals));
    }

    @Test
    void captureIntentPreservesTicketAndRejectsTruncatedAndInvalidRevision() {
        var request = new UiRequest<WandUiAction>(TICKET, new WandUiAction.Target(
                WandUiAction.Operation.CAPTURE_SAMPLE, new UUID(7, 9), new Revision(42)));
        byte[] bytes = WandUiRequestCodec.encode(request);
        assertArrayEquals(ByteBuffer.allocate(42).putLong(Long.MIN_VALUE).putLong(Long.MAX_VALUE)
                .put((byte) 1).put((byte) 24).putLong(7).putLong(9).putLong(42).array(), bytes);
        assertTrue(WandUiRequestCodec.decodeResult(bytes).isOkAnd(request::equals));
        assertTrue(WandUiRequestCodec.decodeResult(Arrays.copyOf(bytes, bytes.length - 1))
                .isErrAnd(e -> e == UiError.PACKET_LENGTH));
        ByteBuffer.wrap(bytes).putLong(bytes.length - Long.BYTES, -1);
        assertTrue(WandUiRequestCodec.decodeResult(bytes).isErrAnd(e -> e == UiError.PACKET_REVISION));
    }

    @Test
    void typedRequestEncodingPreservesNestedErrors() {
        assertTrue(WandUiRequestCodec.encodeResult(OPEN).isOkAnd(bytes ->
                Arrays.equals(bytes, WandUiRequestCodec.encode(OPEN))));
        var invalid = new UiRequest<WandUiAction>(TICKET, new WandUiAction.Type(
                new NamespacedId("x", "a".repeat(254)), false));
        assertTrue(WandUiRequestCodec.encodeResult(invalid).isErrAnd(e -> e == UiError.PACKET_ID));
    }

    @Test
    void rejectsMalformedEnvelopeAndNestedAction() {
        var bytes = WandUiRequestCodec.encode(OPEN);
        assertThrows(IllegalArgumentException.class, () -> WandUiRequestCodec.decode(Arrays.copyOf(bytes, 17)));
        assertThrows(IllegalArgumentException.class, () -> WandUiRequestCodec.decode(new byte[274]));
        assertThrows(IllegalArgumentException.class, () -> WandUiRequestCodec.decode(Arrays.copyOf(bytes, 19)));
        bytes[16] = 2;
        assertThrows(IllegalArgumentException.class, () -> WandUiRequestCodec.decode(bytes));
        bytes[16] = 1;
        bytes[17] = (byte) 255;
        assertThrows(IllegalArgumentException.class, () -> WandUiRequestCodec.decode(bytes));
        assertThrows(IllegalArgumentException.class, () -> WandUiRequestCodec.encode(new UiRequest<WandUiAction>(TICKET,
                new WandUiAction.Type(new NamespacedId("x", "a".repeat(254)), false))));
        assertThrows(NullPointerException.class, () -> WandUiRequestCodec.decode(null));
        assertThrows(NullPointerException.class, () -> WandUiRequestCodec.encode(null));
        assertThrows(NullPointerException.class, () -> new UiRequest<WandUiAction>(null, WandUiAction.Simple.OPEN));
        assertThrows(NullPointerException.class, () -> new UiRequest<WandUiAction>(TICKET, null));
    }
}
