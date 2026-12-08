package io.github.f000nkkk.livingrealms.core.spatial;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SpatialZoneRegistryTest {

    private static final NamespacedId WORLD = id("world");
    private static final NamespacedId OTHER = id("other");
    private static final NamespacedId FUNCTION = id("functional");
    private static final NamespacedId INFRASTRUCTURE = id("infrastructure");
    private static final NamespacedId ROAD = id("road");
    private static final NamespacedId CURB = id("curb");
    private static final NamespacedId EXCLUSIVE = id("exclusive");
    private static final NamespacedId HOME = id("home");
    private static final UUID OWNER = new UUID(0, 100);
    private static final UUID STRANGER = new UUID(0, 200);
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private static final UUID C = new UUID(0, 3);
    private static final UUID D = new UUID(0, 4);
    private static final UUID E = new UUID(0, 5);
    private static final Cuboid LIMITS = box(-100, -64, -100, 100, 319, 100);
    private static final Cuboid SELECTED = box(-2, 0, -2, 2, 0, 2);
    private static final Map<NamespacedId, Cuboid> DIMENSIONS = Map.of(WORLD, LIMITS, OTHER, LIMITS);
    private static final Map<NamespacedId, ZoneType> TYPES = Map.of(
            ROAD, new ZoneType(INFRASTRUCTURE, false),
            CURB, new ZoneType(INFRASTRUCTURE, false),
            EXCLUSIVE, new ZoneType(INFRASTRUCTURE, true),
            HOME, new ZoneType(FUNCTION, true));

    private static NamespacedId id(String value) {
        return new NamespacedId("livingrealms", value);
    }

    private static Cuboid box(int x, int y, int z, int endX, int endY, int endZ) {
        return new Cuboid(new BlockPoint(x, y, z), new BlockPoint(endX, endY, endZ));
    }

    private static ZoneDefinition def(NamespacedId dimension, NamespacedId type, Cuboid bounds) {
        return new ZoneDefinition(dimension, type, bounds);
    }

    private static SpatialZoneRegistry registry() {
        return new SpatialZoneRegistry(DIMENSIONS, TYPES, 5, 1000);
    }

    private static SpatialZone value(Result<SpatialZone, ZoneMutationError> result) {
        return result.unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static void rejected(ZoneMutationError error, Result<SpatialZone, ZoneMutationError> result) {
        assertTrue(result.isErrAnd(error::equals));
    }

    @Test
    void layeredOverlapIsSymmetricAndQueriesAreDimensionScopedAndOrdered() {
        var registry = registry();
        assertEquals(0, registry.zoneCount());
        var road = value(registry.create(OWNER, B, def(WORLD, ROAD, SELECTED)));
        var curb = value(registry.create(OWNER, A, def(WORLD, CURB, SELECTED)));
        var home = value(registry.create(OWNER, C, def(WORLD, HOME, SELECTED)));
        var elsewhere = value(registry.create(OWNER, D, def(OTHER, EXCLUSIVE, SELECTED)));
        assertEquals(4, registry.zoneCount());
        assertEquals(List.of(curb, road, home, elsewhere), registry.snapshot());
        assertEquals(List.of(curb, road, home), registry.intersecting(WORLD, SELECTED));
        assertEquals(List.of(elsewhere), registry.intersecting(OTHER, SELECTED));
        assertEquals(List.of(), registry.intersecting(WORLD, box(3, 0, 0, 3, 0, 0)));
        assertEquals(List.of(curb, road, home), registry.intersecting(WORLD, box(2, 0, 0, 3, 0, 0)));
        rejected(ZoneMutationError.OVERLAP, registry.create(OWNER, E, def(WORLD, EXCLUSIVE, SELECTED)));
        rejected(ZoneMutationError.OVERLAP, registry.create(OWNER, E, def(OTHER, CURB, SELECTED)));
        rejected(ZoneMutationError.DUPLICATE_ID, registry.create(OWNER, B, def(WORLD, ROAD, SELECTED)));
        assertEquals(new Revision(4), registry.revision());
        var adjacent = value(registry.create(OWNER, E, def(WORLD, EXCLUSIVE, box(3, 0, 0, 3, 0, 0))));
        assertEquals(new Revision(5), adjacent.revision());
        rejected(ZoneMutationError.CAPACITY_EXCEEDED,
                registry.create(OWNER, new UUID(0, 6), def(WORLD, ROAD, SELECTED)));
        assertEquals(new Revision(5), registry.revision());
        assertThrows(UnsupportedOperationException.class, () -> registry.snapshot().clear());
        assertThrows(UnsupportedOperationException.class, () -> registry.intersecting(WORLD, SELECTED).clear());
    }

    @Test
    void editRefreshRemoveAreAuthorizedAndRevisionCheckedWithoutAba() {
        var registry = registry();
        var created = value(registry.create(OWNER, A, def(WORLD, ROAD, SELECTED)));
        assertEquals(new Revision(1), created.revision());
        assertEquals(created.revision(), created.geometryRevision());
        assertEquals(Revision.INITIAL, created.contentRevision());
        assertEquals(OWNER, created.owner());
        assertTrue(registry.find(A).isSomeAnd(created::equals));
        var oldView = registry.snapshot();
        rejected(ZoneMutationError.NOT_FOUND, registry.remove(OWNER, B, created.revision()));
        rejected(ZoneMutationError.FORBIDDEN, registry.refresh(STRANGER, A, created.revision()));
        rejected(ZoneMutationError.STALE_REVISION, registry.edit(OWNER, A, Revision.INITIAL, created.definition()));
        var refreshed = value(registry.refresh(OWNER, A, created.revision()));
        assertEquals(new Revision(2), refreshed.revision());
        assertEquals(created.geometryRevision(), refreshed.geometryRevision());
        assertEquals(refreshed.revision(), refreshed.contentRevision());
        assertEquals(created.definition(), refreshed.definition());
        var changed = value(registry.edit(OWNER, A, refreshed.revision(), def(WORLD, EXCLUSIVE, SELECTED)));
        assertEquals(new Revision(3), changed.revision());
        assertEquals(changed.revision(), changed.geometryRevision());
        assertEquals(refreshed.contentRevision(), changed.contentRevision());
        assertEquals(EXCLUSIVE, changed.definition().type());
        var second = value(registry.create(OWNER, B, def(WORLD, ROAD, box(3, 0, 0, 3, 0, 0))));
        rejected(ZoneMutationError.OVERLAP, registry.edit(OWNER, B, second.revision(), def(WORLD, ROAD, SELECTED)));
        assertTrue(registry.find(B).isSomeAnd(second::equals));
        assertEquals(new Revision(4), registry.revision());
        rejected(ZoneMutationError.STALE_REVISION, registry.remove(OWNER, A, refreshed.revision()));
        assertEquals(changed, value(registry.remove(OWNER, A, changed.revision())));
        assertTrue(registry.find(A).isNone());
        assertEquals(new Revision(5), registry.revision());
        var recreated = value(registry.create(OWNER, A, created.definition()));
        assertEquals(new Revision(6), recreated.revision());
        rejected(ZoneMutationError.STALE_REVISION, registry.remove(OWNER, A, created.revision()));
        assertEquals(List.of(created), oldView);
        assertEquals(new Revision(6), registry.revision());
    }

    @Test
    void invalidGeometryAndExhaustedRevisionsLeaveStateUnchanged() {
        var registry = registry();
        assertThrows(IllegalArgumentException.class, () -> new SpatialZoneRegistry(DIMENSIONS, TYPES, 0, 1));
        assertThrows(IllegalArgumentException.class, () -> new SpatialZoneRegistry(DIMENSIONS, TYPES, 1, 0));
        rejected(ZoneMutationError.UNKNOWN_DIMENSION, registry.create(OWNER, A, def(id("missing"), ROAD, SELECTED)));
        rejected(ZoneMutationError.UNKNOWN_TYPE, registry.create(OWNER, A, def(WORLD, id("missing"), SELECTED)));
        rejected(ZoneMutationError.OUT_OF_BOUNDS, registry.create(OWNER, A, def(WORLD, ROAD, box(-101, 0, 0, 0, 0, 0))));
        rejected(ZoneMutationError.OUT_OF_BOUNDS, registry.create(OWNER, A, def(WORLD, ROAD, box(0, 0, 0, 101, 0, 0))));
        rejected(ZoneMutationError.VOLUME_EXCEEDED, registry.create(OWNER, A, def(WORLD, ROAD, box(0, 0, 0, 10, 10, 10))));
        assertEquals(Revision.INITIAL, registry.revision());
        assertEquals(List.of(), registry.snapshot());
        var huge = box(Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE,
                Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
        var unlimited = new SpatialZoneRegistry(Map.of(WORLD, huge), TYPES, 1, Long.MAX_VALUE);
        rejected(ZoneMutationError.VOLUME_EXCEEDED, unlimited.create(OWNER, A, def(WORLD, ROAD, huge)));
        var exhausted = new SpatialZoneRegistry(DIMENSIONS, TYPES, 2, 1000, new Revision(Long.MAX_VALUE - 1));
        var last = value(exhausted.create(OWNER, A, def(WORLD, ROAD, SELECTED)));
        rejected(ZoneMutationError.REVISION_EXHAUSTED, exhausted.create(OWNER, B, last.definition()));
        rejected(ZoneMutationError.REVISION_EXHAUSTED, exhausted.refresh(OWNER, A, last.revision()));
        rejected(ZoneMutationError.REVISION_EXHAUSTED, exhausted.edit(OWNER, A, last.revision(), last.definition()));
        rejected(ZoneMutationError.REVISION_EXHAUSTED, exhausted.remove(OWNER, A, last.revision()));
        assertEquals(List.of(last), exhausted.snapshot());
        assertEquals(new Revision(Long.MAX_VALUE), exhausted.revision());
    }

    @Test
    void sharedBudgetRejectsCompetingRegistryAndRecoversAfterClose() {
        long bytes = SpatialZoneRegistry.indexMemoryBytes(5);
        assertEquals(2620L, bytes);
        assertEquals(60L, SpatialZoneRegistry.queryMemoryBytes(5));
        var parent = new MemoryBudget(bytes);
        var child = parent.child(bytes);
        assertTrue(SpatialZoneRegistry.create(DIMENSIONS, TYPES, 5, 1000, parent.child(bytes - 1))
                .isErrAnd(error -> error == ZoneMutationError.CAPACITY_EXCEEDED));
        assertEquals(0L, parent.reservedBytes());
        try (var first = SpatialZoneRegistry.create(DIMENSIONS, TYPES, 5, 1000, child).ok().toOptional().orElseThrow()) {
            assertEquals(bytes, parent.reservedBytes());
            assertEquals(2L, parent.snapshot().activeReservations());
            assertTrue(SpatialZoneRegistry.create(DIMENSIONS, TYPES, 5, 1000, parent.child(bytes))
                    .isErrAnd(error -> error == ZoneMutationError.CAPACITY_EXCEEDED));
            assertEquals(bytes, parent.reservedBytes());
            assertTrue(first.create(OWNER, A, def(WORLD, ROAD, SELECTED)).isOk());
        }
        assertEquals(0L, parent.reservedBytes());
        try (var second = SpatialZoneRegistry.create(DIMENSIONS, TYPES, 5, 1000, child).ok().toOptional().orElseThrow()) {
            assertEquals(List.of(), second.snapshot());
        }
        assertEquals(0L, child.reservedBytes());
    }

    @Test
    void failedBudgetedRestoreReleasesStagedStorage() {
        var budget = new MemoryBudget(SpatialZoneRegistry.indexMemoryBytes(5));
        ZoneArchive archive;
        try (var original = registry()) {
            value(original.create(OWNER, A, def(WORLD, ROAD, SELECTED)));
            archive = original.archive();
        }
        assertTrue(SpatialZoneRegistry.restore(archive, DIMENSIONS, Map.of(), 5, 1000, budget)
                .isErrAnd(error -> error == ZoneMutationError.UNKNOWN_TYPE));
        assertEquals(0L, budget.reservedBytes());
        assertTrue(SpatialZoneRegistry.restore(archive, DIMENSIONS, TYPES, 5, 1000,
                budget.child(budget.capacityBytes() - 1)).isErrAnd(error -> error == ZoneMutationError.CAPACITY_EXCEEDED));
        try (var restored = SpatialZoneRegistry.restore(archive, DIMENSIONS, TYPES, 5, 1000, budget)
                .ok().toOptional().orElseThrow()) {
            assertEquals(archive.zones(), restored.snapshot());
            assertEquals(budget.capacityBytes(), budget.reservedBytes());
        }
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
    }

    @Test
    void closingRegistryInvalidatesAccessButNotPublishedValues() throws Exception {
        var registry = registry();
        var zone = value(registry.create(OWNER, A, def(WORLD, ROAD, SELECTED)));
        var snapshot = registry.intersecting(WORLD, SELECTED);
        var task = new FutureTask<>(() -> assertThrows(IllegalStateException.class, registry::close));
        new Thread(task).start();
        task.get(5, TimeUnit.SECONDS);
        assertEquals(List.of(zone), registry.snapshot());
        registry.close();
        registry.close();
        assertThrows(IllegalStateException.class, registry::snapshot);
        assertThrows(IllegalStateException.class, () -> registry.intersecting(WORLD, SELECTED));
        assertEquals(List.of(zone), snapshot);
    }

    @Test
    void visitorReturnsUniqueExactMatchesAndRestoresGuardAfterFailure() {
        var wide = box(-4096, -64, -4096, 4096, 319, 4096);
        try (var registry = new SpatialZoneRegistry(Map.of(WORLD, wide, OTHER, wide), TYPES, 5, 100000)) {
            var a = value(registry.create(OWNER, A, def(WORLD, ROAD, box(-16, 0, -16, 16, 0, 16))));
            var b = value(registry.create(OWNER, B, def(WORLD, CURB, SELECTED)));
            value(registry.create(OWNER, C, def(OTHER, ROAD, SELECTED)));
            value(registry.create(OWNER, D, def(WORLD, ROAD, box(0, 10, 0, 0, 10, 0))));
            for (var bounds : List.of(SELECTED, box(-4096, 0, -4096, 4096, 0, 4096))) {
                var visited = new java.util.HashSet<SpatialZone>();
                registry.visitIntersecting(WORLD, bounds, zone -> assertTrue(visited.add(zone)));
                assertEquals(java.util.Set.of(a, b), visited);
            }
            registry.visitIntersecting(id("missing"), wide, zone -> { throw new AssertionError(); });
            registry.visitIntersecting(WORLD, SELECTED, zone -> {
                assertThrows(IllegalStateException.class, registry::snapshot);
                assertThrows(IllegalStateException.class, registry::close);
                assertThrows(IllegalStateException.class, () -> registry.visitIntersecting(WORLD, SELECTED, ignored -> {}));
            });
            assertThrows(IllegalArgumentException.class, () -> registry.visitIntersecting(WORLD, SELECTED,
                    zone -> { throw new IllegalArgumentException("visitor"); }));
            assertEquals(List.of(a, b), registry.intersecting(WORLD, SELECTED));
            assertThrows(NullPointerException.class, () -> registry.visitIntersecting(null, SELECTED, zone -> {}));
            assertThrows(NullPointerException.class, () -> registry.visitIntersecting(WORLD, null, zone -> {}));
            assertThrows(NullPointerException.class, () -> registry.visitIntersecting(WORLD, SELECTED, null));
        }
    }

    @Test
    void orderedQueriesPublishOnlyExactMatchesWithSignedUuidOrderAcrossBothPaths() {
        var world = box(-4096, -64, -4096, 4096, 319, 4096);
        var broad = box(-4096, 0, -4096, 4096, 0, 4096);
        var low = new UUID(Long.MIN_VALUE, Long.MAX_VALUE);
        var high = new UUID(Long.MAX_VALUE, Long.MIN_VALUE);
        try (var registry = new SpatialZoneRegistry(Map.of(WORLD, world, OTHER, world), TYPES, 5, 100000)) {
            var last = value(registry.create(OWNER, high, def(WORLD, ROAD, SELECTED)));
            var first = value(registry.create(OWNER, low, def(WORLD, ROAD, box(-64, 0, -64, 64, 0, 64))));
            var middle = value(registry.create(OWNER, A, def(WORLD, ROAD, SELECTED)));
            value(registry.create(OWNER, B, def(WORLD, ROAD, box(0, 1, 0, 0, 1, 0))));
            value(registry.create(OWNER, C, def(OTHER, ROAD, SELECTED)));
            var expected = List.of(first, middle, last);
            var indexed = registry.intersecting(WORLD, SELECTED);
            var fallback = registry.intersecting(WORLD, broad);
            assertEquals(expected, indexed);
            assertEquals(expected, fallback);
            assertThrows(UnsupportedOperationException.class, indexed::clear);
            assertThrows(UnsupportedOperationException.class, fallback::clear);
            var refreshed = value(registry.refresh(OWNER, low, first.revision()));
            assertEquals(List.of(refreshed, middle, last), registry.intersecting(WORLD, SELECTED));
            assertEquals(expected, indexed);
            assertEquals(expected, fallback);
            assertThrows(NullPointerException.class, () -> registry.intersecting(null, SELECTED));
            assertThrows(NullPointerException.class, () -> registry.intersecting(WORLD, null));
        }
    }

    @Test
    void repeatedFullCapacityLifecycleReturnsSharedBudgetAndRetainsPublishedValues() {
        int capacity = 128;
        long bytes = SpatialZoneRegistry.indexMemoryBytes(capacity);
        var parent = new MemoryBudget(bytes + 1);
        var baseline = parent.reserve(1).unwrapOrElse(error -> { throw new AssertionError(error); });
        try (baseline) {
            var child = parent.child(bytes);
            var closedRegistries = new java.util.ArrayList<SpatialZoneRegistry>();
            for (int cycle = 0; cycle < 4; cycle++) {
                var registry = SpatialZoneRegistry.create(DIMENSIONS, TYPES, capacity, 1000, child)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var first = value(registry.create(OWNER, A, def(WORLD, ROAD, SELECTED)));
                for (int i = 1; i < capacity; i++) {
                    value(registry.create(OWNER, new UUID(1, i), def(WORLD, ROAD, SELECTED)));
                }
                var published = registry.intersecting(WORLD, SELECTED);
                assertEquals(capacity, published.size());
                assertEquals(bytes + 1, parent.reservedBytes());
                assertEquals(3L, parent.snapshot().activeReservations());
                registry.close();
                registry.close();
                closedRegistries.add(registry);
                assertEquals(1L, parent.reservedBytes());
                assertEquals(1L, parent.snapshot().activeReservations());
                assertEquals(0L, child.reservedBytes());
                assertEquals(0L, child.snapshot().activeReservations());
                assertEquals(first, published.getFirst());
                assertEquals(capacity, published.size());
            }
            for (var registry : closedRegistries) {
                assertThrows(IllegalStateException.class, registry::snapshot);
                assertThrows(IllegalStateException.class, () -> registry.find(A));
                registry.close();
            }
        }
        assertEquals(0L, parent.reservedBytes());
        assertEquals(0L, parent.snapshot().activeReservations());
    }

    @Test
    void registryAccessIsOwnerConfined() throws Exception {
        var registry = registry();
        var task = new FutureTask<>(() -> assertThrows(IllegalStateException.class, registry::snapshot));
        new Thread(task).start();
        task.get(5, TimeUnit.SECONDS);
        assertEquals(List.of(), registry.snapshot());
    }
}
