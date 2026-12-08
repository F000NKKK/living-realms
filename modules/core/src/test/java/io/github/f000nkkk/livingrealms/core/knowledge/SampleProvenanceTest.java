package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZone;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneArchive;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneDefinition;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SampleProvenanceTest {

    private static final UUID OWNER = new UUID(0, 100);
    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);
    private static final UUID THIRD = new UUID(0, 3);
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId OTHER = new NamespacedId("test", "other");
    private static final NamespacedId TYPE = new NamespacedId("test", "road");
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(1, 0, 0));
    private static final Cuboid SINGLE = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(0, 0, 0));
    private static final SampleBlockState STONE = new SampleBlockState(new NamespacedId("test", "stone"), Map.of());

    private static SpatialZone zone(UUID id, UUID owner, NamespacedId world, Cuboid bounds,
            long revision, long geometry, long content) {
        return new SpatialZone(id, owner, new ZoneDefinition(world, TYPE, bounds),
                new Revision(revision), new Revision(geometry), new Revision(content));
    }

    private static SpatialZoneRegistry registry(SpatialZone... zones) {
        return SpatialZoneRegistry.restore(new ZoneArchive(new Revision(10), List.of(zones)),
                Map.of(WORLD, BOUNDS, OTHER, BOUNDS), Map.of(TYPE, new ZoneType(TYPE, false)), 4, 2)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static void store(SampleRepository repository, SpatialZone source, MemoryBudget budget) {
        int count = (int) source.definition().bounds().volume();
        var sample = BlockSample.restore(source, List.of(STONE), new int[count], count, 1, budget)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        assertTrue(repository.store(sample).isOk());
    }

    @Test
    void distinguishesCurrentHistoricalAndOrphanedWithoutDiscardingEvidence() {
        var current = zone(FIRST, OWNER, WORLD, BOUNDS, 4, 1, 4);
        var newer = zone(SECOND, OWNER, WORLD, BOUNDS, 6, 6, 3);
        var historical = zone(SECOND, OWNER, WORLD, SINGLE, 3, 2, 3);
        var orphan = zone(THIRD, OWNER, WORLD, SINGLE, 7, 7, 0);
        var budget = new MemoryBudget(16);
        try (var zones = registry(current, newer); var repository = new SampleRepository(3)) {
            assertEquals(List.of(), SampleProvenance.inspect(repository, zones)
                    .unwrapOrElse(error -> { throw new AssertionError(error); }));
            store(repository, orphan, budget);
            store(repository, historical, budget);
            store(repository, current, budget);
            var report = SampleProvenance.inspect(repository, zones)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(List.of(new SampleProvenance.Entry(current, SampleProvenance.Status.CURRENT),
                    new SampleProvenance.Entry(historical, SampleProvenance.Status.HISTORICAL),
                    new SampleProvenance.Entry(orphan, SampleProvenance.Status.ORPHANED)), report);
            assertThrows(UnsupportedOperationException.class, report::clear);
            assertEquals(List.of(current, historical, orphan), repository.provenance());
            assertThrows(UnsupportedOperationException.class, () -> repository.provenance().clear());
            assertEquals(16L, budget.reservedBytes());
            assertTrue(repository.stateAt(THIRD, 0).isSomeAnd(STONE::equals));
        }
        assertEquals(0L, budget.reservedBytes());
    }

    private static void rejected(SpatialZone source, SpatialZone current, SampleProvenance.Conflict expected) {
        var budget = new MemoryBudget(8);
        try (var zones = registry(current); var repository = new SampleRepository(1)) {
            store(repository, source, budget);
            long before = budget.reservedBytes();
            assertTrue(SampleProvenance.inspect(repository, zones)
                    .isErrAnd(new SampleProvenance.Failure(source.id(), expected)::equals));
            assertEquals(before, budget.reservedBytes());
            assertEquals(List.of(source), repository.provenance());
        }
        assertEquals(0L, budget.reservedBytes());
    }

    @Test
    void refusesInvalidIdentityGeometryAndRevisionConflicts() {
        var current = zone(FIRST, OWNER, WORLD, BOUNDS, 6, 2, 6);
        for (var source : List.of(
                zone(FIRST, OWNER, WORLD, BOUNDS, 11, 2, 11),
                zone(FIRST, OWNER, WORLD, BOUNDS, 1, 0, 1),
                zone(FIRST, OWNER, WORLD, BOUNDS, 2, 2, 2),
                zone(FIRST, OWNER, WORLD, BOUNDS, 3, 2, 1))) {
            rejected(source, current, SampleProvenance.Conflict.INVALID_REVISIONS);
        }
        rejected(zone(FIRST, SECOND, WORLD, BOUNDS, 6, 2, 6), current,
                SampleProvenance.Conflict.IDENTITY_MISMATCH);
        rejected(zone(FIRST, OWNER, OTHER, BOUNDS, 6, 2, 6), current,
                SampleProvenance.Conflict.IDENTITY_MISMATCH);
        rejected(zone(FIRST, OWNER, WORLD, BOUNDS, 7, 2, 7), current,
                SampleProvenance.Conflict.REVISION_CONFLICT);
        rejected(zone(FIRST, OWNER, WORLD, BOUNDS, 5, 5, 1), current,
                SampleProvenance.Conflict.REVISION_CONFLICT);
        var geometryLatest = zone(FIRST, OWNER, WORLD, BOUNDS, 6, 6, 2);
        rejected(zone(FIRST, OWNER, WORLD, BOUNDS, 5, 1, 5), geometryLatest,
                SampleProvenance.Conflict.REVISION_CONFLICT);
        rejected(zone(FIRST, OWNER, WORLD, SINGLE, 5, 2, 5), current,
                SampleProvenance.Conflict.GEOMETRY_CONFLICT);
        rejected(zone(FIRST, OWNER, WORLD, BOUNDS, 6, 1, 6), current,
                SampleProvenance.Conflict.REVISION_CONFLICT);
        var budget = new MemoryBudget(8);
        try (var zones = registry(current); var repository = new SampleRepository(1)) {
            var old = zone(FIRST, OWNER, WORLD, BOUNDS, 5, 2, 5);
            store(repository, old, budget);
            assertTrue(SampleProvenance.inspect(repository, zones).isOkAnd(report ->
                    report.equals(List.of(new SampleProvenance.Entry(old, SampleProvenance.Status.HISTORICAL)))));
        }
    }

    @Test
    void guardsTrustedArgumentsAndClosedRepository() {
        try (var zones = registry(); var repository = new SampleRepository(1)) {
            assertThrows(NullPointerException.class, () -> SampleProvenance.inspect(null, zones));
            assertThrows(NullPointerException.class, () -> SampleProvenance.inspect(repository, null));
            repository.close();
            assertThrows(IllegalStateException.class, repository::provenance);
            assertThrows(IllegalStateException.class, () -> SampleProvenance.inspect(repository, zones));
            assertThrows(NullPointerException.class, () -> new SampleProvenance.Failure(null,
                    SampleProvenance.Conflict.INVALID_REVISIONS));
            assertThrows(NullPointerException.class, () -> new SampleProvenance.Failure(FIRST, null));
            assertThrows(NullPointerException.class, () -> new SampleProvenance.Entry(null,
                    SampleProvenance.Status.CURRENT));
            assertThrows(NullPointerException.class, () -> new SampleProvenance.Entry(
                    zone(FIRST, OWNER, WORLD, BOUNDS, 1, 1, 0), null));
        }
    }
}
