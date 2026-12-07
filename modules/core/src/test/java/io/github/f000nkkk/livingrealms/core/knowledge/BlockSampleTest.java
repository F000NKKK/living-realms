package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class BlockSampleTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ROAD = new NamespacedId("livingrealms", "roadway");
    private static final NamespacedId BLOCK = new NamespacedId("test", "stone");
    private static final SampleBlockState FIRST = new SampleBlockState(BLOCK, Map.of("axis", "x"));
    private static final SampleBlockState SECOND = new SampleBlockState(BLOCK, Map.of("axis", "z"));

    private static SpatialZone zone(BlockPoint min, BlockPoint max) {
        return new SpatialZone(new UUID(0, 1), new UUID(0, 2), new ZoneDefinition(WORLD, ROAD, new Cuboid(min, max)),
                new Revision(2), new Revision(1), new Revision(2));
    }

    @Test
    void restoresOwnedCellsAndStablePaletteWithoutWorldAccess() {
        var source = zone(new BlockPoint(0, 0, 0), new BlockPoint(2, 0, 0));
        var palette = new ArrayList<>(List.of(FIRST, SECOND));
        var indices = new int[]{1, 0, 1};
        var budget = new MemoryBudget(12);
        var sample = BlockSample.restore(source, palette, indices, 3, 2, budget)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        try (sample) {
            palette.clear();
            indices[0] = 0;
            assertSame(source, sample.source());
            assertEquals(List.of(FIRST, SECOND), sample.palette());
            assertThrows(UnsupportedOperationException.class, () -> sample.palette().clear());
            assertEquals(3, sample.blockCount());
            assertEquals(1, sample.paletteIndexAt(0));
            assertEquals(0, sample.paletteIndexAt(1));
            assertEquals(1, sample.paletteIndexAt(2));
            assertSame(SECOND, sample.stateAt(0));
            assertSame(FIRST, sample.stateAt(1));
            assertSame(SECOND, sample.stateAt(2));
            assertEquals(12L, budget.reservedBytes());
            assertEquals(1L, budget.snapshot().activeReservations());
            assertThrows(IndexOutOfBoundsException.class, () -> sample.paletteIndexAt(3));
        }
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
        assertThrows(IllegalStateException.class, sample::palette);
        assertThrows(IllegalStateException.class, () -> sample.paletteIndexAt(0));
    }

    @Test
    void rejectsMalformedRestoreBeforeReservingAndPreservesBudgetOnRefusal() {
        var source = zone(new BlockPoint(0, 0, 0), new BlockPoint(1, 0, 0));
        var budget = new MemoryBudget(8);
        var valid = List.of(FIRST, SECOND);
        var cells = new int[]{0, 1};
        var tooLong = new SampleBlockState(BLOCK, Map.of("k", "x".repeat(SampleBlockState.MAX_PROPERTY_LENGTH + 1)));
        assertTrue(BlockSample.restore(source, valid, cells, 1, 2, budget)
                .isErrAnd(BlockSample.RestoreError.VOLUME_EXCEEDED::equals));
        assertTrue(BlockSample.restore(source, valid, new int[]{0}, 2, 2, budget)
                .isErrAnd(BlockSample.RestoreError.CELL_COUNT::equals));
        assertTrue(BlockSample.restore(source, List.of(), cells, 2, 2, budget)
                .isErrAnd(BlockSample.RestoreError.PALETTE_CAPACITY::equals));
        assertTrue(BlockSample.restore(source, valid, cells, 2, 1, budget)
                .isErrAnd(BlockSample.RestoreError.PALETTE_CAPACITY::equals));
        assertTrue(BlockSample.restore(source, List.of(FIRST, tooLong), cells, 2, 2, budget)
                .isErrAnd(BlockSample.RestoreError.METADATA_CAPACITY::equals));
        assertTrue(BlockSample.restore(source, List.of(FIRST, FIRST), cells, 2, 2, budget)
                .isErrAnd(BlockSample.RestoreError.DUPLICATE_STATE::equals));
        for (int invalid : new int[]{-1, 2}) {
            assertTrue(BlockSample.restore(source, valid, new int[]{0, invalid}, 2, 2, budget)
                    .isErrAnd(BlockSample.RestoreError.INVALID_INDEX::equals));
        }
        var insufficient = new MemoryBudget(7);
        assertTrue(BlockSample.restore(source, valid, cells, 2, 2, insufficient)
                .isErrAnd(BlockSample.RestoreError.MEMORY_CAPACITY::equals));
        assertEquals(0L, insufficient.reservedBytes());
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
        assertEquals(0L, budget.snapshot().peakBytes());
        assertThrows(NullPointerException.class, () -> BlockSample.restore(null, valid, cells, 2, 2, budget));
        assertThrows(NullPointerException.class, () -> BlockSample.restore(source, null, cells, 2, 2, budget));
        assertThrows(NullPointerException.class, () -> BlockSample.restore(source, valid, null, 2, 2, budget));
        assertThrows(NullPointerException.class, () -> BlockSample.restore(source, valid, cells, 2, 2, null));
        assertThrows(NullPointerException.class, () -> BlockSample.restore(source,
                java.util.Arrays.asList(FIRST, null), cells, 2, 2, budget));
        assertThrows(IllegalArgumentException.class, () -> BlockSample.restore(source, valid, cells, 0, 2, budget));
        assertThrows(IllegalArgumentException.class, () -> BlockSample.restore(source, valid, cells, 2, 0, budget));
    }

    @Test
    void capturesStableStateAndProvenanceInDeterministicOrder() {
        var min = new BlockPoint(-1, 0, -2);
        var max = new BlockPoint(0, 1, -1);
        var source = zone(min, max);
        var budget = new MemoryBudget(8 * Integer.BYTES);
        var visited = new ArrayList<BlockPoint>();
        var properties = new HashMap<>(Map.of("axis", "x"));
        var state = new SampleBlockState(BLOCK, properties);
        properties.clear();
        assertEquals(FIRST, state);
        assertThrows(UnsupportedOperationException.class, () -> state.properties().clear());
        var sample = BlockSample.capture(source, (x, y, z) -> {
            visited.add(new BlockPoint(x, y, z));
            return some(x == -1 ? state : SECOND);
        }, 8, 2, budget).unwrapOrElse(error -> { throw new AssertionError(error); });
        try (sample) {
            assertSame(source, sample.source());
            assertEquals(8, sample.blockCount());
            assertEquals(List.of(min, new BlockPoint(0, 0, -2), new BlockPoint(-1, 0, -1),
                    new BlockPoint(0, 0, -1), new BlockPoint(-1, 1, -2), new BlockPoint(0, 1, -2),
                    new BlockPoint(-1, 1, -1), max), visited);
            for (int i = 0; i < 8; i++) {
                assertSame(i % 2 == 0 ? state : SECOND, sample.stateAt(i));
            }
            assertEquals(32L, budget.reservedBytes());
            assertEquals(1L, budget.snapshot().activeReservations());
            assertThrows(IndexOutOfBoundsException.class, () -> sample.stateAt(8));
        }
        sample.close();
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
        assertThrows(IllegalStateException.class, () -> sample.stateAt(0));
    }

    @Test
    void rejectsUnavailableOversizeAndPaletteOverflowWithoutLeakingBudget() {
        var source = zone(new BlockPoint(0, 0, 0), new BlockPoint(1, 0, 0));
        var budget = new MemoryBudget(8);
        BlockSample.Reader reader = (x, y, z) -> some(x == 0 ? FIRST : SECOND);
        assertTrue(BlockSample.capture(source, reader, 1, 2, budget)
                .isErrAnd(BlockSample.CaptureError.VOLUME_EXCEEDED::equals));
        assertTrue(BlockSample.capture(source, reader, 2, 2, new MemoryBudget(7))
                .isErrAnd(BlockSample.CaptureError.MEMORY_CAPACITY::equals));
        assertTrue(BlockSample.capture(source, (x, y, z) -> x == 0 ? some(FIRST) : none(), 2, 2, budget)
                .isErrAnd(BlockSample.CaptureError.BLOCK_UNAVAILABLE::equals));
        assertTrue(BlockSample.capture(source, reader, 2, 1, budget)
                .isErrAnd(BlockSample.CaptureError.PALETTE_CAPACITY::equals));
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
        assertThrows(IllegalStateException.class, () -> BlockSample.capture(source, (x, y, z) -> {
            throw new IllegalStateException("fixture");
        }, 2, 2, budget));
        assertEquals(0L, budget.reservedBytes());
        assertThrows(NullPointerException.class, () -> BlockSample.capture(source, (x, y, z) -> null, 2, 2, budget));
        assertEquals(0L, budget.reservedBytes());
        try (var sample = BlockSample.capture(source, reader, 2, 2, budget)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            assertEquals(SECOND, sample.stateAt(1));
        }
        assertEquals(0L, budget.reservedBytes());
    }

    @Test
    void boundsStateMetadataAndRollsBackPartiallyReadSamples() {
        var source = zone(new BlockPoint(0, 0, 0), new BlockPoint(1, 0, 0));
        var budget = new MemoryBudget(2 * Integer.BYTES);
        int idLimit = SampleBlockState.MAX_IDENTIFIER_LENGTH;
        int propertyLimit = SampleBlockState.MAX_PROPERTY_LENGTH;
        var boundary = new SampleBlockState(new NamespacedId("a".repeat(idLimit), "b".repeat(idLimit)),
                Map.of("k".repeat(propertyLimit), "v".repeat(propertyLimit)));
        assertTrue(boundary.fitsMetadata());
        var properties = new HashMap<String, String>();
        for (int i = 0; i < SampleBlockState.MAX_PROPERTIES; i++) {
            properties.put("p" + i, "v");
        }
        assertTrue(new SampleBlockState(BLOCK, properties).fitsMetadata());
        properties.put("overflow", "v");
        for (var invalid : List.of(
                new SampleBlockState(new NamespacedId("a".repeat(idLimit + 1), "b"), Map.of()),
                new SampleBlockState(new NamespacedId("a", "b".repeat(idLimit + 1)), Map.of()),
                new SampleBlockState(BLOCK, properties),
                new SampleBlockState(BLOCK, Map.of("k".repeat(propertyLimit + 1), "v")),
                new SampleBlockState(BLOCK, Map.of("k", "v".repeat(propertyLimit + 1))))) {
            org.junit.jupiter.api.Assertions.assertFalse(invalid.fitsMetadata());
            assertTrue(BlockSample.capture(source, (x, y, z) -> some(x == 0 ? FIRST : invalid), 2, 2, budget)
                    .isErrAnd(BlockSample.CaptureError.METADATA_CAPACITY::equals));
            assertEquals(0L, budget.reservedBytes());
            assertEquals(0L, budget.snapshot().activeReservations());
        }
        try (var captured = BlockSample.capture(source, (x, y, z) -> some(boundary), 2, 1, budget)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            assertEquals(boundary, captured.stateAt(1));
        }
    }

    @Test
    void handlesExtremeCoordinatesAndTrustedArgumentGuards() {
        var point = new BlockPoint(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
        var source = zone(point, point);
        var budget = new MemoryBudget(4);
        BlockSample.Reader reader = (x, y, z) -> {
            assertEquals(point, new BlockPoint(x, y, z));
            return some(FIRST);
        };
        try (var sample = BlockSample.capture(source, reader, 1, 1, budget)
                .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            assertEquals(1, sample.blockCount());
            assertEquals(FIRST, sample.stateAt(0));
        }
        assertThrows(IllegalArgumentException.class, () -> BlockSample.capture(source, reader, 0, 1, budget));
        assertThrows(IllegalArgumentException.class, () -> BlockSample.capture(source, reader, 1, 0, budget));
        assertThrows(NullPointerException.class, () -> BlockSample.capture(null, reader, 1, 1, budget));
        assertThrows(NullPointerException.class, () -> BlockSample.capture(source, null, 1, 1, budget));
        assertThrows(NullPointerException.class, () -> BlockSample.capture(source, reader, 1, 1, null));
        assertThrows(NullPointerException.class, () -> new SampleBlockState(null, Map.of()));
        assertThrows(NullPointerException.class, () -> new SampleBlockState(BLOCK, null));
        var huge = zone(new BlockPoint(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE), point);
        assertTrue(BlockSample.capture(huge, reader, 1, 1, budget)
                .isErrAnd(BlockSample.CaptureError.VOLUME_EXCEEDED::equals));
    }
}
