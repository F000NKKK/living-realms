package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenSpatialArchiveTest {
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId NETHER = new NamespacedId("minecraft", "the_nether");
    private static final UUID HOME = new UUID(0, 1);
    private static final UUID FIRST = new UUID(0, 2);
    private static final UUID SECOND = new UUID(0, 3);

    @TempDir Path directory;

    private static CitizenPosition.State row(UUID id) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(id, HOME), none());
    }

    private static CitizenSpatialArchive.Snapshot snapshot() {
        var placed = new CitizenPosition.State(new CitizenPopulation.Identity(FIRST, HOME),
                some(new BlockPoint(0, 64, 0)), some(new CitizenGenetics.Genome(123L)),
                some(new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, -9000)),
                some(new CitizenLineage.Founder()), 512);
        // Position has crossed zero but migration has not yet been committed.
        return new CitizenSpatialArchive.Snapshot(16, List.of(
                new CitizenSpatialArchive.Partition(some(new CitizenRegion(WORLD, 16, -1, 0)), List.of(placed)),
                new CitizenSpatialArchive.Partition(none(), List.of(row(SECOND))),
                new CitizenSpatialArchive.Partition(some(new CitizenRegion(NETHER, 16, -1, 0)), List.of())));
    }

    @Test
    void preservesLocalityAndAllResidentFieldsWithoutRuntimeHandles() throws IOException {
        var path = directory.resolve("world.lrsp");
        var original = snapshot();
        CitizenSpatialArchive.save(path, original);
        assertEquals(original, CitizenSpatialArchive.load(path));
        var empty = new CitizenSpatialArchive.Snapshot(32, List.of());
        CitizenSpatialArchive.save(path, empty);
        assertEquals(empty, CitizenSpatialArchive.load(path));
    }

    private static SettlementRegistry settlements(MemoryBudget budget) {
        var settlements = SettlementRegistry.create(Map.of(WORLD,
                new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))), 1, budget)
                .ok().toOptional().orElseThrow();
        settlements.found(HOME, FIRST, WORLD, new BlockPoint(0, 64, 0)).ok().toOptional().orElseThrow();
        return settlements;
    }

    @Test
    void restoresAllComponentsAndResumesPendingMigrationAcrossBackends() throws IOException {
        var file = directory.resolve("restore.lrsp");
        CitizenSpatialArchive.save(file, snapshot());
        var saved = CitizenSpatialArchive.load(file);
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var catalog = CitizenDemographicStorageTest.completeCatalog();
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                var pool = CitizenSpatialPool.restore(saved, settlements, registry, budget, backend, catalog, config)
                        .ok().toOptional().orElseThrow();
                assertEquals(saved, pool.snapshot());
                var first = pool.referenceFor(FIRST).toOptional().orElseThrow();
                var second = pool.referenceFor(SECOND).toOptional().orElseThrow();
                var oldPartition = registry.route(first).toOptional().orElseThrow();
                var newRef = pool.synchronize(settlements, FIRST, 32).ok().toOptional().orElseThrow();
                assertTrue(registry.route(first).isNone());
                var newPartition = registry.route(newRef).toOptional().orElseThrow();
                assertNotEquals(oldPartition, newPartition);
                assertEquals(some(new CitizenRegion(WORLD, 16, 0, 0)),
                        pool.locality(newPartition).toOptional().orElseThrow());
                var positions = new CitizenPosition(registry.storage(newPartition).toOptional().orElseThrow(), catalog);
                assertEquals(saved.partitions().getFirst().citizens(), positions.snapshot().ok().toOptional().orElseThrow());
                assertEquals(second, pool.referenceFor(SECOND).toOptional().orElseThrow());
                assertTrue(pool.remove(FIRST, newRef));
                assertTrue(pool.remove(SECOND, second));
                assertEquals(4, pool.reclaimEmpty(4));
                assertEquals(baseline, budget.reservedBytes());
                // Reload the same bytes: runtime references belong to new registries.
                var reloaded = CitizenSpatialPool.restore(saved, settlements, registry, budget, backend, catalog, config)
                        .ok().toOptional().orElseThrow();
                assertEquals(saved, reloaded.snapshot());
                assertNotEquals(first, reloaded.referenceFor(FIRST).toOptional().orElseThrow());
                assertTrue(reloaded.remove(FIRST, reloaded.referenceFor(FIRST).toOptional().orElseThrow()));
                assertTrue(reloaded.remove(SECOND, reloaded.referenceFor(SECOND).toOptional().orElseThrow()));
                assertEquals(3, reloaded.reclaimEmpty(4));
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void failedRestoreReclaimsEveryPreviouslyAdmittedResidentAndPartition() throws IOException {
        var saved = snapshot();
        var firstPartition = saved.partitions().getFirst();
        var unknown = new CitizenPosition.State(new CitizenPopulation.Identity(SECOND, new UUID(9, 9)), none());
        var invalidPosition = new CitizenPosition.State(new CitizenPopulation.Identity(SECOND, HOME),
                some(new BlockPoint(100, 64, 100)));
        var invalidLineage = new CitizenPosition.State(new CitizenPopulation.Identity(SECOND, HOME), none(),
                none(), none(), some(new CitizenLineage.Parents(SECOND, FIRST)));
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            var catalog = CitizenDemographicStorageTest.completeCatalog();
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 3)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                for (var bad : List.of(unknown, invalidPosition, invalidLineage)) {
                    var invalid = new CitizenSpatialArchive.Snapshot(16, List.of(firstPartition,
                            new CitizenSpatialArchive.Partition(none(), List.of(bad))));
                    var error = CitizenSpatialPool.restore(invalid, settlements, registry, budget, backend, catalog, config)
                            .err().toOptional().orElseThrow();
                    if (bad == unknown) {
                        assertInstanceOf(CitizenSpatialPool.ResidentRejected.class, error);
                    } else {
                        assertInstanceOf(CitizenSpatialPool.ComponentRejected.class, error);
                    }
                    assertEquals(0, registry.size());
                    assertEquals(baseline, budget.reservedBytes());
                }

                // Measure the exact cost of a successful first partition, then
                // deny the second partition using a child budget of that size.
                var single = new CitizenSpatialArchive.Snapshot(16, List.of(firstPartition));
                var probe = CitizenSpatialPool.restore(single, settlements, registry, budget, backend, catalog, config)
                        .ok().toOptional().orElseThrow();
                long bytes = budget.reservedBytes() - baseline;
                assertTrue(probe.remove(FIRST, probe.referenceFor(FIRST).toOptional().orElseThrow()));
                assertEquals(1, probe.reclaimEmpty(1));
                var limited = budget.child(bytes);
                assertInstanceOf(CitizenSpatialPool.ProvisionRejected.class,
                        CitizenSpatialPool.restore(saved, settlements, registry, limited, backend, catalog, config)
                                .err().toOptional().orElseThrow());
                assertEquals(0, limited.reservedBytes());
                assertEquals(0, registry.size());
                assertEquals(baseline, budget.reservedBytes());
                // Successful retry after all failures uses the same registry.
                var restored = CitizenSpatialPool.restore(saved, settlements, registry, budget, backend, catalog, config)
                        .ok().toOptional().orElseThrow();
                assertEquals(saved, restored.snapshot());
                assertTrue(restored.remove(FIRST, restored.referenceFor(FIRST).toOptional().orElseThrow()));
                assertTrue(restored.remove(SECOND, restored.referenceFor(SECOND).toOptional().orElseThrow()));
                assertEquals(3, restored.reclaimEmpty(3));
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void demographicCheckpointBindsParentsAcrossPartitionsAndRestoresWithoutDroppingEvents() throws IOException {
        var path = directory.resolve("demographic.lrsp");
        var base = snapshot();
        var event = CitizenBirthEvent.schedule(HOME, FIRST, SECOND, 9);
        var original = new CitizenSpatialArchive.Snapshot(16, base.partitions(), 10, List.of(event));
        CitizenSpatialArchive.save(path, original);
        assertEquals(original, CitizenSpatialArchive.load(path));
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                assertThrows(IOException.class, () -> CitizenSpatialPool.restore(original, settlements, registry,
                        budget, backend, catalog, config));
                assertEquals(0, registry.size());
                var restored = CitizenSpatialPool.restoreCheckpoint(CitizenSpatialArchive.load(path),
                        settlements, registry, budget, backend, catalog, config).ok().toOptional().orElseThrow();
                assertEquals(10, restored.day());
                assertEquals(List.of(event), restored.births());
                assertEquals(original, restored.pool().snapshot(restored.day(), restored.births()));
                assertTrue(restored.pool().remove(FIRST, restored.pool().referenceFor(FIRST).toOptional().orElseThrow()));
                assertTrue(restored.pool().remove(SECOND, restored.pool().referenceFor(SECOND).toOptional().orElseThrow()));
                assertEquals(3, restored.pool().reclaimEmpty(4));
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void indexedActiveRestorePreflightsCapacityAndRebuildsRoutesAfterRollback() throws IOException {
        var path = directory.resolve("indexed.lrsp");
        var base = snapshot();
        var event = CitizenBirthEvent.schedule(HOME, FIRST, SECOND, 9);
        var saved = new CitizenSpatialArchive.Snapshot(16, base.partitions(), 10, List.of(event));
        CitizenSpatialArchive.save(path, saved);
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                var tiny = CitizenIdentityIndex.allocate(scope.allocateArena(CitizenIdentityIndex.memoryBytes(2))
                        .ok().toOptional().orElseThrow(), 2).ok().toOptional().orElseThrow();
                var routes = CitizenIdentityIndex.allocate(scope.allocateArena(CitizenIdentityIndex.memoryBytes(4))
                        .ok().toOptional().orElseThrow(), 4).ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                var globalCapacity = new CitizenPartitionPool.DirectoryRejected(CitizenPartitionDirectory.Admission.GLOBAL_CAPACITY);
                assertEquals(new CitizenSpatialPool.ResidentRejected(globalCapacity),
                        CitizenSpatialPool.restoreActiveCheckpoint(saved, settlements, registry, budget, backend,
                                catalog, config, 2, tiny).err().toOptional().orElseThrow());
                assertEquals(0, tiny.size());
                assertEquals(0, registry.size());
                assertEquals(baseline, budget.reservedBytes());

                // Refuse a nonempty index without touching its preexisting entry.
                var unrelated = new UUID(8, 8);
                routes.publish(unrelated, 1);
                assertThrows(IllegalArgumentException.class, () -> CitizenSpatialPool.restoreActiveCheckpoint(
                        saved, settlements, registry, budget, backend, catalog, config, 2, routes));
                assertEquals(1L, routes.handle(unrelated));
                assertTrue(routes.remove(unrelated, 1));
                assertEquals(baseline, budget.reservedBytes());

                // Fail after restoring the first partition and admitting a second resident.
                var bad = new CitizenPosition.State(new CitizenPopulation.Identity(SECOND, HOME),
                        some(new BlockPoint(100, 64, 100)));
                var invalid = new CitizenSpatialArchive.Snapshot(16, List.of(base.partitions().getFirst(),
                        new CitizenSpatialArchive.Partition(none(), List.of(bad))), 10, List.of(event));
                assertInstanceOf(CitizenSpatialPool.ComponentRejected.class,
                        CitizenSpatialPool.restoreActiveCheckpoint(invalid, settlements, registry, budget, backend,
                                catalog, config, 2, routes).err().toOptional().orElseThrow());
                assertEquals(0, routes.size());
                assertEquals(0, registry.size());
                assertEquals(baseline, budget.reservedBytes());

                for (int attempt = 0; attempt < 2; attempt++) {
                    var active = CitizenSpatialPool.restoreActiveCheckpoint(CitizenSpatialArchive.load(path),
                            settlements, registry, budget, backend, catalog, config, 2, routes).ok().toOptional().orElseThrow();
                    var pool = active.pool();
                    try (var demography = active.demography()) {
                        assertEquals(saved, active.snapshot());
                        assertEquals(2, routes.size());
                        assertTrue(demography.reserves(event.id()));
                        var first = pool.referenceFor(FIRST).toOptional().orElseThrow();
                        var second = pool.referenceFor(SECOND).toOptional().orElseThrow();
                        var source = registry.route(first).toOptional().orElseThrow();
                        assertEquals(source.handle(), routes.handle(FIRST));
                        assertEquals(registry.route(second).toOptional().orElseThrow().handle(), routes.handle(SECOND));
                        long before = budget.reservedBytes();
                        assertEquals(new CitizenSpatialPool.PoolRejected(globalCapacity),
                                pool.admit(settlements, unrelated, HOME).err().toOptional().orElseThrow());
                        assertEquals(before, budget.reservedBytes());
                        assertEquals(3, registry.size());
                        // A full global index still permits nonallocating route replacement.
                        var moved = pool.synchronize(settlements, FIRST, 32).ok().toOptional().orElseThrow();
                        assertEquals(2, routes.size());
                        assertTrue(registry.route(first).isNone());
                        assertEquals(registry.route(moved).toOptional().orElseThrow().handle(), routes.handle(FIRST));
                        assertNotEquals(source.handle(), routes.handle(FIRST));
                        assertFalse(pool.remove(FIRST, first));
                        assertTrue(pool.remove(FIRST, moved));
                        assertTrue(pool.remove(SECOND, second));
                        assertEquals(0, routes.size());
                        assertEquals(4, pool.reclaimEmpty(4));
                    }
                    assertEquals(0, registry.size());
                    assertEquals(baseline, budget.reservedBytes());
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void restoredPoolGrowsRoutesWithoutInvalidatingResidentsOrDemographicState() throws IOException {
        var base = snapshot();
        var event = CitizenBirthEvent.schedule(HOME, FIRST, SECOND, 9);
        var saved = new CitizenSpatialArchive.Snapshot(16, base.partitions(), 10, List.of(event));
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget);
                    var initialScope = new MemoryScope(budget, backend);
                    var grownScope = new MemoryScope(budget, backend)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var initial = CitizenIdentityIndex.allocate(initialScope.allocateArena(CitizenIdentityIndex.memoryBytes(4))
                        .ok().toOptional().orElseThrow(), 4).ok().toOptional().orElseThrow();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                var active = CitizenSpatialPool.restoreActiveCheckpoint(saved, settlements, registry, budget, backend,
                        catalog, config, 2, initial).ok().toOptional().orElseThrow();
                var pool = active.pool();
                try (var demographic = active.demography()) {
                    var first = pool.referenceFor(FIRST).toOptional().orElseThrow();
                    var second = pool.referenceFor(SECOND).toOptional().orElseThrow();
                    var thirdId = new UUID(0, 4);
                    long before = budget.reservedBytes();
                    try (var denied = new MemoryScope(budget, backend)) {
                        var tooSmall = denied.allocateArena(8).ok().toOptional().orElseThrow();
                        assertInstanceOf(CitizenSpatialPool.PoolRejected.class,
                                pool.growGlobalRoutes(tooSmall, 8).err().toOptional().orElseThrow());
                        assertEquals(0, tooSmall.usedBytes());
                        assertThrows(IllegalArgumentException.class, () -> pool.growGlobalRoutes(tooSmall, 4));
                        assertThrows(IllegalArgumentException.class, () -> pool.growGlobalRoutes(tooSmall, 3));
                    }
                    assertEquals(before, budget.reservedBytes());
                    assertEquals(saved, active.snapshot());
                    assertEquals(first, pool.referenceFor(FIRST).toOptional().orElseThrow());
                    assertEquals(second, pool.referenceFor(SECOND).toOptional().orElseThrow());
                    assertTrue(pool.admit(settlements, thirdId, HOME).isErr());

                    var expanded = pool.growGlobalRoutes(grownScope.allocateArena(CitizenIdentityIndex.memoryBytes(8))
                            .ok().toOptional().orElseThrow(), 8).ok().toOptional().orElseThrow();
                    assertEquals(4, expanded.capacity());
                    assertEquals(2, expanded.size());
                    assertEquals(before + CitizenIdentityIndex.memoryBytes(8), budget.reservedBytes());
                    assertEquals(initial.handle(FIRST), expanded.handle(FIRST));
                    assertEquals(initial.handle(SECOND), expanded.handle(SECOND));
                    initialScope.close();
                    assertEquals(before + CitizenIdentityIndex.memoryBytes(8) - CitizenIdentityIndex.memoryBytes(4),
                            budget.reservedBytes());
                    assertEquals(saved, active.snapshot());
                    assertTrue(demographic.reserves(event.id()));
                    var third = pool.admit(settlements, thirdId, HOME).ok().toOptional().orElseThrow();
                    assertEquals(3, expanded.size());
                    assertEquals(registry.route(third).toOptional().orElseThrow().handle(), expanded.handle(thirdId));
                    var moved = pool.synchronize(settlements, FIRST, 32).ok().toOptional().orElseThrow();
                    assertTrue(registry.route(first).isNone());
                    assertEquals(registry.route(moved).toOptional().orElseThrow().handle(), expanded.handle(FIRST));
                    assertFalse(pool.remove(FIRST, first));
                    assertEquals(second, pool.referenceFor(SECOND).toOptional().orElseThrow());
                    assertTrue(pool.remove(FIRST, moved));
                    assertTrue(pool.remove(SECOND, second));
                    assertTrue(pool.remove(thirdId, third));
                    assertEquals(0, expanded.size());
                    assertEquals(4, pool.reclaimEmpty(4));
                }
                grownScope.close();
                assertEquals(0, registry.size());
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void managedRoutesSelectInitialCapacityAndGrowOnlyOnSuccessfulAllocation() throws IOException {
        var saved = snapshot();
        var thirdId = new UUID(0, 4);
        var fourthId = new UUID(0, 5);
        var fifthId = new UUID(0, 6);
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                assertThrows(IllegalArgumentException.class, () -> new CitizenSpatialPool.RouteConfiguration(8, 4));
                assertThrows(IllegalArgumentException.class, () -> new CitizenSpatialPool.RouteConfiguration(3, 8));
                var impossible = new CitizenSpatialPool.RouteConfiguration(2, 2);
                assertInstanceOf(CitizenSpatialPool.ResidentRejected.class,
                        CitizenSpatialPool.restoreManagedCheckpoint(saved, settlements, registry, budget, backend,
                                catalog, config, 2, impossible).err().toOptional().orElseThrow());
                var routing = new CitizenSpatialPool.RouteConfiguration(2, 8);
                var denied = budget.child(0);
                assertInstanceOf(CitizenSpatialPool.ProvisionRejected.class,
                        CitizenSpatialPool.restoreManagedCheckpoint(saved, settlements, registry, denied, backend,
                                catalog, config, 2, routing).err().toOptional().orElseThrow());
                assertEquals(0, denied.reservedBytes());
                assertEquals(0, registry.size());
                assertEquals(baseline, budget.reservedBytes());
                var routesOnly = budget.child(CitizenIdentityIndex.memoryBytes(4));
                assertInstanceOf(CitizenSpatialPool.DemographyRejected.class,
                        CitizenSpatialPool.restoreManagedCheckpoint(saved, settlements, registry, routesOnly, backend,
                                catalog, config, 2, routing).err().toOptional().orElseThrow());
                assertEquals(0, routesOnly.reservedBytes());
                assertEquals(baseline, budget.reservedBytes());
                var active = CitizenSpatialPool.restoreManagedCheckpoint(saved, settlements, registry, budget, backend,
                        catalog, config, 2, routing).ok().toOptional().orElseThrow();
                var pool = active.pool();
                try (var state = active.demography()) {
                    assertEquals(saved, active.snapshot());
                    assertEquals(0, state.pendingCount());
                    var first = pool.referenceFor(FIRST).toOptional().orElseThrow();
                    var second = pool.referenceFor(SECOND).toOptional().orElseThrow();
                    assertThrows(IllegalStateException.class, pool::closeManagedRoutes);
                    assertThrows(IllegalStateException.class, () -> pool.growGlobalRoutes(null, 16));
                    long before = budget.reservedBytes();
                    try (var pressure = new MemoryScope(budget, backend)) {
                        pressure.allocateArena(Math.toIntExact(budget.availableBytes())).ok().toOptional().orElseThrow();
                        long constrained = budget.reservedBytes();
                        var failure = pool.admit(settlements, thirdId, HOME).err().toOptional().orElseThrow();
                        assertInstanceOf(CitizenPartitionPool.MemoryRejected.class,
                                assertInstanceOf(CitizenSpatialPool.PoolRejected.class, failure).cause());
                        assertEquals(constrained, budget.reservedBytes());
                        assertEquals(saved, active.snapshot());
                        assertEquals(first, pool.referenceFor(FIRST).toOptional().orElseThrow());
                        assertEquals(second, pool.referenceFor(SECOND).toOptional().orElseThrow());
                    }
                    assertEquals(before, budget.reservedBytes());
                    // The unplaced store already has an identity chunk with room.
                    var third = pool.admit(settlements, thirdId, HOME).ok().toOptional().orElseThrow();
                    assertEquals(before + CitizenIdentityIndex.memoryBytes(8) - CitizenIdentityIndex.memoryBytes(4),
                            budget.reservedBytes());
                    var fourth = pool.admit(settlements, fourthId, HOME).ok().toOptional().orElseThrow();
                    long full = budget.reservedBytes();
                    assertEquals(new CitizenSpatialPool.PoolRejected(new CitizenPartitionPool.DirectoryRejected(
                            CitizenPartitionDirectory.Admission.GLOBAL_CAPACITY)),
                            pool.admit(settlements, fifthId, HOME).err().toOptional().orElseThrow());
                    assertEquals(full, budget.reservedBytes());
                    var moved = pool.synchronize(settlements, FIRST, 32).ok().toOptional().orElseThrow();
                    assertTrue(registry.route(first).isNone());
                    assertTrue(pool.remove(FIRST, moved));
                    var fifth = pool.admit(settlements, fifthId, HOME).ok().toOptional().orElseThrow();
                    assertTrue(pool.remove(SECOND, second));
                    assertTrue(pool.remove(thirdId, third));
                    assertTrue(pool.remove(fourthId, fourth));
                    assertTrue(pool.remove(fifthId, fifth));
                    assertEquals(4, pool.reclaimEmpty(4));
                }
                assertEquals(baseline + CitizenIdentityIndex.memoryBytes(8), budget.reservedBytes());
                pool.closeManagedRoutes();
                pool.closeManagedRoutes();
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void streamingRestoreRollsBackLateCorruptionAndCanRetry() throws IOException {
        var base = snapshot();
        var event = CitizenBirthEvent.schedule(HOME, FIRST, SECOND, 9);
        var saved = new CitizenSpatialArchive.Snapshot(16, base.partitions(), 10, List.of(event));
        var file = directory.resolve("stream.lrsp");
        CitizenSpatialArchive.save(file, saved);
        byte[] valid = Files.readAllBytes(file);
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                var routing = new CitizenSpatialPool.RouteConfiguration(2, 8);
                byte[] checksum = valid.clone();
                checksum[checksum.length - 1] ^= 1;
                byte[] trailing = java.util.Arrays.copyOf(valid, valid.length + 1);
                byte[] truncated = java.util.Arrays.copyOf(valid, valid.length - 5);
                for (byte[] corrupt : List.of(checksum, trailing, truncated)) {
                    Files.write(file, corrupt);
                    assertThrows(IOException.class, () -> CitizenSpatialPool.restoreStreamingCheckpoint(file,
                            settlements, registry, budget, backend, catalog, config, 2, routing));
                    assertEquals(0, registry.size());
                    assertEquals(baseline, budget.reservedBytes());
                }
                Files.write(file, valid);
                var limited = new CitizenSpatialPool.RouteConfiguration(2, 2);
                assertInstanceOf(CitizenSpatialPool.ResidentRejected.class,
                        CitizenSpatialPool.restoreStreamingCheckpoint(file, settlements, registry, budget, backend,
                                catalog, config, 2, limited).err().toOptional().orElseThrow());
                assertEquals(0, registry.size());
                assertEquals(baseline, budget.reservedBytes());
                var denied = budget.child(0);
                assertInstanceOf(CitizenSpatialPool.ProvisionRejected.class,
                        CitizenSpatialPool.restoreStreamingCheckpoint(file, settlements, registry, denied, backend,
                                catalog, config, 2, routing).err().toOptional().orElseThrow());
                assertEquals(0, denied.reservedBytes());
                assertEquals(0, registry.size());
                var active = CitizenSpatialPool.restoreStreamingCheckpoint(file, settlements, registry, budget, backend,
                        catalog, config, 2, routing).ok().toOptional().orElseThrow();
                var pool = active.pool();
                try (var demographic = active.demography()) {
                    assertEquals(saved, active.snapshot());
                    assertTrue(demographic.reserves(event.id()));
                    var first = pool.referenceFor(FIRST).toOptional().orElseThrow();
                    var moved = pool.synchronize(settlements, FIRST, 32).ok().toOptional().orElseThrow();
                    assertTrue(registry.route(first).isNone());
                    assertTrue(pool.remove(FIRST, moved));
                    assertTrue(pool.remove(SECOND, pool.referenceFor(SECOND).toOptional().orElseThrow()));
                    assertEquals(4, pool.reclaimEmpty(4));
                }
                pool.closeManagedRoutes();
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    /** Build deliberately invalid semantic records with valid inner and outer checksums. */
    private static byte[] uncheckedSpatialFile(List<CitizenSpatialArchive.Partition> partitions,
            long day, List<CitizenBirthEvent> events) throws IOException {
        var bytes = new java.io.ByteArrayOutputStream();
        var data = new java.io.DataOutputStream(bytes);
        data.writeInt(0x4c525350);
        data.writeInt(2);
        data.writeInt(16);
        data.writeInt(partitions.size());
        for (var partition : partitions) {
            // The test fixtures are deliberately unplaced.
            assertTrue(partition.locality().isNone());
            data.writeByte(0);
            var payload = new java.io.ByteArrayOutputStream();
            CitizenArchiveFile.writeSnapshot(payload,
                    new CitizenArchiveFile.Snapshot(partition.citizens(), List.of(), 0));
            data.writeInt(payload.size());
            payload.writeTo(data);
        }
        data.writeLong(day);
        data.writeInt(events.size());
        for (var event : events) {
            for (var id : List.of(event.id(), event.settlement(), event.mother(), event.father())) {
                data.writeLong(id.getMostSignificantBits());
                data.writeLong(id.getLeastSignificantBits());
            }
            data.writeLong(event.conceivedDay());
            data.writeLong(event.dueDay());
        }
        var crc = new java.util.zip.CRC32C();
        crc.update(bytes.toByteArray());
        data.writeInt((int) crc.getValue());
        return bytes.toByteArray();
    }

    @Test
    void streamingRejectsSemanticCorruptionEvenWithValidChecksums() throws IOException {
        var file = directory.resolve("semantic.lrsp");
        var third = new UUID(0, 4);
        var firstPartition = new CitizenSpatialArchive.Partition(none(), List.of(row(FIRST)));
        var secondPartition = new CitizenSpatialArchive.Partition(none(), List.of(row(SECOND), row(third)));
        var partitions = List.of(firstPartition, secondPartition);
        var event = CitizenBirthEvent.schedule(HOME, FIRST, SECOND, 9);
        var another = CitizenBirthEvent.schedule(HOME, third, SECOND, 9);
        var future = CitizenBirthEvent.schedule(HOME, FIRST, SECOND, 11);
        var unknown = CitizenBirthEvent.schedule(HOME, FIRST, new UUID(9, 9), 9);
        var wrongHome = CitizenBirthEvent.schedule(new UUID(9, 8), FIRST, SECOND, 9);
        var forged = new CitizenBirthEvent(third, HOME, FIRST, SECOND, 9, event.dueDay());
        var busy = CitizenBirthEvent.schedule(HOME, FIRST, third, 10);
        var invalid = new ArrayList<byte[]>();
        invalid.add(uncheckedSpatialFile(List.of(firstPartition, firstPartition), 10, List.of()));
        for (var events : List.of(List.of(event, event), List.of(event, busy),
                List.of(unknown), List.of(wrongHome), List.of(forged), List.of(future))) {
            invalid.add(uncheckedSpatialFile(partitions, 10, events));
        }
        invalid.add(uncheckedSpatialFile(partitions, -1, List.of()));
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                var routing = new CitizenSpatialPool.RouteConfiguration(2, 8);
                for (byte[] bytes : invalid) {
                    Files.write(file, bytes);
                    assertThrows(IOException.class, () -> CitizenSpatialArchive.load(file));
                    assertThrows(IOException.class, () -> CitizenSpatialPool.restoreStreamingCheckpoint(file,
                            settlements, registry, budget, backend, catalog, config, 2, routing));
                    assertEquals(0, registry.size());
                    assertEquals(baseline, budget.reservedBytes());
                }
                var valid = new CitizenSpatialArchive.Snapshot(16, partitions, 10, List.of(event, another));
                CitizenSpatialArchive.save(file, valid);
                assertEquals(new CitizenSpatialPool.DemographyRejected(CitizenDemographicState.Admission.CAPACITY),
                        CitizenSpatialPool.restoreStreamingCheckpoint(file, settlements, registry, budget, backend,
                                catalog, config, 1, routing).err().toOptional().orElseThrow());
                assertEquals(0, registry.size());
                assertEquals(baseline, budget.reservedBytes());
                var active = CitizenSpatialPool.restoreStreamingCheckpoint(file, settlements, registry, budget,
                        backend, catalog, config, 2, routing).ok().toOptional().orElseThrow();
                try (var demographic = active.demography()) {
                    assertEquals(valid, active.snapshot());
                    assertEquals(List.of(event, another), demographic.snapshot());
                    var pool = active.pool();
                    for (var id : List.of(FIRST, SECOND, third)) {
                        assertTrue(pool.remove(id, pool.referenceFor(id).toOptional().orElseThrow()));
                    }
                    assertEquals(2, pool.reclaimEmpty(4));
                }
                active.pool().closeManagedRoutes();
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void streamingSaveMatchesDetachedEncodingAndPreservesPreviousFileOnLateRefusal() throws IOException {
        var firstPartition = new CitizenSpatialArchive.Partition(none(), List.of(row(FIRST)));
        var third = new UUID(0, 4);
        var secondPartition = new CitizenSpatialArchive.Partition(none(), List.of(row(SECOND), row(third)));
        var event = CitizenBirthEvent.schedule(HOME, FIRST, SECOND, 9);
        var another = CitizenBirthEvent.schedule(HOME, third, SECOND, 10);
        var saved = new CitizenSpatialArchive.Snapshot(16, List.of(firstPartition, secondPartition), 10,
                List.of(event, another));
        var streamed = directory.resolve("stream-write.lrsp");
        var detached = directory.resolve("detached-write.lrsp");
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                var routing = new CitizenSpatialPool.RouteConfiguration(2, 8);
                var active = CitizenSpatialPool.restoreManagedCheckpoint(saved, settlements, registry,
                        budget, backend, catalog, config, 2, routing).ok().toOptional().orElseThrow();
                var pool = active.pool();
                try (var demographic = active.demography()) {
                    assertEquals(1, demographic.process(1, ignored -> fail("Event is not due")).inspected());
                    assertEquals(List.of(another, event), demographic.snapshot());
                    var expected = active.snapshot();
                    long before = budget.reservedBytes();
                    CitizenSpatialArchive.save(detached, expected);
                    active.saveStreaming(streamed);
                    byte[] previous = Files.readAllBytes(streamed);
                    assertArrayEquals(Files.readAllBytes(detached), previous);
                    assertEquals(expected, CitizenSpatialArchive.load(streamed));
                    assertEquals(before, budget.reservedBytes());
                    assertEquals(expected, active.snapshot());
                    assertTrue(pool.remove(FIRST, pool.referenceFor(FIRST).toOptional().orElseThrow()));
                    // The missing parent is detected after all resident records have been written.
                    assertThrows(IOException.class, () -> active.saveStreaming(streamed));
                    assertArrayEquals(previous, Files.readAllBytes(streamed));
                    assertEquals(List.of(another, event), demographic.snapshot());
                    assertTrue(pool.remove(SECOND, pool.referenceFor(SECOND).toOptional().orElseThrow()));
                    assertTrue(pool.remove(third, pool.referenceFor(third).toOptional().orElseThrow()));
                    assertEquals(2, pool.reclaimEmpty(4));
                }
                pool.closeManagedRoutes();
                assertEquals(baseline, budget.reservedBytes());
                var reloaded = CitizenSpatialPool.restoreStreamingCheckpoint(streamed, settlements, registry, budget,
                        backend, catalog, config, 2, routing).ok().toOptional().orElseThrow();
                try (var demographic = reloaded.demography()) {
                    assertEquals(List.of(another, event), demographic.snapshot());
                    for (var id : List.of(FIRST, SECOND, third)) {
                        assertTrue(reloaded.pool().remove(id, reloaded.pool().referenceFor(id).toOptional().orElseThrow()));
                    }
                    assertEquals(2, reloaded.pool().reclaimEmpty(4));
                }
                reloaded.pool().closeManagedRoutes();
                assertEquals(baseline, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void rejectsGlobalBirthConflictsWithoutReplacingCheckpoint() throws IOException {
        var path = directory.resolve("births.lrsp");
        var base = snapshot();
        var event = CitizenBirthEvent.schedule(HOME, FIRST, SECOND, 9);
        var valid = new CitizenSpatialArchive.Snapshot(16, base.partitions(), 10, List.of(event));
        CitizenSpatialArchive.save(path, valid);
        var duplicateMother = CitizenBirthEvent.schedule(HOME, FIRST, SECOND, 10);
        var unknownParent = CitizenBirthEvent.schedule(HOME, FIRST, new UUID(9, 9), 9);
        var wrongHome = CitizenBirthEvent.schedule(new UUID(9, 8), FIRST, SECOND, 9);
        var forged = new CitizenBirthEvent(new UUID(7, 7), HOME, FIRST, SECOND, 9, event.dueDay());
        var collision = new CitizenBirthEvent(SECOND, HOME, FIRST, new UUID(9, 9), 9, event.dueDay());
        for (var events : List.of(List.of(event, event), List.of(event, duplicateMother),
                List.of(unknownParent), List.of(wrongHome), List.of(forged), List.of(collision),
                List.of(CitizenBirthEvent.schedule(HOME, FIRST, SECOND, 11)))) {
            assertThrows(IOException.class, () -> CitizenSpatialArchive.save(path,
                    new CitizenSpatialArchive.Snapshot(16, base.partitions(), 10, events)));
            assertEquals(valid, CitizenSpatialArchive.load(path));
        }
        assertThrows(IOException.class, () -> CitizenSpatialArchive.save(path,
                new CitizenSpatialArchive.Snapshot(16, base.partitions(), -1, List.of())));
        assertEquals(valid, CitizenSpatialArchive.load(path));
    }

    @Test
    void rejectsVersionOneEvenWithValidChecksum() throws IOException {
        var path = directory.resolve("legacy.lrsp");
        var base = snapshot();
        CitizenSpatialArchive.save(path, base);
        byte[] current = Files.readAllBytes(path);
        // Version 1 ended immediately after the final LRCT payload, then CRC.
        byte[] legacy = java.util.Arrays.copyOf(current, current.length - Long.BYTES - Integer.BYTES);
        ByteBuffer.wrap(legacy).putInt(4, 1);
        var crc = new java.util.zip.CRC32C();
        crc.update(legacy, 0, legacy.length - Integer.BYTES);
        ByteBuffer.wrap(legacy).putInt(legacy.length - Integer.BYTES, (int) crc.getValue());
        Files.write(path, legacy);
        assertEquals("Unsupported spatial citizen archive version",
                assertThrows(IOException.class, () -> CitizenSpatialArchive.load(path)).getMessage());
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(1 << 20);
            try (var scope = new MemoryScope(budget, backend); var settlements = settlements(budget)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(1024).ok().toOptional().orElseThrow(), 4)
                        .ok().toOptional().orElseThrow();
                long baseline = budget.reservedBytes();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(32, 64, 4096, 65536);
                var routing = new CitizenSpatialPool.RouteConfiguration(2, 8);
                assertEquals("Unsupported spatial citizen archive version",
                        assertThrows(IOException.class, () -> CitizenSpatialPool.restoreStreamingCheckpoint(path,
                                settlements, registry, budget, backend, catalog, config, 2, routing)).getMessage());
                assertEquals(0, registry.size());
                assertEquals(baseline, budget.reservedBytes());
                assertArrayEquals(legacy, Files.readAllBytes(path));
            }
            assertEquals(0, budget.reservedBytes());
        }
        CitizenSpatialArchive.save(path, base);
        assertEquals(2, ByteBuffer.wrap(Files.readAllBytes(path)).getInt(4));
        assertEquals(base, CitizenSpatialArchive.load(path));
    }

    @Test
    void invalidSnapshotsNeverReplaceAValidGeneration() throws IOException {
        var path = directory.resolve("world.lrsp");
        var original = snapshot();
        CitizenSpatialArchive.save(path, original);
        var duplicate = new CitizenSpatialArchive.Partition(none(), List.of(row(FIRST)));
        var wrongWidth = new CitizenSpatialArchive.Partition(some(new CitizenRegion(WORLD, 32, 0, 0)), List.of());
        var longDimension = new CitizenSpatialArchive.Partition(
                some(new CitizenRegion(new NamespacedId("minecraft", "a".repeat(256)), 16, 0, 0)), List.of());
        var tooMany = new ArrayList<CitizenPosition.State>();
        for (int i = 0; i <= CitizenPopulation.MAX_ADMISSION_ROWS; i++) tooMany.add(row(new UUID(1, i)));
        for (var invalid : List.of(
                new CitizenSpatialArchive.Snapshot(0, List.of()),
                new CitizenSpatialArchive.Snapshot(16, List.of(original.partitions().getFirst(), duplicate)),
                new CitizenSpatialArchive.Snapshot(16, List.of(wrongWidth)),
                new CitizenSpatialArchive.Snapshot(16, List.of(longDimension)),
                new CitizenSpatialArchive.Snapshot(16, List.of(new CitizenSpatialArchive.Partition(none(), tooMany))),
                new CitizenSpatialArchive.Snapshot(16, java.util.Collections.nCopies(CitizenSpatialArchive.MAX_PARTITIONS + 1,
                        new CitizenSpatialArchive.Partition(none(), List.of()))))) {
            assertThrows(IOException.class, () -> CitizenSpatialArchive.save(path, invalid));
            assertEquals(original, CitizenSpatialArchive.load(path));
        }
    }

    @Test
    void refusesMalformedHeadersTruncationAndCorruptOuterChecksum() throws IOException {
        var path = directory.resolve("world.lrsp");
        assertThrows(IOException.class, () -> CitizenSpatialArchive.load(path));
        var original = snapshot();
        CitizenSpatialArchive.save(path, original);
        byte[] valid = Files.readAllBytes(path);
        for (int offset : new int[]{0, 4, 8, 12}) {
            byte[] corrupt = valid.clone();
            ByteBuffer.wrap(corrupt).putInt(offset, -1);
            Files.write(path, corrupt);
            assertThrows(IOException.class, () -> CitizenSpatialArchive.load(path));
        }
        byte[] invalidFlag = valid.clone();
        invalidFlag[16] = 9;
        Files.write(path, invalidFlag);
        assertThrows(IOException.class, () -> CitizenSpatialArchive.load(path));
        byte[] checksum = valid.clone();
        checksum[checksum.length - 1] ^= 1;
        Files.write(path, checksum);
        assertThrows(IOException.class, () -> CitizenSpatialArchive.load(path));
        Files.write(path, java.util.Arrays.copyOf(valid, valid.length - 1));
        assertThrows(IOException.class, () -> CitizenSpatialArchive.load(path));
        Files.write(path, java.util.Arrays.copyOf(valid, valid.length + 1));
        assertThrows(IOException.class, () -> CitizenSpatialArchive.load(path));
        Files.write(path, valid);
        assertEquals(original, CitizenSpatialArchive.load(path));
    }
}
