package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ZoneOverlayProtocolTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId OTHER = new NamespacedId("minecraft", "the_nether");
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(-17, -64, 3), new BlockPoint(31, 319, 19));
    private static final ZoneOverlay.Outline OUTLINE = new ZoneOverlay.Outline(BOUNDS, 0x55caff);
    private static final ZoneOverlay EMPTY = new ZoneOverlay(List.of());
    private static final ZoneOverlayFrame FRAME = new ZoneOverlayFrame(WORLD, new ZoneOverlay(List.of(OUTLINE)));
    private static final int COUNT_OFFSET = 2 + WORLD.toString().length();

    @Test
    void roundTripEmptyMaximumAndExtremeCoordinates() {
        var largest = new NamespacedId("test", "a".repeat(250));
        var extreme = new ZoneOverlay.Outline(new Cuboid(
                new BlockPoint(Integer.MIN_VALUE, -64, Integer.MIN_VALUE),
                new BlockPoint(Integer.MAX_VALUE, 319, Integer.MAX_VALUE)), 0xffffff);
        var max = new ZoneOverlayFrame(largest, new ZoneOverlay(Collections.nCopies(ZoneOverlay.MAX_FRAME_OUTLINES, extreme)));
        assertEquals(1178, ZoneOverlayCodec.MAX_BYTES);
        assertEquals(1162, ZoneOverlayCodec.encode(max).length);
        var withSurvey = new ZoneOverlayFrame(largest, max.overlay(), 1, some(new UUID(1, 2)));
        assertEquals(ZoneOverlayCodec.MAX_BYTES, ZoneOverlayCodec.encode(withSurvey).length);
        for (var frame : List.of(FRAME, max, withSurvey, new ZoneOverlayFrame(OTHER, EMPTY),
                new ZoneOverlayFrame(WORLD, new ZoneOverlay(List.of(new ZoneOverlay.Outline(BOUNDS, 0)))))) {
            assertEquals(frame, ZoneOverlayCodec.decode(ZoneOverlayCodec.encode(frame)));
        }
        var zero = ZoneOverlayCodec.encode(new ZoneOverlayFrame(WORLD, EMPTY));
        assertEquals(COUNT_OFFSET + 1 + Long.BYTES, zero.length);
        assertEquals(0, zero[COUNT_OFFSET]);
    }

    @Test
    void foundingFrameCarriesExactlyOneFullBoundaryAndClearsWithItsOwnFlag() {
        var cache = new ClientZoneOverlay();
        org.junit.jupiter.api.Assertions.assertFalse(cache.founding());
        var preview = ZoneOverlayFrame.founding(WORLD, FRAME.overlay(), 1);
        assertEquals(preview, ZoneOverlayCodec.decode(ZoneOverlayCodec.encode(preview)));
        assertTrue(cache.acceptForDimension(preview, WORLD));
        assertTrue(cache.founding());
        var clear = ZoneOverlayFrame.founding(WORLD, EMPTY, 2);
        assertEquals(clear, ZoneOverlayCodec.decode(ZoneOverlayCodec.encode(clear)));
        assertTrue(cache.acceptForDimension(clear, WORLD));
        assertTrue(cache.geometry().boxes().isEmpty());
        assertTrue(cache.acceptForDimension(new ZoneOverlayFrame(WORLD, FRAME.overlay(), 3), WORLD));
        org.junit.jupiter.api.Assertions.assertFalse(cache.founding());
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayFrame.founding(WORLD,
                new ZoneOverlay(List.of(OUTLINE, OUTLINE)), 4));
        assertThrows(IllegalArgumentException.class, () ->
                new ZoneOverlayFrame(WORLD, FRAME.overlay(), 4, some(UUID.randomUUID()), true));

        // Identical geometry can switch between ordinary and founding mode.
        var ordinaryGeometry = cache.geometry();
        assertTrue(cache.acceptForDimension(ZoneOverlayFrame.founding(WORLD, FRAME.overlay(), 4), WORLD));
        assertTrue(cache.founding());
        org.junit.jupiter.api.Assertions.assertSame(ordinaryGeometry, cache.geometry());
        org.junit.jupiter.api.Assertions.assertFalse(cache.acceptForDimension(
                ZoneOverlayFrame.founding(OTHER, FRAME.overlay(), 5), WORLD));
        assertTrue(cache.founding());
        cache.suspend();
        org.junit.jupiter.api.Assertions.assertFalse(cache.founding());
        assertTrue(cache.visible().outlines().isEmpty());
        org.junit.jupiter.api.Assertions.assertFalse(cache.acceptForDimension(preview, WORLD));
        cache.clear();
        assertTrue(cache.acceptForDimension(preview, WORLD));
        cache.tick(WORLD, false);
        org.junit.jupiter.api.Assertions.assertFalse(cache.founding());
    }

    private static byte[] change(byte[] input, int index, int value) {
        var copy = input.clone();
        copy[index] = (byte) value;
        return copy;
    }

    @Test
    void invalidLengthsVersionsIdsGeometryAndColorsAreRejected() {
        var bytes = ZoneOverlayCodec.encode(FRAME);
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(new byte[2]));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(new byte[ZoneOverlayCodec.MAX_BYTES + 1]));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(change(bytes, 0, 1)));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(change(bytes, 0, 3)));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(change(bytes, 1, 0)));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(change(bytes, 1, 255)));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(change(bytes, 2, '!')));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(change(bytes, COUNT_OFFSET, ZoneOverlay.MAX_FRAME_OUTLINES + 1)));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(Arrays.copyOf(bytes, bytes.length - 1)));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(Arrays.copyOf(bytes, bytes.length + 1)));
        var badBounds = bytes.clone();
        ByteBuffer.wrap(badBounds).putInt(COUNT_OFFSET + 1 + Long.BYTES, 32);
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(badBounds));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(change(bytes, bytes.length - 4, 1)));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.encode(
                new ZoneOverlayFrame(new NamespacedId("test", "a".repeat(251)), EMPTY)));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.encode(
                new ZoneOverlayFrame(WORLD, new ZoneOverlay(Collections.nCopies(ZoneOverlay.MAX_FRAME_OUTLINES + 1, OUTLINE)))));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.encode(
                new ZoneOverlayFrame(WORLD, new ZoneOverlay(List.of(new ZoneOverlay.Outline(BOUNDS, -1))))));
    }

    @Test
    void sequenceRoundTripsAndInvalidWireValuesAreRejected() {
        for (long sequence : new long[]{1, 2, Long.MAX_VALUE}) {
            var frame = new ZoneOverlayFrame(WORLD, FRAME.overlay(), sequence);
            var bytes = ZoneOverlayCodec.encode(frame);
            assertEquals(sequence, ByteBuffer.wrap(bytes).getLong(COUNT_OFFSET + 1));
            assertEquals(frame, ZoneOverlayCodec.decode(bytes));
        }
        for (long invalid : new long[]{0, -1, Long.MIN_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> new ZoneOverlayFrame(WORLD, EMPTY, invalid));
            var bytes = ZoneOverlayCodec.encode(FRAME);
            ByteBuffer.wrap(bytes).putLong(COUNT_OFFSET + 1, invalid);
            assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(bytes));
        }
    }

    @Test
    void sameGeometryNewSurveyIdentityAndRevocationFollowFrameLifecycle() {
        var cache = new ClientZoneOverlay();
        var a = new UUID(1, 2);
        var b = new UUID(3, 4);
        var geometry = new ZoneOverlay(List.of(new ZoneOverlay.Outline(BOUNDS, ZoneOverlay.PROJECT_COLOR)));
        var first = new ZoneOverlayFrame(WORLD, geometry, 1, some(a));
        var second = new ZoneOverlayFrame(WORLD, geometry, 2, some(b));
        assertEquals(none(), cache.surveyId());
        assertTrue(cache.acceptForDimension(ZoneOverlayCodec.decode(ZoneOverlayCodec.encode(first)), WORLD));
        assertEquals(some(a), cache.surveyId());
        var nativeGeometry = cache.geometry();
        assertTrue(cache.acceptForDimension(second, WORLD));
        assertEquals(some(b), cache.surveyId());
        org.junit.jupiter.api.Assertions.assertSame(nativeGeometry, cache.geometry());
        org.junit.jupiter.api.Assertions.assertFalse(cache.acceptForDimension(first, WORLD));
        assertEquals(some(b), cache.surveyId());
        cache.accept(new ZoneOverlayFrame(WORLD, geometry, 3));
        assertEquals(none(), cache.surveyId());
        cache.accept(second);
        for (int i = 0; i < ClientZoneOverlay.TTL_TICKS; i++) {
            cache.tick(WORLD, true);
        }
        assertEquals(none(), cache.surveyId());
        var bytes = ZoneOverlayCodec.encode(second);
        assertThrows(IllegalArgumentException.class,
                () -> ZoneOverlayCodec.decode(Arrays.copyOf(bytes, bytes.length - 1)));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlayCodec.decode(change(bytes, 0, 2)));
        assertThrows(NullPointerException.class, () -> new ZoneOverlayFrame(WORLD, geometry, 1, null));
    }

    @Test
    void cacheReplacesExpiresAndClearsOnWorldOrHandChange() {
        var cache = new ClientZoneOverlay();
        assertEquals(EMPTY, cache.visible());
        cache.tick(WORLD, true);
        cache.accept(FRAME);
        for (int tick = 0; tick < ClientZoneOverlay.TTL_TICKS - 1; tick++) {
            cache.tick(WORLD, true);
            assertEquals(FRAME.overlay(), cache.visible());
        }
        cache.tick(WORLD, true);
        assertEquals(EMPTY, cache.visible());
        cache.accept(FRAME);
        cache.tick(WORLD, true);
        cache.accept(FRAME);
        for (int tick = 0; tick < ClientZoneOverlay.TTL_TICKS - 1; tick++) {
            cache.tick(WORLD, true);
        }
        assertEquals(FRAME.overlay(), cache.visible());
        cache.tick(OTHER, true);
        assertEquals(EMPTY, cache.visible());
        cache.accept(FRAME);
        cache.tick(WORLD, false);
        assertEquals(EMPTY, cache.visible());
        cache.accept(FRAME);
        cache.accept(new ZoneOverlayFrame(WORLD, EMPTY));
        assertEquals(EMPTY, cache.visible());
        cache.accept(FRAME);
        cache.clear();
        assertTrue(cache.visible().outlines().isEmpty());
    }
}
