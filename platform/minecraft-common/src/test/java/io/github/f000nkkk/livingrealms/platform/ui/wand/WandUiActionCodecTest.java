package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;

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

final class WandUiActionCodecTest {

    private static final NamespacedId ID = new NamespacedId("livingrealms", "roadway");
    private static final UUID ZONE = new UUID(Long.MIN_VALUE, Long.MAX_VALUE);
    private static final Revision REVISION = new Revision(Long.MAX_VALUE);

    @Test
    void stableActionTagsAndRoundTrips() {
        var simple = List.of(WandUiAction.Simple.OPEN, WandUiAction.Simple.CREATE,
                WandUiAction.Simple.CLEAR_SELECTION, WandUiAction.Simple.CLEAR_TARGET,
                WandUiAction.Simple.RESET_LAYERS);
        for (int tag = 0; tag < simple.size(); tag++) {
            var action = simple.get(tag);
            assertArrayEquals(new byte[]{1, (byte) tag}, WandUiActionCodec.encode(action));
            assertEquals(action, WandUiActionCodec.decode(WandUiActionCodec.encode(action)));
        }
        assertArrayEquals(new byte[]{1, 19}, WandUiActionCodec.encode(WandUiAction.Simple.CLOSE));
        assertEquals(WandUiAction.Simple.CLOSE, WandUiActionCodec.decode(new byte[]{1, 19}));
        assertArrayEquals(new byte[]{1, 20}, WandUiActionCodec.encode(WandUiAction.Simple.HELLO));
        assertEquals(WandUiAction.Simple.HELLO, WandUiActionCodec.decode(new byte[]{1, 20}));
        assertArrayEquals(new byte[]{1, 21}, WandUiActionCodec.encode(WandUiAction.Simple.RECOVER));
        assertEquals(WandUiAction.Simple.RECOVER, WandUiActionCodec.decode(new byte[]{1, 21}));
        assertArrayEquals(new byte[]{1, 22}, WandUiActionCodec.encode(WandUiAction.Simple.HUD_OPEN));
        assertEquals(WandUiAction.Simple.HUD_OPEN, WandUiActionCodec.decode(new byte[]{1, 22}));
        assertArrayEquals(new byte[]{1, 23}, WandUiActionCodec.encode(WandUiAction.Simple.ADVANCED_OPEN));
        assertEquals(WandUiAction.Simple.ADVANCED_OPEN, WandUiActionCodec.decode(new byte[]{1, 23}));
        var modes = List.of(RealmWandMode.CREATE, RealmWandMode.VIEW, RealmWandMode.EDIT);
        for (int index = 0; index < modes.size(); index++) {
            var action = new WandUiAction.Mode(modes.get(index));
            assertArrayEquals(new byte[]{1, (byte) (5 + index)}, WandUiActionCodec.encode(action));
            assertEquals(action, WandUiActionCodec.decode(WandUiActionCodec.encode(action)));
        }
        var actions = List.of(new WandUiAction.Type(ID, false), new WandUiAction.Type(ID, true),
                new WandUiAction.Layer(ID, true), new WandUiAction.Layer(ID, false));
        for (int index = 0; index < actions.size(); index++) {
            var action = actions.get(index);
            var bytes = WandUiActionCodec.encode(action);
            assertEquals(8 + index, bytes[1]);
            assertEquals(action, WandUiActionCodec.decode(bytes));
        }
        var operations = List.of(WandUiAction.Operation.INSPECT, WandUiAction.Operation.BEGIN_EDIT,
                WandUiAction.Operation.CANCEL_EDIT, WandUiAction.Operation.CONFIRM_EDIT,
                WandUiAction.Operation.REFRESH, WandUiAction.Operation.REQUEST_DELETE, WandUiAction.Operation.DELETE);
        for (int index = 0; index < operations.size(); index++) {
            var action = new WandUiAction.Target(operations.get(index), ZONE, REVISION);
            var bytes = WandUiActionCodec.encode(action);
            assertArrayEquals(ByteBuffer.allocate(26).put((byte) 1).put((byte) (12 + index))
                    .putLong(Long.MIN_VALUE).putLong(Long.MAX_VALUE).putLong(Long.MAX_VALUE).array(), bytes);
            assertEquals(action, WandUiActionCodec.decode(bytes));
        }
        var capture = new WandUiAction.Target(WandUiAction.Operation.CAPTURE_SAMPLE, ZONE, REVISION);
        var captureBytes = WandUiActionCodec.encode(capture);
        assertArrayEquals(ByteBuffer.allocate(26).put((byte) 1).put((byte) 24)
                .putLong(Long.MIN_VALUE).putLong(Long.MAX_VALUE).putLong(Long.MAX_VALUE).array(), captureBytes);
        assertEquals(capture, WandUiActionCodec.decode(captureBytes));
        assertTrue(WandUiActionCodec.decodeResult(Arrays.copyOf(captureBytes, 25))
                .isErrAnd(e -> e == UiError.PACKET_LENGTH));
    }

    @Test
    void coordinateActionPreservesSignedLogicalCornersAndRejectsMalformedLength() {
        var first = new io.github.f000nkkk.livingrealms.core.spatial.BlockPoint(Integer.MIN_VALUE, -64, 42);
        var second = new io.github.f000nkkk.livingrealms.core.spatial.BlockPoint(Integer.MAX_VALUE, 319, -17);
        var action = new WandUiAction.Coordinates(first, second);
        var bytes = WandUiActionCodec.encode(action);
        assertArrayEquals(ByteBuffer.allocate(26).put((byte) 1).put((byte) 25)
                .putInt(Integer.MIN_VALUE).putInt(-64).putInt(42).putInt(Integer.MAX_VALUE).putInt(319).putInt(-17).array(), bytes);
        assertEquals(action, WandUiActionCodec.decode(bytes));
        assertTrue(WandUiActionCodec.decodeResult(Arrays.copyOf(bytes, 25)).isErrAnd(e -> e == UiError.PACKET_LENGTH));
        assertTrue(WandUiActionCodec.decodeResult(Arrays.copyOf(bytes, 27)).isErrAnd(e -> e == UiError.PACKET_LENGTH));
        assertThrows(NullPointerException.class, () -> new WandUiAction.Coordinates(null, second));
        assertThrows(NullPointerException.class, () -> new WandUiAction.Coordinates(first, null));
    }

    @Test
    void validatesMaximumLengthAndRejectsMalformedRequests() {
        var max = new WandUiAction.Type(new NamespacedId("x", "a".repeat(253)), false);
        assertEquals(257, WandUiActionCodec.MAX_BYTES);
        assertEquals(WandUiActionCodec.MAX_BYTES, WandUiActionCodec.encode(max).length);
        assertEquals(max, WandUiActionCodec.decode(WandUiActionCodec.encode(max)));
        var oversized = new WandUiAction.Type(new NamespacedId("x", "a".repeat(254)), true);
        assertThrows(IllegalArgumentException.class, () -> WandUiActionCodec.encode(oversized));
        assertThrows(IllegalArgumentException.class, () -> WandUiActionCodec.decode(new byte[1]));
        assertThrows(IllegalArgumentException.class, () -> WandUiActionCodec.decode(new byte[258]));
        assertThrows(IllegalArgumentException.class, () -> WandUiActionCodec.decode(new byte[]{2, 0}));
        assertThrows(IllegalArgumentException.class, () -> WandUiActionCodec.decode(new byte[]{1, 26}));
        assertThrows(IllegalArgumentException.class, () -> WandUiActionCodec.decode(new byte[]{1, 0, 0}));
        assertThrows(IllegalArgumentException.class, () -> WandUiActionCodec.decode(new byte[]{1, 8}));
        assertThrows(IllegalArgumentException.class, () -> WandUiActionCodec.decode(new byte[]{1, 9, -1}));
        var target = WandUiActionCodec.encode(new WandUiAction.Target(WandUiAction.Operation.DELETE, ZONE, REVISION));
        assertThrows(IllegalArgumentException.class, () -> WandUiActionCodec.decode(Arrays.copyOf(target, 25)));
        assertThrows(IllegalArgumentException.class, () -> WandUiActionCodec.decode(Arrays.copyOf(target, 27)));
        ByteBuffer.wrap(target).putLong(18, -1);
        assertThrows(IllegalArgumentException.class, () -> WandUiActionCodec.decode(target));
    }

    @Test
    void malformedInputUsesTypedErrorsWithoutThrowing() {
        assertTrue(WandUiActionCodec.decodeResult(null).isErrAnd(e -> e == UiError.PACKET_LENGTH));
        assertTrue(WandUiActionCodec.decodeResult(new byte[]{1}).isErrAnd(e -> e == UiError.PACKET_LENGTH));
        assertTrue(WandUiActionCodec.decodeResult(new byte[]{2, 0}).isErrAnd(e -> e == UiError.PACKET_VERSION));
        assertTrue(WandUiActionCodec.decodeResult(new byte[]{1, 26}).isErrAnd(e -> e == UiError.PACKET_TAG));
        assertTrue(WandUiActionCodec.decodeResult(new byte[]{1, 0, 0}).isErrAnd(e -> e == UiError.PACKET_LENGTH));
        assertTrue(WandUiActionCodec.decodeResult(new byte[]{1, 8}).isErrAnd(e -> e == UiError.PACKET_ID));
        assertTrue(WandUiActionCodec.decodeResult(new byte[]{1, 10, -1}).isErrAnd(e -> e == UiError.PACKET_ID));
        assertTrue(WandUiActionCodec.decodeResult(new byte[]{1, 12}).isErrAnd(e -> e == UiError.PACKET_LENGTH));
        var target = WandUiActionCodec.encode(new WandUiAction.Target(WandUiAction.Operation.DELETE, ZONE, REVISION));
        ByteBuffer.wrap(target).putLong(18, -1);
        assertTrue(WandUiActionCodec.decodeResult(target).isErrAnd(e -> e == UiError.PACKET_REVISION));
        assertTrue(WandUiActionCodec.decodeResult(new byte[]{1, 0}).isOkAnd(a -> a == WandUiAction.Simple.OPEN));
    }

    @Test
    void arbitraryBoundedBytesNeverThrowAndSuccessfulDecodesAreCanonical() {
        var random = new java.util.Random(0x4c52L);
        for (int i = 0; i < 4000; i++) {
            var bytes = new byte[random.nextInt(WandUiActionCodec.MAX_BYTES + 2)];
            random.nextBytes(bytes);
            if (bytes.length > 0) {
                bytes[0] = 1;
            }
            WandUiActionCodec.decodeResult(bytes).inspect(action ->
                    assertArrayEquals(bytes, WandUiActionCodec.encode(action)));
        }
    }

    @Test
    void typedEncodingReturnsExactOwnedBytesAndRejectsOversizedIds() {
        var type = new WandUiAction.Type(ID, false);
        assertTrue(WandUiActionCodec.encodeResult(type).isOkAnd(bytes ->
                Arrays.equals(bytes, WandUiActionCodec.encode(type))));
        var oversized = new NamespacedId("x", "a".repeat(254));
        assertTrue(WandUiActionCodec.encodeResult(new WandUiAction.Type(oversized, false))
                .isErrAnd(e -> e == UiError.PACKET_ID));
        assertTrue(WandUiActionCodec.encodeResult(new WandUiAction.Layer(oversized, true))
                .isErrAnd(e -> e == UiError.PACKET_ID));
        var first = WandUiActionCodec.encode(WandUiAction.Simple.OPEN);
        first[0] = 0;
        assertArrayEquals(new byte[]{1, 0}, WandUiActionCodec.encode(WandUiAction.Simple.OPEN));
    }

    @Test
    void rejectsNullContracts() {
        assertThrows(NullPointerException.class, () -> WandUiActionCodec.encode(null));
        assertThrows(NullPointerException.class, () -> WandUiActionCodec.decode(null));
        assertThrows(NullPointerException.class, () -> new WandUiAction.Mode(null));
        assertThrows(NullPointerException.class, () -> new WandUiAction.Type(null, false));
        assertThrows(NullPointerException.class, () -> new WandUiAction.Layer(null, true));
        assertThrows(NullPointerException.class, () -> new WandUiAction.Target(null, ZONE, REVISION));
        assertThrows(NullPointerException.class, () -> new WandUiAction.Target(WandUiAction.Operation.DELETE, null, REVISION));
        assertThrows(NullPointerException.class, () -> new WandUiAction.Target(WandUiAction.Operation.DELETE, ZONE, null));
    }
}
