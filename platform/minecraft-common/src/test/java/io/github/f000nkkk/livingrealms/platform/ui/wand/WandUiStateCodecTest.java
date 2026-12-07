package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.spatial.RealmWandMode;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class WandUiStateCodecTest {

    private static final UUID TICKET = new UUID(Long.MIN_VALUE, Long.MAX_VALUE);
    private static final UUID ZONE = new UUID(3, 5);
    private static final NamespacedId WORLD = new NamespacedId("t", "w");
    private static final NamespacedId ROAD = new NamespacedId("t", "r");
    private static final NamespacedId HOUSE = new NamespacedId("t", "h");
    private static final Cuboid BOUNDS = new Cuboid(
            new BlockPoint(Integer.MIN_VALUE, -64, -9), new BlockPoint(Integer.MAX_VALUE, 319, 11));
    private static final WandUiState.Target TARGET = new WandUiState.Target(
            ZONE, ROAD, BOUNDS, new Revision(Long.MAX_VALUE), new Revision(2), Revision.INITIAL);
    private static final WandUiState.Draft DRAFT = new WandUiState.Draft(HOUSE, BOUNDS);
    private static final List<NamespacedId> TYPES = List.of(ROAD, HOUSE);
    private static final List<WandUiState.Layer> LAYERS = List.of(
            new WandUiState.Layer(ROAD, true), new WandUiState.Layer(HOUSE, false));
    private static final int TYPE_COUNT_OFFSET = 26;
    private static final int EMPTY_LAYER_COUNT_OFFSET = 27;
    private static final int EMPTY_FLAGS_OFFSET = 28;
    private static final int FIRST_LAYER_VISIBILITY_OFFSET = 32;

    private static WandUiState empty(RealmWandMode mode) {
        return new WandUiState(TICKET, WORLD, mode, ROAD, List.of(), List.of(),
                none(), false, none(), none());
    }

    private static WandUiState full() {
        return new WandUiState(TICKET, WORLD, RealmWandMode.EDIT, ROAD, TYPES, LAYERS,
                some(BOUNDS), true, some(TARGET), some(DRAFT));
    }

    private static void roundTrip(WandUiState state) {
        assertEquals(state, WandUiStateCodec.decode(WandUiStateCodec.encode(state)));
    }

    private static byte[] change(byte[] input, int offset, int value) {
        var copy = input.clone();
        copy[offset] = (byte) value;
        return copy;
    }

    @Test
    void stableHeaderAndAllOptionalFields() {
        assertArrayEquals(ByteBuffer.allocate(29).put((byte) 2)
                .putLong(Long.MIN_VALUE).putLong(Long.MAX_VALUE).put((byte) 0)
                .put((byte) 3).put(new byte[]{'t', ':', 'w'})
                .put((byte) 3).put(new byte[]{'t', ':', 'r'})
                .put((byte) 0).put((byte) 0).put((byte) 0).array(),
                WandUiStateCodec.encode(empty(RealmWandMode.CREATE)));
        for (var mode : RealmWandMode.values()) {
            roundTrip(empty(mode));
        }
        roundTrip(new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, TYPES, LAYERS,
                some(BOUNDS), false, none(), none()));
        roundTrip(new WandUiState(TICKET, WORLD, RealmWandMode.VIEW, ROAD, TYPES, LAYERS,
                none(), false, some(TARGET), none()));
        roundTrip(full());
    }

    @Test
    void confirmationFlagRoundTripsAndRejectsForgedCombinations() {
        var confirmation = new WandUiState(TICKET, WORLD, RealmWandMode.VIEW, ROAD, List.of(), List.of(),
                none(), false, some(TARGET), none(), true);
        var bytes = WandUiStateCodec.encode(confirmation);
        assertEquals(20, Byte.toUnsignedInt(bytes[EMPTY_FLAGS_OFFSET]));
        roundTrip(confirmation);
        assertThrows(IllegalArgumentException.class,
                () -> WandUiStateCodec.decode(change(bytes, 17, 0)));
        assertThrows(IllegalArgumentException.class,
                () -> WandUiStateCodec.decode(change(bytes, 17, 2)));
        var fullBytes = WandUiStateCodec.encode(full());
        int fullFlagsOffset = EMPTY_FLAGS_OFFSET + 2 * 4 + 2 * 5;
        assertThrows(IllegalArgumentException.class,
                () -> WandUiStateCodec.decode(change(change(fullBytes, 17, 1), fullFlagsOffset, 31)));
    }

    @Test
    void maximumSizeAndCatalogLimits() {
        var largest = new NamespacedId("x", "a".repeat(253));
        var oversized = new NamespacedId("x", "a".repeat(254));
        var maxTypes = Collections.nCopies(32, largest);
        var maxLayers = Collections.nCopies(32, new WandUiState.Layer(largest, true));
        var target = new WandUiState.Target(ZONE, largest, BOUNDS, new Revision(8),
                new Revision(7), new Revision(6));
        var maximum = new WandUiState(TICKET, largest, RealmWandMode.EDIT, largest,
                maxTypes, maxLayers, some(BOUNDS), true, some(target),
                some(new WandUiState.Draft(largest, BOUNDS)));
        assertEquals(17573, WandUiStateCodec.MAX_BYTES);
        assertEquals(WandUiStateCodec.MAX_BYTES, WandUiStateCodec.encode(maximum).length);
        roundTrip(maximum);
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.encode(
                new WandUiState(TICKET, oversized, RealmWandMode.CREATE, ROAD, TYPES, LAYERS,
                        none(), false, none(), none())));
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.encode(
                new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD,
                        Collections.nCopies(33, ROAD), LAYERS, none(), false, none(), none())));
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.encode(
                new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, TYPES,
                        Collections.nCopies(33, LAYERS.getFirst()), none(), false, none(), none())));
    }

    @Test
    void rejectsMalformedFieldsAndTruncation() {
        var bytes = WandUiStateCodec.encode(empty(RealmWandMode.CREATE));
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.decode(change(bytes, 0, 1)));
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.decode(change(bytes, 17, 3)));
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.decode(change(bytes, 18, 0)));
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.decode(change(bytes, 19, 255)));
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.decode(change(bytes, TYPE_COUNT_OFFSET, 33)));
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.decode(change(bytes, EMPTY_LAYER_COUNT_OFFSET, 33)));
        for (int flags : new int[]{32, 16, 2, 8}) {
            assertThrows(IllegalArgumentException.class,
                    () -> WandUiStateCodec.decode(change(bytes, EMPTY_FLAGS_OFFSET, flags)));
        }
        var layerOnly = new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD,
                List.of(), List.of(LAYERS.getFirst()), none(), false, none(), none());
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.decode(
                change(WandUiStateCodec.encode(layerOnly), FIRST_LAYER_VISIBILITY_OFFSET, 2)));
        var fullBytes = WandUiStateCodec.encode(full());
        for (int length = 0; length < fullBytes.length; length++) {
            var truncated = Arrays.copyOf(fullBytes, length);
            assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.decode(truncated));
        }
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.decode(
                Arrays.copyOf(fullBytes, fullBytes.length + 1)));
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.decode(
                new byte[WandUiStateCodec.MAX_BYTES + 1]));
        var previewOnly = new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD,
                List.of(), List.of(), some(BOUNDS), false, none(), none());
        var invalidBounds = WandUiStateCodec.encode(previewOnly);
        ByteBuffer.wrap(invalidBounds).putInt(29, Integer.MAX_VALUE).putInt(41, Integer.MIN_VALUE);
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.decode(invalidBounds));
        var targetOnly = new WandUiState(TICKET, WORLD, RealmWandMode.VIEW, ROAD,
                List.of(), List.of(), none(), false, some(TARGET), none());
        var invalidRevision = WandUiStateCodec.encode(targetOnly);
        ByteBuffer.wrap(invalidRevision).putLong(invalidRevision.length - 24, -1);
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.decode(invalidRevision));
        assertThrows(NullPointerException.class, () -> WandUiStateCodec.encode(null));
        assertThrows(NullPointerException.class, () -> WandUiStateCodec.decode(null));
    }

    @Test
    void rejectsInconsistentOptionalStateOnEncoding() {
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.encode(
                new WandUiState(TICKET, WORLD, RealmWandMode.CREATE, ROAD, TYPES, LAYERS,
                        none(), true, none(), none())));
        assertThrows(IllegalArgumentException.class, () -> WandUiStateCodec.encode(
                new WandUiState(TICKET, WORLD, RealmWandMode.EDIT, ROAD, TYPES, LAYERS,
                        none(), false, none(), some(DRAFT))));
    }
}
