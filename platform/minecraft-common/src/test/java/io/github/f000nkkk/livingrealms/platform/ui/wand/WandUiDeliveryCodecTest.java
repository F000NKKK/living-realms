package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import io.github.f000nkkk.livingrealms.platform.ui.UiActionFeedback;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class WandUiDeliveryCodecTest {

    private static final UUID SESSION = new UUID(Long.MIN_VALUE, Long.MAX_VALUE);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ROAD = new NamespacedId("test", "road");
    private static final WandUiState STATE = new WandUiState(new UUID(1, 2), WORLD,
            RealmWandMode.CREATE, ROAD, List.of(ROAD), List.of(), none(), false, none(), none());

    @Test
    void distinguishesOpeningFromRefreshWithoutChangingStateEncoding() {
        var state = WandUiStateCodec.encode(STATE);
        for (boolean open : new boolean[]{true, false}) {
            var delivery = new WandUiDelivery(open, SESSION, STATE);
            var bytes = WandUiDeliveryCodec.encode(delivery);
            assertEquals(state.length + 26, bytes.length);
            assertEquals(open ? 1 : 0, bytes[0]);
            assertArrayEquals(ByteBuffer.allocate(16).putLong(Long.MIN_VALUE).putLong(Long.MAX_VALUE).array(),
                    Arrays.copyOfRange(bytes, 1, 17));
            assertEquals(0, bytes[17]);
            assertArrayEquals(state, Arrays.copyOfRange(bytes, 26, bytes.length));
            assertEquals(delivery, WandUiDeliveryCodec.decode(bytes));
            assertEquals(open, delivery.open());
        }
        var hud = new WandUiDelivery(WandUiDelivery.Kind.HUD_OPEN, SESSION, STATE, none());
        var hudBytes = WandUiDeliveryCodec.encode(hud);
        assertEquals(2, hudBytes[0]);
        assertEquals(state.length + 26, hudBytes.length);
        assertEquals(hud, WandUiDeliveryCodec.decode(hudBytes));
        assertTrue(hud.open());
        var advanced = new WandUiDelivery(WandUiDelivery.Kind.ADVANCED_OPEN, SESSION, STATE, none());
        var advancedBytes = WandUiDeliveryCodec.encode(advanced);
        assertEquals(3, advancedBytes[0]);
        assertEquals(state.length + 26, advancedBytes.length);
        assertEquals(advanced, WandUiDeliveryCodec.decode(advancedBytes));
        assertTrue(advanced.open());
        assertThrows(IllegalArgumentException.class, () -> new WandUiDelivery(WandUiDelivery.Kind.ADVANCED_OPEN,
                SESSION, STATE, some(new UiActionFeedback(SESSION, UiActionFeedback.Outcome.ACCEPTED))));
        assertThrows(NullPointerException.class, () -> new WandUiDelivery(null, SESSION, STATE, none()));
        assertThrows(IllegalArgumentException.class, () -> new WandUiDelivery(WandUiDelivery.Kind.HUD_OPEN,
                SESSION, STATE, some(new UiActionFeedback(SESSION, UiActionFeedback.Outcome.ACCEPTED))));
        assertEquals(WandUiStateCodec.MAX_BYTES + 42, WandUiDeliveryCodec.MAX_BYTES);
    }

    @Test
    void preservesFeedbackTagsAndOriginalTicket() {
        var request = new UUID(33, 44);
        var state = WandUiStateCodec.encode(STATE);
        var outcomes = new UiActionFeedback.Outcome[]{UiActionFeedback.Outcome.ACCEPTED,
                UiActionFeedback.Outcome.REJECTED, UiActionFeedback.Outcome.STALE, UiActionFeedback.Outcome.FAILED};
        for (int i = 0; i < outcomes.length; i++) {
            var result = some(new UiActionFeedback(request, outcomes[i]));
            var delivery = new WandUiDelivery(false, SESSION, STATE, result);
            var bytes = WandUiDeliveryCodec.encode(delivery);
            assertEquals(state.length + 42, bytes.length);
            assertEquals(i + 1, bytes[17]);
            assertArrayEquals(ByteBuffer.allocate(16).putLong(33).putLong(44).array(),
                    Arrays.copyOfRange(bytes, 18, 34));
            assertArrayEquals(state, Arrays.copyOfRange(bytes, 42, bytes.length));
            assertEquals(delivery, WandUiDeliveryCodec.decode(bytes));
            assertThrows(IllegalArgumentException.class, () -> new WandUiDelivery(true, SESSION, STATE, result));
            bytes[0] = 1;
            assertThrows(IllegalArgumentException.class, () -> WandUiDeliveryCodec.decode(bytes));
        }
    }

    @Test
    void typedEnvelopeAndNestedErrorsKeepTheirMeaning() {
        var delivery = new WandUiDelivery(false, SESSION, STATE,
                some(new UiActionFeedback(SESSION, UiActionFeedback.Outcome.ACCEPTED)));
        var bytes = WandUiDeliveryCodec.encode(delivery);
        assertTrue(WandUiDeliveryCodec.decodeResult(bytes).isOkAnd(delivery::equals));
        assertTrue(WandUiDeliveryCodec.decodeResult(null).isErrAnd(e -> e == UiError.PACKET_LENGTH));
        var invalid = bytes.clone();
        invalid[0] = 4;
        assertTrue(WandUiDeliveryCodec.decodeResult(invalid).isErrAnd(e -> e == UiError.PACKET_TAG));
        invalid[0] = 1;
        assertTrue(WandUiDeliveryCodec.decodeResult(invalid).isErrAnd(e -> e == UiError.PACKET_FLAGS));
        invalid[0] = 0;
        invalid[17] = 99;
        assertTrue(WandUiDeliveryCodec.decodeResult(invalid).isErrAnd(e -> e == UiError.PACKET_TAG));
        invalid[17] = 1;
        invalid[42] = 99;
        assertTrue(WandUiDeliveryCodec.decodeResult(invalid).isErrAnd(e -> e == UiError.PACKET_VERSION));
        for (int length = 0; length < bytes.length; length++) {
            assertTrue(WandUiDeliveryCodec.decodeResult(Arrays.copyOf(bytes, length)).isErr());
        }
    }

    @Test
    void sequenceRoundTripsAndInvalidValuesAreTypedErrors() {
        for (long sequence : new long[]{1, 2, Long.MAX_VALUE}) {
            var delivery = new WandUiDelivery(true, SESSION, STATE, none(), sequence);
            var bytes = WandUiDeliveryCodec.encode(delivery);
            assertEquals(sequence, ByteBuffer.wrap(bytes).getLong(18));
            assertEquals(delivery, WandUiDeliveryCodec.decode(bytes));
        }
        for (long invalid : new long[]{0, -1, Long.MIN_VALUE}) {
            assertThrows(IllegalArgumentException.class,
                    () -> new WandUiDelivery(true, SESSION, STATE, none(), invalid));
            var bytes = WandUiDeliveryCodec.encode(new WandUiDelivery(true, SESSION, STATE));
            ByteBuffer.wrap(bytes).putLong(18, invalid);
            assertTrue(WandUiDeliveryCodec.decodeResult(bytes).isErrAnd(e -> e == UiError.PACKET_FLAGS));
        }
    }

    @Test
    void sequencedBooleanConstructorPreservesBothDeliveryKinds() {
        for (boolean open : new boolean[]{true, false}) {
            var delivery = new WandUiDelivery(open, SESSION, STATE, none(), 7);
            assertEquals(open ? WandUiDelivery.Kind.OPEN : WandUiDelivery.Kind.REFRESH, delivery.kind());
            assertEquals(7, delivery.sequence());
            assertEquals(delivery, WandUiDeliveryCodec.decode(WandUiDeliveryCodec.encode(delivery)));
        }
    }

    @Test
    void typedDeliveryEncodingPreservesNestedErrors() {
        var delivery = new WandUiDelivery(true, SESSION, STATE);
        assertTrue(WandUiDeliveryCodec.encodeResult(delivery).isOkAnd(bytes ->
                Arrays.equals(bytes, WandUiDeliveryCodec.encode(delivery))));
        var invalid = new WandUiState(STATE.ticket(), WORLD, RealmWandMode.CREATE,
                new NamespacedId("x", "a".repeat(254)), List.of(), List.of(), none(), false, none(), none());
        var invalidDelivery = new WandUiDelivery(true, SESSION, invalid);
        assertTrue(WandUiDeliveryCodec.encodeResult(invalidDelivery).isErrAnd(e -> e == UiError.PACKET_ID));
        var exception = assertThrows(IllegalArgumentException.class, () -> WandUiDeliveryCodec.encode(invalidDelivery));
        assertEquals(UiError.PACKET_ID.descriptor().code().value(), exception.getMessage());
    }

    @Test
    void rejectsMalformedEnvelopeAndNestedState() {
        assertThrows(NullPointerException.class, () -> new WandUiDelivery(true, SESSION, null));
        assertThrows(NullPointerException.class, () -> new WandUiDelivery(true, null, STATE));
        assertThrows(NullPointerException.class, () -> WandUiDeliveryCodec.encode(null));
        assertThrows(NullPointerException.class, () -> WandUiDeliveryCodec.decode(null));
        assertThrows(IllegalArgumentException.class, () -> WandUiDeliveryCodec.decode(new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> WandUiDeliveryCodec.decode(new byte[]{1}));
        assertThrows(IllegalArgumentException.class, () -> WandUiDeliveryCodec.decode(
                new byte[WandUiDeliveryCodec.MAX_BYTES + 1]));
        var encoded = WandUiDeliveryCodec.encode(new WandUiDelivery(true, SESSION, STATE));
        encoded[0] = 4;
        assertThrows(IllegalArgumentException.class, () -> WandUiDeliveryCodec.decode(encoded));
        encoded[0] = 1;
        encoded[17] = 99;
        assertThrows(IllegalArgumentException.class, () -> WandUiDeliveryCodec.decode(encoded));
        encoded[17] = 1;
        assertThrows(IllegalArgumentException.class, () -> WandUiDeliveryCodec.decode(Arrays.copyOf(encoded, 34)));
        encoded[17] = 0;
        encoded[26] = 1;
        assertThrows(IllegalArgumentException.class, () -> WandUiDeliveryCodec.decode(encoded));
        assertThrows(NullPointerException.class, () -> new WandUiDelivery(false, SESSION, STATE, null));
    }
}
