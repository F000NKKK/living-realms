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

    @Test
    void extractsOnlyCurrentOwnedEvidenceAndPreservesHistoricalSamples() {
        var current = zone(FIRST, OWNER, WORLD, BOUNDS, 4, 1, 4);
        var foreign = zone(SECOND, SECOND, WORLD, BOUNDS, 5, 2, 5);
        var evidence = new MemoryBudget(32);
        var output = new MemoryBudget(8);
        var axis = SampleRepeat.Axis.X;
        try (var zones = registry(current, foreign); var repository = new SampleRepository(3)) {
            assertTrue(repository.extractCurrentProfile(zones, OWNER, THIRD, new Revision(4), axis, output)
                    .isErrAnd(SampleRepository.ProfileError.ZONE_UNAVAILABLE::equals));
            assertTrue(repository.extractCurrentProfile(zones, OWNER, SECOND, foreign.revision(), axis, output)
                    .isErrAnd(SampleRepository.ProfileError.ZONE_UNAVAILABLE::equals));
            assertTrue(repository.extractCurrentProfile(zones, OWNER, FIRST, new Revision(3), axis, output)
                    .isErrAnd(SampleRepository.ProfileError.STALE_ZONE::equals));
            assertTrue(repository.extractCurrentProfile(zones, OWNER, FIRST, current.revision(), axis, output)
                    .isErrAnd(SampleRepository.ProfileError.SAMPLE_UNAVAILABLE::equals));
            var historical = zone(FIRST, OWNER, WORLD, BOUNDS, 3, 1, 3);
            store(repository, historical, evidence);
            assertTrue(repository.extractCurrentProfile(zones, OWNER, FIRST, current.revision(), axis, output)
                    .isErrAnd(SampleRepository.ProfileError.STALE_SAMPLE::equals));
            assertEquals(List.of(historical), repository.provenance());
            assertEquals(0, output.snapshot().peakBytes());
            store(repository, current, evidence);
            assertTrue(repository.extractCurrentProfile(zones, OWNER, FIRST, current.revision(),
                    SampleRepeat.Axis.Z, output).isErrAnd(SampleRepository.ProfileError.NO_COMPLETE_REPEAT::equals));
            var insufficient = new MemoryBudget(7);
            assertTrue(repository.extractCurrentProfile(zones, OWNER, FIRST, current.revision(), axis, insufficient)
                    .isErrAnd(SampleRepository.ProfileError.MEMORY_CAPACITY::equals));
            assertEquals(0, insufficient.reservedBytes());
            try (var profile = repository.extractCurrentProfile(zones, OWNER, FIRST, current.revision(), axis, output)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                assertEquals(current, profile.source());
                assertEquals(1, profile.period());
                assertEquals(4, output.reservedBytes());
                assertEquals(8, evidence.reservedBytes());
                var updated = zones.refresh(OWNER, FIRST, current.revision())
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertTrue(repository.extractCurrentProfile(zones, OWNER, FIRST, current.revision(), axis, output)
                        .isErrAnd(SampleRepository.ProfileError.STALE_ZONE::equals));
                assertTrue(repository.extractCurrentProfile(zones, OWNER, FIRST, updated.revision(), axis, output)
                        .isErrAnd(SampleRepository.ProfileError.STALE_SAMPLE::equals));
                assertTrue(repository.remove(FIRST));
                assertEquals(0, evidence.reservedBytes());
                assertEquals(STONE, profile.stateAt(100, 0, 0));
            }
            assertEquals(0, output.reservedBytes());
            assertEquals(0, output.snapshot().activeReservations());
        }
        assertEquals(0, evidence.reservedBytes());
    }

    @Test
    void rejectsExactRevisionWithConflictingMetadataAndTrustedArgumentViolations() {
        var current = zone(FIRST, OWNER, WORLD, BOUNDS, 4, 1, 4);
        var evidence = new MemoryBudget(8);
        var output = new MemoryBudget(8);
        var axis = SampleRepeat.Axis.X;
        try (var zones = registry(current); var repository = new SampleRepository(1)) {
            store(repository, zone(FIRST, OWNER, WORLD, SINGLE, 4, 1, 4), evidence);
            assertTrue(repository.extractCurrentProfile(zones, OWNER, FIRST, current.revision(), axis, output)
                    .isErrAnd(SampleRepository.ProfileError.STALE_SAMPLE::equals));
            assertEquals(0, output.snapshot().peakBytes());
            assertThrows(NullPointerException.class, () -> repository.extractCurrentProfile(
                    null, OWNER, FIRST, current.revision(), axis, output));
            assertThrows(NullPointerException.class, () -> repository.extractCurrentProfile(
                    zones, null, FIRST, current.revision(), axis, output));
            assertThrows(NullPointerException.class, () -> repository.extractCurrentProfile(
                    zones, OWNER, null, current.revision(), axis, output));
            assertThrows(NullPointerException.class, () -> repository.extractCurrentProfile(
                    zones, OWNER, FIRST, null, axis, output));
            assertThrows(NullPointerException.class, () -> repository.extractCurrentProfile(
                    zones, OWNER, FIRST, current.revision(), null, output));
            assertThrows(NullPointerException.class, () -> repository.extractCurrentProfile(
                    zones, OWNER, FIRST, current.revision(), axis, null));
            repository.close();
            assertThrows(IllegalStateException.class, () -> repository.extractCurrentProfile(
                    zones, OWNER, FIRST, current.revision(), axis, output));
        }
        assertEquals(0, evidence.reservedBytes());
    }
}
