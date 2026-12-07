package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class RealmUiActionCodecTest {

    private static final NamespacedId ID = new NamespacedId("livingrealms", "roadway");
    private static final UUID ZONE = new UUID(Long.MIN_VALUE, Long.MAX_VALUE);
    private static final Revision REVISION = new Revision(Long.MAX_VALUE);

    @Test
    void stableActionTagsAndRoundTrips() {
        var simple = List.of(RealmUiAction.Simple.OPEN, RealmUiAction.Simple.CREATE,
                RealmUiAction.Simple.CLEAR_SELECTION, RealmUiAction.Simple.CLEAR_TARGET,
                RealmUiAction.Simple.RESET_LAYERS);
        for (int tag = 0; tag < simple.size(); tag++) {
            var action = simple.get(tag);
            assertArrayEquals(new byte[]{1, (byte) tag}, RealmUiActionCodec.encode(action));
            assertEquals(action, RealmUiActionCodec.decode(RealmUiActionCodec.encode(action)));
        }
        var modes = List.of(RealmWandMode.CREATE, RealmWandMode.VIEW, RealmWandMode.EDIT);
        for (int index = 0; index < modes.size(); index++) {
            var action = new RealmUiAction.Mode(modes.get(index));
            assertArrayEquals(new byte[]{1, (byte) (5 + index)}, RealmUiActionCodec.encode(action));
            assertEquals(action, RealmUiActionCodec.decode(RealmUiActionCodec.encode(action)));
        }
        var actions = List.of(new RealmUiAction.Type(ID, false), new RealmUiAction.Type(ID, true),
                new RealmUiAction.Layer(ID, true), new RealmUiAction.Layer(ID, false));
        for (int index = 0; index < actions.size(); index++) {
            var action = actions.get(index);
            var bytes = RealmUiActionCodec.encode(action);
            assertEquals(8 + index, bytes[1]);
            assertEquals(action, RealmUiActionCodec.decode(bytes));
        }
        var operations = List.of(RealmUiAction.Operation.INSPECT, RealmUiAction.Operation.BEGIN_EDIT,
                RealmUiAction.Operation.CANCEL_EDIT, RealmUiAction.Operation.CONFIRM_EDIT,
                RealmUiAction.Operation.REFRESH, RealmUiAction.Operation.REQUEST_DELETE, RealmUiAction.Operation.DELETE);
        for (int index = 0; index < operations.size(); index++) {
            var action = new RealmUiAction.Target(operations.get(index), ZONE, REVISION);
            var bytes = RealmUiActionCodec.encode(action);
            assertArrayEquals(ByteBuffer.allocate(26).put((byte) 1).put((byte) (12 + index))
                    .putLong(Long.MIN_VALUE).putLong(Long.MAX_VALUE).putLong(Long.MAX_VALUE).array(), bytes);
            assertEquals(action, RealmUiActionCodec.decode(bytes));
        }
    }

    @Test
    void validatesMaximumLengthAndRejectsMalformedRequests() {
        var max = new RealmUiAction.Type(new NamespacedId("x", "a".repeat(253)), false);
        assertEquals(257, RealmUiActionCodec.MAX_BYTES);
        assertEquals(RealmUiActionCodec.MAX_BYTES, RealmUiActionCodec.encode(max).length);
        assertEquals(max, RealmUiActionCodec.decode(RealmUiActionCodec.encode(max)));
        var oversized = new RealmUiAction.Type(new NamespacedId("x", "a".repeat(254)), true);
        assertThrows(IllegalArgumentException.class, () -> RealmUiActionCodec.encode(oversized));
        assertThrows(IllegalArgumentException.class, () -> RealmUiActionCodec.decode(new byte[1]));
        assertThrows(IllegalArgumentException.class, () -> RealmUiActionCodec.decode(new byte[258]));
        assertThrows(IllegalArgumentException.class, () -> RealmUiActionCodec.decode(new byte[]{2, 0}));
        assertThrows(IllegalArgumentException.class, () -> RealmUiActionCodec.decode(new byte[]{1, 19}));
        assertThrows(IllegalArgumentException.class, () -> RealmUiActionCodec.decode(new byte[]{1, 0, 0}));
        assertThrows(IllegalArgumentException.class, () -> RealmUiActionCodec.decode(new byte[]{1, 8}));
        assertThrows(IllegalArgumentException.class, () -> RealmUiActionCodec.decode(new byte[]{1, 9, -1}));
        var target = RealmUiActionCodec.encode(new RealmUiAction.Target(RealmUiAction.Operation.DELETE, ZONE, REVISION));
        assertThrows(IllegalArgumentException.class, () -> RealmUiActionCodec.decode(Arrays.copyOf(target, 25)));
        assertThrows(IllegalArgumentException.class, () -> RealmUiActionCodec.decode(Arrays.copyOf(target, 27)));
        ByteBuffer.wrap(target).putLong(18, -1);
        assertThrows(IllegalArgumentException.class, () -> RealmUiActionCodec.decode(target));
    }

    @Test
    void rejectsNullContracts() {
        assertThrows(NullPointerException.class, () -> RealmUiActionCodec.encode(null));
        assertThrows(NullPointerException.class, () -> RealmUiActionCodec.decode(null));
        assertThrows(NullPointerException.class, () -> new RealmUiAction.Mode(null));
        assertThrows(NullPointerException.class, () -> new RealmUiAction.Type(null, false));
        assertThrows(NullPointerException.class, () -> new RealmUiAction.Layer(null, true));
        assertThrows(NullPointerException.class, () -> new RealmUiAction.Target(null, ZONE, REVISION));
        assertThrows(NullPointerException.class, () -> new RealmUiAction.Target(RealmUiAction.Operation.DELETE, null, REVISION));
        assertThrows(NullPointerException.class, () -> new RealmUiAction.Target(RealmUiAction.Operation.DELETE, ZONE, null));
    }
}
