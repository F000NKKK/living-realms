package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class RepeatingSampleProfileTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId ROAD = new NamespacedId("livingrealms", "roadway");
    private static final NamespacedId BLOCK = new NamespacedId("test", "stone");
    private static final int LENGTH = 6;
    private static final int WIDTH = 3;
    private static final int HEIGHT = 2;
    private static final int PERIOD = 2;
    private static final int ORIGIN = -5;
    private static final long SOURCE_BYTES = LENGTH * WIDTH * HEIGHT * Integer.BYTES;
    private static final long MOTIF_BYTES = PERIOD * WIDTH * HEIGHT * Integer.BYTES;

    private static SampleBlockState state(int longitudinal, int transverse, int vertical) {
        return new SampleBlockState(BLOCK, Map.of("variant",
                longitudinal % PERIOD + ":" + transverse + ":" + vertical));
    }

    private static BlockSample sample(SampleRepeat.Axis axis, boolean irregular, MemoryBudget memory) {
        boolean x = axis == SampleRepeat.Axis.X;
        int width = x ? LENGTH : WIDTH;
        int depth = x ? WIDTH : LENGTH;
        var source = new SpatialZone(new UUID(0, 1), new UUID(0, 2),
                new ZoneDefinition(WORLD, ROAD, new Cuboid(new BlockPoint(ORIGIN, ORIGIN, ORIGIN),
                        new BlockPoint(ORIGIN + width - 1, ORIGIN + HEIGHT - 1, ORIGIN + depth - 1))),
                new Revision(2), new Revision(1), new Revision(2));
        return BlockSample.capture(source, (bx, by, bz) -> {
            int l = (x ? bx : bz) - ORIGIN;
            int t = (x ? bz : bx) - ORIGIN;
            int v = by - ORIGIN;
            return some(irregular && l == LENGTH - 1 && t == 0 && v == 0
                    ? new SampleBlockState(BLOCK, Map.of("variant", "irregular")) : state(l, t, v));
        }, LENGTH * WIDTH * HEIGHT, 32, memory)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void extractsOwnedMotifAndRepeatsAfterSourceCloseOnBothAxes() {
        for (var axis : SampleRepeat.Axis.values()) {
            var sourceMemory = new MemoryBudget(SOURCE_BYTES);
            var profileMemory = new MemoryBudget(MOTIF_BYTES);
            var sample = sample(axis, false, sourceMemory);
            var profile = RepeatingSampleProfile.extract(sample, axis, profileMemory)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            try (sample; profile) {
                assertSame(sample.source(), profile.source());
                assertEquals(axis, profile.axis());
                assertEquals(PERIOD, profile.period());
                assertEquals(WIDTH, profile.width());
                assertEquals(HEIGHT, profile.height());
                assertEquals(MOTIF_BYTES, profileMemory.reservedBytes());
                assertEquals(1, profileMemory.snapshot().activeReservations());
                assertEquals(MOTIF_BYTES, profileMemory.snapshot().peakBytes());
                assertEquals(SOURCE_BYTES, sourceMemory.reservedBytes());
                sample.close();
                assertEquals(0, sourceMemory.reservedBytes());
                for (int l = 0; l < 17; l++) {
                    for (int t = 0; t < WIDTH; t++) {
                        for (int v = 0; v < HEIGHT; v++) {
                            assertEquals(state(l, t, v), profile.stateAt(l, t, v));
                        }
                    }
                }
                assertEquals(state(Integer.MAX_VALUE, 2, 1), profile.stateAt(Integer.MAX_VALUE, 2, 1));
                assertThrows(IndexOutOfBoundsException.class, () -> profile.stateAt(-1, 0, 0));
                assertThrows(IndexOutOfBoundsException.class, () -> profile.stateAt(0, -1, 0));
                assertThrows(IndexOutOfBoundsException.class, () -> profile.stateAt(0, WIDTH, 0));
                assertThrows(IndexOutOfBoundsException.class, () -> profile.stateAt(0, 0, -1));
                assertThrows(IndexOutOfBoundsException.class, () -> profile.stateAt(0, 0, HEIGHT));
            }
            profile.close();
            assertEquals(0, profileMemory.reservedBytes());
            assertEquals(0, profileMemory.snapshot().activeReservations());
            assertThrows(IllegalStateException.class, () -> profile.stateAt(0, 0, 0));
        }
    }

    @Test
    void refusesInvalidPatternOrBudgetWithoutTransferringSource() {
        var sourceMemory = new MemoryBudget(SOURCE_BYTES);
        var scratchOnly = new MemoryBudget(LENGTH * Integer.BYTES);
        try (var sample = sample(SampleRepeat.Axis.X, false, sourceMemory)) {
            var insufficient = new MemoryBudget(LENGTH * Integer.BYTES - 1);
            assertTrue(RepeatingSampleProfile.extract(sample, SampleRepeat.Axis.X, insufficient)
                    .isErrAnd(SampleRepeat.Error.MEMORY_CAPACITY::equals));
            assertTrue(RepeatingSampleProfile.extract(sample, SampleRepeat.Axis.X, scratchOnly)
                    .isErrAnd(SampleRepeat.Error.MEMORY_CAPACITY::equals));
            assertEquals(0, insufficient.reservedBytes());
            assertEquals(0, scratchOnly.reservedBytes());
            assertEquals(LENGTH * Integer.BYTES, scratchOnly.snapshot().peakBytes());
            assertEquals(SOURCE_BYTES, sourceMemory.reservedBytes());
            assertEquals(state(0, 0, 0), sample.stateAt(0));
        }
        try (var sample = sample(SampleRepeat.Axis.Z, true, sourceMemory)) {
            assertTrue(RepeatingSampleProfile.extract(sample, SampleRepeat.Axis.Z, scratchOnly)
                    .isErrAnd(SampleRepeat.Error.NO_COMPLETE_REPEAT::equals));
            assertEquals(0, scratchOnly.reservedBytes());
            assertEquals(SOURCE_BYTES, sourceMemory.reservedBytes());
        }
        assertEquals(0, sourceMemory.reservedBytes());
    }

    @Test
    void accessAndReleaseRemainOwnerConfined() throws InterruptedException {
        var sourceMemory = new MemoryBudget(SOURCE_BYTES);
        var profileMemory = new MemoryBudget(MOTIF_BYTES);
        try (var sample = sample(SampleRepeat.Axis.X, false, sourceMemory);
                var profile = RepeatingSampleProfile.extract(sample, SampleRepeat.Axis.X, profileMemory)
                        .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            var failure = new AtomicReference<Throwable>();
            var thread = Thread.ofPlatform().start(() -> {
                try {
                    profile.stateAt(0, 0, 0);
                } catch (RuntimeException error) {
                    failure.set(error);
                }
            });
            thread.join();
            assertInstanceOf(WrongThreadException.class, failure.get());
            assertEquals(MOTIF_BYTES, profileMemory.reservedBytes());
        }
        assertEquals(0, profileMemory.reservedBytes());
    }

    @Test
    void createsBoundedStraightPlanWithoutMaterializingExpandedVolume() {
        var anchor = new BlockPoint(-20, 70, 30);
        int length = 9;
        int cells = length * WIDTH * HEIGHT;
        for (var axis : SampleRepeat.Axis.values()) {
            var sourceMemory = new MemoryBudget(SOURCE_BYTES);
            var profileMemory = new MemoryBudget(MOTIF_BYTES);
            var sample = sample(axis, false, sourceMemory);
            var profile = RepeatingSampleProfile.extract(sample, axis, profileMemory)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            boolean x = axis == SampleRepeat.Axis.X;
            var expected = new Cuboid(anchor, new BlockPoint(anchor.x() + (x ? length : WIDTH) - 1,
                    anchor.y() + HEIGHT - 1, anchor.z() + (x ? WIDTH : length) - 1));
            try (sample; profile) {
                var plan = StraightSamplePlan.create(profile, anchor, length, expected, cells)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertSame(sample.source(), plan.source());
                assertEquals(expected, plan.bounds());
                assertEquals(cells, plan.cellCount());
                sample.close();
                int index = 0;
                for (int v = 0; v < HEIGHT; v++) {
                    for (int t = 0; t < WIDTH; t++) {
                        for (int l = 0; l < length; l++) {
                            var position = new BlockPoint(anchor.x() + (x ? l : t), anchor.y() + v,
                                    anchor.z() + (x ? t : l));
                            assertEquals(new StraightSamplePlan.Cell(position, state(l, t, v)), plan.cellAt(index++));
                        }
                    }
                }
                assertEquals(MOTIF_BYTES, profileMemory.reservedBytes());
                assertEquals(MOTIF_BYTES, profileMemory.snapshot().peakBytes());
                assertThrows(IndexOutOfBoundsException.class, () -> plan.cellAt(-1));
                assertThrows(IndexOutOfBoundsException.class, () -> plan.cellAt(cells));
                profile.close();
                assertThrows(IllegalStateException.class, () -> plan.cellAt(0));
            }
            assertEquals(0, sourceMemory.reservedBytes());
            assertEquals(0, profileMemory.reservedBytes());
        }
    }

    @Test
    void rejectsInvalidPlanGeometryAndWideEndpointOverflow() {
        var sourceMemory = new MemoryBudget(SOURCE_BYTES);
        var profileMemory = new MemoryBudget(MOTIF_BYTES);
        var origin = new BlockPoint(0, 0, 0);
        var allowed = new Cuboid(origin, new BlockPoint(8, 1, 2));
        var all = new Cuboid(new BlockPoint(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE),
                new BlockPoint(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE));
        try (var sample = sample(SampleRepeat.Axis.X, false, sourceMemory);
                var profile = RepeatingSampleProfile.extract(sample, SampleRepeat.Axis.X, profileMemory)
                        .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            assertTrue(StraightSamplePlan.create(profile, origin, 0, allowed, 54)
                    .isErrAnd(StraightSamplePlan.Error.INVALID_LENGTH::equals));
            assertTrue(StraightSamplePlan.create(profile, origin, 9, allowed, 53)
                    .isErrAnd(StraightSamplePlan.Error.VOLUME_EXCEEDED::equals));
            assertTrue(StraightSamplePlan.create(profile, origin, Integer.MAX_VALUE, all, Integer.MAX_VALUE)
                    .isErrAnd(StraightSamplePlan.Error.VOLUME_EXCEEDED::equals));
            for (var invalid : new BlockPoint[]{new BlockPoint(-1, 0, 0), new BlockPoint(1, 0, 0),
                    new BlockPoint(0, 1, 0), new BlockPoint(0, 0, 1)}) {
                assertTrue(StraightSamplePlan.create(profile, invalid, 9, allowed, 54)
                        .isErrAnd(StraightSamplePlan.Error.OUTSIDE_BOUNDS::equals));
            }
            var extreme = new BlockPoint(Integer.MAX_VALUE, 0, 0);
            assertTrue(StraightSamplePlan.create(profile, extreme, 2, all, 12)
                    .isErrAnd(StraightSamplePlan.Error.OUTSIDE_BOUNDS::equals));
            var edge = new BlockPoint(Integer.MAX_VALUE - 1, Integer.MAX_VALUE - 1, Integer.MAX_VALUE - 2);
            var plan = StraightSamplePlan.create(profile, edge, 2, all, 12)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(new BlockPoint(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE),
                    plan.cellAt(11).position());
            assertThrows(IllegalArgumentException.class,
                    () -> StraightSamplePlan.create(profile, origin, 9, allowed, 0));
            assertThrows(NullPointerException.class,
                    () -> StraightSamplePlan.create(null, origin, 9, allowed, 54));
            assertThrows(NullPointerException.class,
                    () -> StraightSamplePlan.create(profile, null, 9, allowed, 54));
            assertThrows(NullPointerException.class,
                    () -> StraightSamplePlan.create(profile, origin, 9, null, 54));
            assertEquals(MOTIF_BYTES, profileMemory.reservedBytes());
            profile.close();
            assertThrows(IllegalStateException.class,
                    () -> StraightSamplePlan.create(profile, origin, 9, allowed, 54));
        }
    }

    @Test
    void countsFullStatesUsingOnlyMotifAndReleasesScratch() {
        var anchor = new BlockPoint(0, 0, 0);
        var allowed = new Cuboid(anchor, new BlockPoint(100, 100, 100));
        for (var axis : SampleRepeat.Axis.values()) {
            var sourceMemory = new MemoryBudget(SOURCE_BYTES);
            var profileMemory = new MemoryBudget(MOTIF_BYTES);
            var scratch = new MemoryBudget(MOTIF_BYTES);
            List<RepeatingSampleProfile.StateCount> retained;
            try (var sample = sample(axis, false, sourceMemory);
                    var profile = RepeatingSampleProfile.extract(sample, axis, profileMemory)
                            .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                // Shorter than a period, exact period, multiple periods, and a partial final period.
                for (int length : new int[]{1, 2, 6, 9}) {
                    var plan = StraightSamplePlan.create(profile, anchor, length, allowed, length * WIDTH * HEIGHT)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    var expected = new HashMap<SampleBlockState, Integer>();
                    for (int index = 0; index < plan.cellCount(); index++) {
                        expected.merge(plan.cellAt(index).state(), 1, Integer::sum);
                    }
                    var result = plan.stateCounts(scratch)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    var actual = new HashMap<SampleBlockState, Integer>();
                    int total = 0;
                    for (var entry : result) {
                        assertTrue(entry.count() > 0);
                        assertEquals(null, actual.put(entry.state(), entry.count()));
                        total += entry.count();
                    }
                    assertEquals(expected, actual);
                    assertEquals(plan.cellCount(), total);
                    assertEquals(result, plan.stateCounts(scratch)
                            .unwrapOrElse(error -> { throw new AssertionError(error); }));
                    assertThrows(UnsupportedOperationException.class, result::clear);
                    assertEquals(0, scratch.reservedBytes());
                    assertEquals(0, scratch.snapshot().activeReservations());
                    assertEquals(MOTIF_BYTES, scratch.snapshot().peakBytes());
                    assertEquals(MOTIF_BYTES, profileMemory.reservedBytes());
                }
                var plan = StraightSamplePlan.create(profile, anchor, 9, allowed, 54)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var insufficient = new MemoryBudget(MOTIF_BYTES - 1);
                assertTrue(plan.stateCounts(insufficient).isErr());
                assertEquals(0, insufficient.reservedBytes());
                assertThrows(NullPointerException.class, () -> plan.stateCounts(null));
                retained = plan.stateCounts(scratch)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                profile.close();
                assertThrows(IllegalStateException.class, () -> plan.stateCounts(scratch));
            }
            assertEquals(54, retained.stream().mapToInt(RepeatingSampleProfile.StateCount::count).sum());
            assertEquals(0, sourceMemory.reservedBytes());
            assertEquals(0, profileMemory.reservedBytes());
        }
    }

    @Test
    void countsOnlyCommittedPlacementCandidatesInPlanOrderOnBothAxes() {
        var anchor = new BlockPoint(-20, 70, 30);
        var allowed = new Cuboid(anchor, new BlockPoint(100, 100, 100));
        var air = new SampleBlockState(new NamespacedId("minecraft", "air"), Map.of());
        var unrelated = new SampleBlockState(new NamespacedId("test", "unrelated"), Map.of());
        int length = 9;
        int total = length * WIDTH * HEIGHT;
        for (var axis : SampleRepeat.Axis.values()) {
            var memory = new MemoryBudget(SOURCE_BYTES + MOTIF_BYTES + total);
            var scratch = new MemoryBudget(MOTIF_BYTES);
            List<RepeatingSampleProfile.StateCount> retained;
            try (var sample = sample(axis, false, memory);
                    var profile = RepeatingSampleProfile.extract(sample, axis, memory)
                            .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                var plan = StraightSamplePlan.create(profile, anchor, length, allowed, total)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var indexes = new HashMap<BlockPoint, Integer>();
                for (int index = 0; index < total; index++) {
                    indexes.put(plan.cellAt(index).position(), index);
                }
                try (var map = PlanInspectionMap.create(plan, memory)
                        .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                    assertEquals(List.of(), map.placementCounts(scratch).ok().toOptional().orElseThrow());
                    var denied = new MemoryBudget(MOTIF_BYTES - 1);
                    assertTrue(map.placementCounts(denied).isErr());
                    assertEquals(0, denied.reservedBytes());
                    assertThrows(NullPointerException.class, () -> map.placementCounts(null));
                    BlockSample.Reader reader = (x, y, z) -> {
                        int index = indexes.get(new BlockPoint(x, y, z));
                        return switch (index % 4) {
                            case 0 -> some(air);
                            case 1 -> some(plan.cellAt(index).state());
                            case 2 -> none();
                            default -> some(unrelated);
                        };
                    };
                    var expected = new HashMap<SampleBlockState, Integer>();
                    for (int end : new int[]{7, 31, total}) {
                        int start = map.committedCells();
                        assertTrue(map.advance(end - start, reader, air::equals).isOk());
                        for (int index = start; index < end; index++) {
                            if (index % 4 == 0) {
                                expected.merge(plan.cellAt(index).state(), 1, Integer::sum);
                            }
                        }
                        var result = map.placementCounts(scratch).ok().toOptional().orElseThrow();
                        var actual = new HashMap<SampleBlockState, Integer>();
                        for (var entry : result) {
                            assertEquals(null, actual.put(entry.state(), entry.count()));
                        }
                        assertEquals(expected, actual);
                        assertEquals(0, scratch.reservedBytes());
                    }
                    retained = map.placementCounts(scratch).ok().toOptional().orElseThrow();
                    assertThrows(UnsupportedOperationException.class, retained::clear);
                    profile.close();
                    assertThrows(IllegalStateException.class, () -> map.placementCounts(scratch));
                    map.close();
                    assertThrows(IllegalStateException.class, () -> map.placementCounts(scratch));
                }
            }
            assertEquals(14, retained.stream().mapToInt(RepeatingSampleProfile.StateCount::count).sum());
            assertEquals(MOTIF_BYTES, scratch.peakBytes());
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void countsAirAndDistinctPropertiesEvenForMaximumAdmittedLength() {
        var air = new SampleBlockState(new NamespacedId("minecraft", "air"), Map.of());
        var slab = new SampleBlockState(new NamespacedId("minecraft", "stone_slab"), Map.of("type", "double"));
        var origin = new BlockPoint(0, 0, 0);
        var source = new SpatialZone(new UUID(0, 1), new UUID(0, 2),
                new ZoneDefinition(WORLD, ROAD, new Cuboid(origin, new BlockPoint(3, 0, 0))),
                new Revision(2), new Revision(1), new Revision(2));
        var memory = new MemoryBudget(32);
        try (var sample = BlockSample.capture(source, (x, y, z) -> some(x % 2 == 0 ? air : slab),
                4, 2, memory).unwrapOrElse(error -> { throw new AssertionError(error); });
                var profile = RepeatingSampleProfile.extract(sample, SampleRepeat.Axis.X, memory)
                        .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            int length = Integer.MAX_VALUE;
            var allowed = new Cuboid(origin, new BlockPoint(length - 1, 0, 0));
            var plan = StraightSamplePlan.create(profile, origin, length, allowed, length)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var result = plan.stateCounts(memory)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(List.of(new RepeatingSampleProfile.StateCount(air, length / 2 + 1),
                    new RepeatingSampleProfile.StateCount(slab, length / 2)), result);
            assertEquals(24, memory.reservedBytes());
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void inspectsBoundedRangesAndDistinguishesUnavailableFromAir() {
        var air = new SampleBlockState(new NamespacedId("minecraft", "air"), Map.of());
        var caveAir = new SampleBlockState(new NamespacedId("minecraft", "cave_air"), Map.of());
        var stone = state(0, 0, 0);
        var other = state(1, 0, 0);
        for (var axis : SampleRepeat.Axis.values()) {
            boolean x = axis == SampleRepeat.Axis.X;
            var anchor = new BlockPoint(-7, 40, -8);
            var source = new SpatialZone(new UUID(0, 1), new UUID(0, 2),
                    new ZoneDefinition(WORLD, ROAD, new Cuboid(anchor,
                            new BlockPoint(anchor.x() + (x ? 3 : 0), anchor.y(), anchor.z() + (x ? 0 : 3)))),
                    new Revision(2), new Revision(1), new Revision(2));
            var memory = new MemoryBudget(32);
            try (var sample = BlockSample.capture(source,
                    (bx, by, bz) -> some(((x ? bx - anchor.x() : bz - anchor.z()) % 2 == 0) ? stone : air),
                    4, 2, memory).unwrapOrElse(error -> { throw new AssertionError(error); });
                    var profile = RepeatingSampleProfile.extract(sample, axis, memory)
                            .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                int length = 8;
                var allowed = new Cuboid(anchor, new BlockPoint(anchor.x() + (x ? 7 : 0),
                        anchor.y(), anchor.z() + (x ? 0 : 7)));
                var plan = StraightSamplePlan.create(profile, anchor, length, allowed, length)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var visited = new java.util.ArrayList<BlockPoint>();
                BlockSample.Reader reader = (bx, by, bz) -> {
                    visited.add(new BlockPoint(bx, by, bz));
                    int index = x ? bx - anchor.x() : bz - anchor.z();
                    return switch (index) {
                        case 0 -> some(stone); // exact
                        case 1 -> some(stone); // clearance conflict
                        case 2 -> some(air); // placement candidate
                        case 3 -> none(); // unavailable
                        case 4 -> some(other); // unequal properties
                        case 5 -> some(caveAir); // distinct air state
                        case 6 -> none(); // unavailable desired solid
                        case 7 -> some(air); // exact air
                        default -> throw new AssertionError(index);
                    };
                };
                java.util.function.Predicate<SampleBlockState> isAir =
                        value -> value.equals(air) || value.equals(caveAir);
                var firstDetail = plan.inspectDetailed(0, 4, reader, isAir)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var first = firstDetail.observation();
                assertEquals(new StraightSamplePlan.Markers(some(plan.cellAt(2).position()), some(plan.cellAt(1).position())),
                        firstDetail.markers());
                assertEquals(new StraightSamplePlan.Inspection(0, 4, 1, 1, 1, 0, 1), first);
                assertEquals(4, visited.size());
                var lastDetail = plan.inspectDetailed(first.next(), Integer.MAX_VALUE, reader, isAir)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(new StraightSamplePlan.Markers(none(), some(plan.cellAt(4).position())), lastDetail.markers());
                assertEquals(new StraightSamplePlan.Inspection(4, 8, 1, 0, 0, 2, 1), lastDetail.observation());
                assertEquals(8, visited.size());
                for (int i = 0; i < length; i++) {
                    assertEquals(plan.cellAt(i).position(), visited.get(i));
                }
                assertTrue(plan.inspect(-1, 4, reader, isAir)
                        .isErrAnd(StraightSamplePlan.InspectionError.INVALID_START::equals));
                assertTrue(plan.inspect(length, 4, reader, isAir)
                        .isErrAnd(StraightSamplePlan.InspectionError.INVALID_START::equals));
                assertThrows(IllegalArgumentException.class, () -> plan.inspect(0, 0, reader, isAir));
                assertThrows(NullPointerException.class, () -> plan.inspect(0, 1, null, isAir));
                assertThrows(NullPointerException.class, () -> plan.inspect(0, 1, reader, null));
                assertThrows(NullPointerException.class, () -> plan.inspect(0, 1, (a, b, c) -> null, isAir));
                assertEquals(8, visited.size());
                assertEquals(24, memory.reservedBytes());
                profile.close();
                assertThrows(IllegalStateException.class, () -> plan.inspect(0, 1, reader, isAir));
            }
            assertEquals(0, memory.reservedBytes());
        }
    }

    @Test
    void accumulatesSequentialInspectionAndRejectsTerminalAdvance() {
        var anchor = new BlockPoint(0, 0, 0);
        var allowed = new Cuboid(anchor, new BlockPoint(8, 1, 2));
        var memory = new MemoryBudget(SOURCE_BYTES + MOTIF_BYTES);
        try (var sample = sample(SampleRepeat.Axis.X, false, memory);
                var profile = RepeatingSampleProfile.extract(sample, SampleRepeat.Axis.X, memory)
                        .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            var plan = StraightSamplePlan.create(profile, anchor, 9, allowed, 54)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var session = new PlanInspectionSession(plan);
            var zero = new StraightSamplePlan.Inspection(0, 0, 0, 0, 0, 0, 0);
            assertEquals(zero, session.progress());
            assertEquals(StraightSamplePlan.Markers.EMPTY, session.markers());
            assertTrue(!session.isComplete());
            var reads = new java.util.concurrent.atomic.AtomicInteger();
            var air = new SampleBlockState(new NamespacedId("minecraft", "air"), Map.of());
            BlockSample.Reader reader = (x, y, z) -> {
                int index = reads.getAndIncrement();
                assertEquals(plan.cellAt(index).position(), new BlockPoint(x, y, z));
                return switch (index % 3) {
                    case 0 -> some(plan.cellAt(index).state());
                    case 1 -> some(air);
                    default -> none();
                };
            };
            java.util.function.Predicate<SampleBlockState> isAir = air::equals;
            assertEquals(new StraightSamplePlan.Inspection(0, 10, 4, 3, 0, 0, 3),
                    session.advance(10, reader, isAir).unwrapOrElse(error -> { throw new AssertionError(error); }));
            assertEquals(10, reads.get());
            assertEquals(new StraightSamplePlan.Inspection(0, 54, 18, 18, 0, 0, 18),
                    session.advance(Integer.MAX_VALUE, reader, isAir)
                            .unwrapOrElse(error -> { throw new AssertionError(error); }));
            assertTrue(session.isComplete());
            assertEquals(54, reads.get());
            assertEquals(new StraightSamplePlan.Markers(some(plan.cellAt(1).position()), none()), session.markers());
            assertTrue(session.advance(1, reader, isAir).isErrAnd(PlanInspectionSession.Error.COMPLETE::equals));
            assertEquals(54, reads.get());
            assertEquals(SOURCE_BYTES + MOTIF_BYTES, memory.reservedBytes());
            var cancelled = new PlanInspectionSession(plan);
            cancelled.cancel();
            assertTrue(cancelled.advance(1, reader, isAir)
                    .isErrAnd(PlanInspectionSession.Error.CANCELLED::equals));
            assertEquals(zero, cancelled.progress());
            assertEquals(54, reads.get());
            profile.close();
            assertThrows(IllegalStateException.class, session::progress);
            assertThrows(IllegalStateException.class, session::markers);
            assertThrows(IllegalStateException.class, session::isComplete);
            assertThrows(IllegalStateException.class, session::cancel);
            assertThrows(IllegalStateException.class, () -> new PlanInspectionSession(plan));
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void surveyFailureDoesNotPublishPartialProgressAndReentryIsRejected() {
        var origin = new BlockPoint(0, 0, 0);
        var memory = new MemoryBudget(SOURCE_BYTES + MOTIF_BYTES);
        try (var sample = sample(SampleRepeat.Axis.X, false, memory);
                var profile = RepeatingSampleProfile.extract(sample, SampleRepeat.Axis.X, memory)
                        .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            var plan = StraightSamplePlan.create(profile, origin, 9,
                    new Cuboid(origin, new BlockPoint(8, 1, 2)), 54)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var session = new PlanInspectionSession(plan);
            var zero = session.progress();
            BlockSample.Reader unavailable = (x, y, z) -> none();
            java.util.function.Predicate<SampleBlockState> isAir = value -> false;
            assertThrows(NullPointerException.class, () -> new PlanInspectionSession(null));
            assertThrows(NullPointerException.class, () -> session.advance(1, null, isAir));
            assertThrows(NullPointerException.class, () -> session.advance(1, unavailable, null));
            assertThrows(IllegalArgumentException.class, () -> session.advance(0, unavailable, isAir));
            assertThrows(IllegalStateException.class, () -> session.advance(3, (x, y, z) -> {
                if (x == 1) {
                    throw new IllegalStateException("fixture");
                }
                return none();
            }, isAir));
            assertEquals(zero, session.progress());
            assertThrows(IllegalStateException.class, () -> session.advance(1, (x, y, z) -> {
                session.advance(1, unavailable, isAir);
                return none();
            }, isAir));
            assertThrows(IllegalStateException.class, () -> session.advance(1, (x, y, z) -> {
                session.cancel();
                return none();
            }, isAir));
            assertEquals(zero, session.progress());
            assertEquals(new StraightSamplePlan.Inspection(0, 2, 0, 0, 0, 0, 2),
                    session.advance(2, unavailable, isAir).unwrapOrElse(error -> { throw new AssertionError(error); }));
            session.cancel();
            assertEquals(2, session.progress().next());
            assertTrue(session.advance(2, unavailable, isAir)
                    .isErrAnd(PlanInspectionSession.Error.CANCELLED::equals));
        }
        assertEquals(0, memory.reservedBytes());
    }

    @Test
    void inspectionMapRetainsExactCategoriesWithOneBytePerCell() {
        var air = new SampleBlockState(new NamespacedId("minecraft", "air"), Map.of());
        var solid = state(0, 0, 0);
        var other = state(1, 0, 0);
        var caveAir = new SampleBlockState(new NamespacedId("minecraft", "cave_air"), Map.of());
        for (var axis : SampleRepeat.Axis.values()) {
            boolean x = axis == SampleRepeat.Axis.X;
            var anchor = new BlockPoint(-7, 40, -8);
            var source = new SpatialZone(new UUID(0, 1), new UUID(0, 2),
                    new ZoneDefinition(WORLD, ROAD, new Cuboid(anchor,
                            new BlockPoint(anchor.x() + (x ? 3 : 0), anchor.y(), anchor.z() + (x ? 0 : 3)))),
                    new Revision(2), new Revision(1), new Revision(2));
            var evidence = new MemoryBudget(32);
            var mapBudget = new MemoryBudget(8);
            try (var sample = BlockSample.capture(source,
                    (bx, by, bz) -> some((x ? bx - anchor.x() : bz - anchor.z()) % 2 == 0 ? solid : air),
                    4, 2, evidence).unwrapOrElse(error -> { throw new AssertionError(error); });
                    var profile = RepeatingSampleProfile.extract(sample, axis, evidence)
                            .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                var allowed = new Cuboid(anchor, new BlockPoint(anchor.x() + (x ? 7 : 0),
                        anchor.y(), anchor.z() + (x ? 0 : 7)));
                var plan = StraightSamplePlan.create(profile, anchor, 8, allowed, 8)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var tooSmall = new MemoryBudget(7);
                assertTrue(PlanInspectionMap.create(plan, tooSmall).isErr());
                assertEquals(0, tooSmall.reservedBytes());
                assertThrows(NullPointerException.class, () -> PlanInspectionMap.create(null, mapBudget));
                assertThrows(NullPointerException.class, () -> PlanInspectionMap.create(plan, null));
                try (var map = PlanInspectionMap.create(plan, mapBudget)
                        .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                    assertEquals(8, map.cellCount());
                    assertEquals(0, map.committedCells());
                    assertEquals(8, mapBudget.reservedBytes());
                    assertEquals(1, mapBudget.snapshot().activeReservations());
                    assertTrue(map.observationAt(0).isNone());
                    assertTrue(map.observationAt(7).isNone());
                    assertThrows(IndexOutOfBoundsException.class, () -> map.observationAt(-1));
                    assertThrows(IndexOutOfBoundsException.class, () -> map.observationAt(8));
                    var reads = new java.util.concurrent.atomic.AtomicInteger();
                    BlockSample.Reader reader = (bx, by, bz) -> {
                        int index = reads.getAndIncrement();
                        assertEquals(plan.cellAt(index).position(), new BlockPoint(bx, by, bz));
                        return switch (index) {
                            case 0 -> some(solid);
                            case 1 -> some(solid);
                            case 2 -> some(air);
                            case 3 -> none();
                            case 4 -> some(other);
                            case 5 -> some(caveAir);
                            case 6 -> none();
                            case 7 -> some(air);
                            default -> throw new AssertionError(index);
                        };
                    };
                    java.util.function.Predicate<SampleBlockState> isAir = value -> value.equals(air) || value.equals(caveAir);
                    assertEquals(new StraightSamplePlan.Inspection(0, 4, 1, 1, 1, 0, 1),
                            map.advance(4, reader, isAir).unwrapOrElse(error -> { throw new AssertionError(error); }));
                    assertEquals(4, map.committedCells());
                    assertTrue(map.observationAt(4).isNone());
                    assertEquals(some(StraightSamplePlan.Observation.UNAVAILABLE), map.observationAt(3));
                    assertEquals(new StraightSamplePlan.Inspection(0, 8, 2, 1, 1, 2, 2),
                            map.advance(Integer.MAX_VALUE, reader, isAir)
                                    .unwrapOrElse(error -> { throw new AssertionError(error); }));
                    assertEquals(8, reads.get());
                    assertEquals(8, map.committedCells());
                    assertEquals(new StraightSamplePlan.Markers(
                            some(plan.cellAt(2).position()), some(plan.cellAt(1).position())), map.markers());
                    assertTrue(map.advance(1, reader, isAir).isErrAnd(PlanInspectionSession.Error.COMPLETE::equals));
                    profile.close();
                    var expected = java.util.List.of(StraightSamplePlan.Observation.MATCHING,
                            StraightSamplePlan.Observation.CLEARANCE_CONFLICT, StraightSamplePlan.Observation.PLACEMENT,
                            StraightSamplePlan.Observation.UNAVAILABLE, StraightSamplePlan.Observation.OTHER_MISMATCH,
                            StraightSamplePlan.Observation.OTHER_MISMATCH, StraightSamplePlan.Observation.UNAVAILABLE,
                            StraightSamplePlan.Observation.MATCHING);
                    for (int i = 0; i < expected.size(); i++) {
                        assertEquals(some(expected.get(i)), map.observationAt(i));
                    }
                    assertThrows(IllegalStateException.class, () -> PlanInspectionMap.create(plan, mapBudget));
                    assertEquals(8, mapBudget.reservedBytes());
                    map.close();
                    assertThrows(IllegalStateException.class, map::cellCount);
                    assertThrows(IllegalStateException.class, map::committedCells);
                    assertThrows(IllegalStateException.class, map::markers);
                    assertThrows(IllegalStateException.class, () -> map.observationAt(0));
                    assertThrows(IllegalStateException.class, map::cancel);
                    assertThrows(IllegalStateException.class, () -> map.advance(1, reader, isAir));
                }
                assertEquals(0, mapBudget.reservedBytes());
                assertEquals(0, mapBudget.snapshot().activeReservations());
            }
            assertEquals(0, evidence.reservedBytes());
        }
    }

    @Test
    void inspectionMapDoesNotExposeFailedBatchAndRejectsReentry() throws InterruptedException {
        var origin = new BlockPoint(0, 0, 0);
        var evidence = new MemoryBudget(SOURCE_BYTES + MOTIF_BYTES);
        var budget = new MemoryBudget(54);
        try (var sample = sample(SampleRepeat.Axis.X, false, evidence);
                var profile = RepeatingSampleProfile.extract(sample, SampleRepeat.Axis.X, evidence)
                        .unwrapOrElse(error -> { throw new AssertionError(error); })) {
            var plan = StraightSamplePlan.create(profile, origin, 9,
                    new Cuboid(origin, new BlockPoint(8, 1, 2)), 54)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            try (var map = PlanInspectionMap.create(plan, budget)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                BlockSample.Reader unavailable = (x, y, z) -> none();
                java.util.function.Predicate<SampleBlockState> isAir = ignored -> false;
                assertTrue(map.advance(1, unavailable, isAir).isOk());
                assertThrows(IllegalStateException.class, () -> map.advance(3, (x, y, z) -> {
                    if (x == 2) {
                        throw new IllegalStateException("fixture");
                    }
                    return some(plan.cellAt(x).state());
                }, isAir));
                assertEquals(1, map.committedCells());
                assertEquals(some(StraightSamplePlan.Observation.UNAVAILABLE), map.observationAt(0));
                assertTrue(map.observationAt(1).isNone());
                assertThrows(IllegalStateException.class, () -> map.advance(1, (x, y, z) -> {
                    map.close();
                    return none();
                }, isAir));
                assertThrows(IllegalStateException.class, () -> map.advance(1, (x, y, z) -> {
                    map.advance(1, unavailable, isAir);
                    return none();
                }, isAir));
                assertThrows(IllegalStateException.class, () -> map.advance(1, (x, y, z) -> {
                    map.cancel();
                    return none();
                }, isAir));
                // The map itself must reject a nested call even if the session also rejects it.
                var scratch = new MemoryBudget(MOTIF_BYTES);
                assertTrue(map.advance(1, (x, y, z) -> {
                    assertThrows(IllegalStateException.class, () -> map.placementCounts(scratch));
                    assertEquals(0, scratch.reservedBytes());
                    return none();
                }, isAir).isOk());
                assertEquals(2, map.committedCells());
                assertTrue(map.advance(2, unavailable, isAir).isOk());
                assertEquals(4, map.committedCells());
                assertEquals(some(StraightSamplePlan.Observation.UNAVAILABLE), map.observationAt(1));
                var failure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
                var thread = new Thread(() -> {
                    try {
                        map.observationAt(0);
                    } catch (Throwable error) {
                        failure.set(error);
                    }
                });
                thread.start();
                thread.join();
                assertTrue(failure.get() instanceof WrongThreadException);
                map.cancel();
                assertTrue(map.advance(1, unavailable, isAir).isErrAnd(PlanInspectionSession.Error.CANCELLED::equals));
                assertTrue(map.observationAt(4).isNone());
                assertEquals(54, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
        assertEquals(0, evidence.reservedBytes());
    }
}
