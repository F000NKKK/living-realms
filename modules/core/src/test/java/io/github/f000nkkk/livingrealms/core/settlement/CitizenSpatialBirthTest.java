package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenSpatialBirthTest {
    private static final UUID HOME = new UUID(0, 1);
    private static final UUID MOTHER = new UUID(0, 2);
    private static final UUID FATHER = new UUID(0, 3);
    private static final UUID PROBE = new UUID(0, 4);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final CitizenGenetics.Genome MATERNAL = new CitizenGenetics.Genome(0x0123456789abcdefL);
    private static final CitizenGenetics.Genome PATERNAL = new CitizenGenetics.Genome(0xfedcba9876543210L);
    private static final CitizenBirthEvent EVENT = CitizenBirthEvent.schedule(HOME, MOTHER, FATHER, 9);
    private static final long SEED = 123456L;

    private static SettlementRegistry settlements(MemoryBudget budget) {
        var result = SettlementRegistry.create(Map.of(WORLD,
                new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))), 1, budget)
                .ok().toOptional().orElseThrow();
        result.found(HOME, MOTHER, WORLD, new BlockPoint(0, 64, 0)).ok().toOptional().orElseThrow();
        return result;
    }

    private static CitizenPosition.State parent(UUID id, int x, CitizenLifeProfile.Sex sex,
            CitizenGenetics.Genome genome, CitizenLineage lineage) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(id, HOME),
                some(new BlockPoint(x, 64, 0)), some(genome),
                some(new CitizenLifeProfile(sex, -25L * 365)), some(lineage));
    }

    private static CitizenSpatialArchive.Snapshot saved(CitizenPosition.State mother, CitizenPosition.State father) {
        return new CitizenSpatialArchive.Snapshot(16, List.of(
                new CitizenSpatialArchive.Partition(some(new CitizenRegion(WORLD, 16, -1, 0)), List.of(mother)),
                new CitizenSpatialArchive.Partition(some(new CitizenRegion(WORLD, 16, 0, 0)), List.of(father))),
                9, List.of(EVENT));
    }

    @Test
    void crossPartitionBirthRetriesResourceAndComponentRefusalThenCommitsExactlyOnce() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var root = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(root, backend); var settlements = settlements(root)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                var routes = CitizenIdentityIndex.allocate(scope.allocateArena(CitizenIdentityIndex.memoryBytes(8))
                        .ok().toOptional().orElseThrow(), 8).ok().toOptional().orElseThrow();
                long baseline = root.reservedBytes();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                var mother = parent(MOTHER, -1, CitizenLifeProfile.Sex.FEMALE, MATERNAL, new CitizenLineage.Founder());
                var father = parent(FATHER, 0, CitizenLifeProfile.Sex.MALE, PATERNAL, new CitizenLineage.Founder());
                var active = CitizenSpatialPool.restoreActiveCheckpoint(saved(mother, father), settlements, registry,
                        root, backend, catalog, config, 2, routes).ok().toOptional().orElseThrow();
                var pool = active.pool();
                try (var state = active.demography()) {
                    var motherRef = pool.referenceFor(MOTHER).toOptional().orElseThrow();
                    var fatherRef = pool.referenceFor(FATHER).toOptional().orElseThrow();
                    assertNotEquals(registry.route(motherRef), registry.route(fatherRef));
                    assertEquals(1, state.processBirths(pool, settlements, SEED, 1, id -> fail("not due")).inspected());
                    assertEquals(1, state.processBirthsWithSupply(pool, settlements, SEED, 1,
                            id -> fail("not due")).inspected());
                    state.advanceTo(EVENT.dueDay());
                    assertThrows(IllegalArgumentException.class, () -> state.processBirthsWithSupply(pool, settlements,
                            SEED, 1, id -> new CitizenResourcePolicy.Supply(true, 1000, 3, 2, 0)));
                    assertEquals(List.of(EVENT), state.snapshot());
                    assertEquals(1, state.pendingCountFor(HOME));
                    assertEquals(0, state.pendingCountFor(new UUID(99, 99)));
                    assertEquals(java.util.Map.of(HOME, 1), state.pendingBySettlement());
                    assertEquals(0, state.processBirthsWithSupply(pool, settlements, SEED, 1,
                            id -> new CitizenResourcePolicy.Supply(false, 1000, 3, 2, 1)).completed());
                    assertEquals(List.of(EVENT), state.snapshot());
                    assertTrue(pool.referenceFor(EVENT.id()).isNone());

                    long before = root.reservedBytes();
                    var probe = pool.admit(settlements, PROBE, HOME).ok().toOptional().orElseThrow();
                    long admissionBytes = root.reservedBytes() - before;
                    assertTrue(pool.remove(PROBE, probe));
                    assertEquals(1, pool.reclaimEmpty(1));
                    assertEquals(before, root.reservedBytes());
                    // Permit exactly the new store, index and identity chunk.
                    // The first optional newborn component must then refuse memory.
                    try (var pressure = new MemoryScope(root, backend)) {
                        pressure.allocateArena(Math.toIntExact(root.availableBytes() - admissionBytes))
                                .ok().toOptional().orElseThrow();
                        long constrained = root.reservedBytes();
                        assertEquals(0, state.processBirthsWithSupply(pool, settlements, SEED, 1,
                                id -> new CitizenResourcePolicy.Supply(true, 1000, 3, 2, 1)).completed());
                        assertEquals(List.of(EVENT), state.snapshot());
                        assertTrue(pool.referenceFor(EVENT.id()).isNone());
                        assertEquals(2, registry.size());
                        assertEquals(2, routes.size());
                        assertEquals(io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots.NO_HANDLE,
                                routes.handle(EVENT.id()));
                        assertEquals(constrained, root.reservedBytes());
                    }
                    assertEquals(before, root.reservedBytes());
                    assertEquals(1, state.processBirthsWithSupply(pool, settlements, SEED, 1,
                            id -> new CitizenResourcePolicy.Supply(true, 1000, 3, 2, 1)).completed());
                    assertEquals(0, state.pendingCount());
                    assertEquals(0, state.pendingCountFor(HOME));
                    assertEquals(java.util.Map.of(), state.pendingBySettlement());
                    assertFalse(state.reserves(EVENT.id()));
                    var childRef = pool.referenceFor(EVENT.id()).toOptional().orElseThrow();
                    var childPartition = registry.route(childRef).toOptional().orElseThrow();
                    assertEquals(3, routes.size());
                    assertEquals(childPartition.handle(), routes.handle(EVENT.id()));
                    assertTrue(pool.locality(childPartition).toOptional().orElseThrow().isNone());
                    var child = new CitizenPosition(registry.storage(childPartition).toOptional().orElseThrow(), catalog)
                            .snapshot().ok().toOptional().orElseThrow().getFirst();
                    assertEquals(EVENT.id(), child.identity().citizen());
                    assertEquals(HOME, child.identity().settlement());
                    assertEquals(CitizenGenetics.inherit(SEED, EVENT.id(), MATERNAL, PATERNAL),
                            child.genome().toOptional().orElseThrow());
                    assertEquals(EVENT.dueDay(), child.life().toOptional().orElseThrow().birthDay());
                    assertEquals(new CitizenLineage.Parents(MOTHER, FATHER), child.lineage().toOptional().orElseThrow());
                    assertTrue(child.position().isNone());
                    assertEquals(motherRef, pool.referenceFor(MOTHER).toOptional().orElseThrow());
                    assertEquals(fatherRef, pool.referenceFor(FATHER).toOptional().orElseThrow());
                    assertEquals(0, state.processBirths(pool, settlements, SEED, 1, id -> fail("already completed")).inspected());
                    assertEquals(List.of(), active.snapshot().births());
                    assertTrue(pool.remove(EVENT.id(), childRef));
                }
                for (var id : List.of(MOTHER, FATHER)) {
                    assertTrue(pool.remove(id, pool.referenceFor(id).toOptional().orElseThrow()));
                }
                assertEquals(3, pool.reclaimEmpty(4));
                assertEquals(0, routes.size());
                assertEquals(baseline, root.reservedBytes());
            }
            assertEquals(0, root.reservedBytes());
        }
    }

    @Test
    void managedIndexGrowsForBirthAndRetainsDueEventAtHardLimit() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var root = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(root, backend); var settlements = settlements(root)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                long baseline = root.reservedBytes();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                var mother = parent(MOTHER, -1, CitizenLifeProfile.Sex.FEMALE, MATERNAL, new CitizenLineage.Founder());
                var father = parent(FATHER, 0, CitizenLifeProfile.Sex.MALE, PATERNAL, new CitizenLineage.Founder());
                for (int maximum : new int[]{4, 8}) {
                    var active = CitizenSpatialPool.restoreManagedCheckpoint(saved(mother, father), settlements, registry,
                            root, backend, catalog, config, 2, new CitizenSpatialPool.RouteConfiguration(4, maximum))
                            .ok().toOptional().orElseThrow();
                    var pool = active.pool();
                    try (var state = active.demography()) {
                        state.advanceTo(EVENT.dueDay());
                        var report = state.processBirths(pool, settlements, SEED, 1, id -> true);
                        if (maximum == 4) {
                            assertEquals(0, report.completed());
                            assertEquals(List.of(EVENT), state.snapshot());
                            assertTrue(pool.referenceFor(EVENT.id()).isNone());
                            assertEquals(2, registry.size());
                        } else {
                            assertEquals(1, report.completed());
                            assertEquals(0, state.pendingCount());
                            var child = pool.referenceFor(EVENT.id()).toOptional().orElseThrow();
                            assertTrue(pool.remove(EVENT.id(), child));
                        }
                        assertTrue(pool.remove(MOTHER, pool.referenceFor(MOTHER).toOptional().orElseThrow()));
                        assertTrue(pool.remove(FATHER, pool.referenceFor(FATHER).toOptional().orElseThrow()));
                        assertEquals(maximum == 4 ? 2 : 3, pool.reclaimEmpty(4));
                    }
                    pool.closeManagedRoutes();
                    assertEquals(baseline, root.reservedBytes());
                }
            }
            assertEquals(0, root.reservedBytes());
        }
    }

    @Test
    void missingOrRelatedParentsCancelWithoutPublishingChild() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var root = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(root, backend); var settlements = settlements(root)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                long baseline = root.reservedBytes();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                var mother = parent(MOTHER, -1, CitizenLifeProfile.Sex.FEMALE, MATERNAL, new CitizenLineage.Founder());
                // Both cases have valid archive parent IDs. The second fixture
                // has an ancestor relationship and an unavailable ancestor.
                for (boolean missing : new boolean[]{true, false}) {
                    var father = parent(FATHER, 0, CitizenLifeProfile.Sex.MALE, PATERNAL,
                            missing ? new CitizenLineage.Founder() : new CitizenLineage.Parents(MOTHER, PROBE));
                    var active = CitizenSpatialPool.restoreActiveCheckpoint(saved(mother, father), settlements, registry,
                            root, backend, catalog, config, 2).ok().toOptional().orElseThrow();
                    var pool = active.pool();
                    try (var state = active.demography()) {
                        if (missing) assertTrue(pool.remove(FATHER, pool.referenceFor(FATHER).toOptional().orElseThrow()));
                        state.advanceTo(EVENT.dueDay());
                        assertEquals(1, state.processBirthsWithSupply(pool, settlements, SEED, 1,
                                id -> new CitizenResourcePolicy.Supply(true, 1000, 3, missing ? 1 : 2, 1)).cancelled());
                        assertFalse(state.reserves(EVENT.id()));
                        assertTrue(pool.referenceFor(EVENT.id()).isNone());
                        assertTrue(pool.remove(MOTHER, pool.referenceFor(MOTHER).toOptional().orElseThrow()));
                        if (!missing) assertTrue(pool.remove(FATHER, pool.referenceFor(FATHER).toOptional().orElseThrow()));
                    }
                    assertEquals(2, pool.reclaimEmpty(4));
                    assertEquals(baseline, root.reservedBytes());
                }
            }
            assertEquals(0, root.reservedBytes());
        }
    }

    @Test
    void sameSettlementSupplyIsReadOnceAndCancellationAllowsNextDelivery() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var root = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(root, backend); var settlements = settlements(root)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                long baseline = root.reservedBytes();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                var mother = parent(MOTHER, -1, CitizenLifeProfile.Sex.FEMALE, MATERNAL, new CitizenLineage.Founder());
                var father = parent(FATHER, 0, CitizenLifeProfile.Sex.MALE, PATERNAL, new CitizenLineage.Founder());
                var invalid = CitizenBirthEvent.schedule(HOME, FATHER, MOTHER, 9);
                var initial = new CitizenSpatialArchive.Snapshot(16, saved(mother, father).partitions(),
                        9, List.of(invalid, EVENT));
                var active = CitizenSpatialPool.restoreActiveCheckpoint(initial, settlements, registry,
                        root, backend, catalog, config, 2).ok().toOptional().orElseThrow();
                var pool = active.pool();
                try (var state = active.demography()) {
                    state.advanceTo(EVENT.dueDay());
                    int[] reads = {0};
                    var report = state.processBirthsWithSupply(pool, settlements, SEED, 2, id -> {
                        assertEquals(HOME, id);
                        reads[0]++;
                        return new CitizenResourcePolicy.Supply(true, 63, 3, 2, 2);
                    });
                    assertEquals(new CitizenBirthQueue.Report(2, 1, 1, 0), report);
                    assertEquals(1, reads[0]);
                    assertTrue(pool.referenceFor(invalid.id()).isNone());
                    assertTrue(pool.referenceFor(EVENT.id()).isSome());
                    for (var id : List.of(EVENT.id(), MOTHER, FATHER)) {
                        assertTrue(pool.remove(id, pool.referenceFor(id).toOptional().orElseThrow()));
                    }
                    assertEquals(3, pool.reclaimEmpty(4));
                }
                assertEquals(baseline, root.reservedBytes());
            }
            assertEquals(0, root.reservedBytes());
        }
    }
}
