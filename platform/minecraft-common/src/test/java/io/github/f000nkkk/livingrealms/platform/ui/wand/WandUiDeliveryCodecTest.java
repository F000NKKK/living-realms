package io.github.f000nkkk.livingrealms.platform.ui.wand;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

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
            assertEquals(state.length + 17, bytes.length);
            assertEquals(open ? 1 : 0, bytes[0]);
            assertArrayEquals(ByteBuffer.allocate(16).putLong(Long.MIN_VALUE).putLong(Long.MAX_VALUE).array(),
                    Arrays.copyOfRange(bytes, 1, 17));
            assertArrayEquals(state, Arrays.copyOfRange(bytes, 17, bytes.length));
            assertEquals(delivery, WandUiDeliveryCodec.decode(bytes));
        }
        assertEquals(WandUiStateCodec.MAX_BYTES + 17, WandUiDeliveryCodec.MAX_BYTES);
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
        encoded[0] = 2;
        assertThrows(IllegalArgumentException.class, () -> WandUiDeliveryCodec.decode(encoded));
        encoded[0] = 1;
        encoded[17] = 2;
        assertThrows(IllegalArgumentException.class, () -> WandUiDeliveryCodec.decode(encoded));
    }
}
