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

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenDemographicStateTest {
    private static final UUID HOME = new UUID(0, 1);
    private static final UUID MOTHER = new UUID(0, 2);
    private static final UUID FATHER = new UUID(0, 3);
    private static final UUID OTHER = new UUID(0, 4);
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final CitizenBirthEvent FIRST = CitizenBirthEvent.schedule(HOME, MOTHER, FATHER, 9);
    private static final CitizenBirthEvent SECOND = CitizenBirthEvent.schedule(HOME, OTHER, FATHER, 10);

    private static SettlementRegistry settlements(MemoryBudget budget) {
        var registry = SettlementRegistry.create(Map.of(WORLD,
                new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))), 1, budget)
                .ok().toOptional().orElseThrow();
        registry.found(HOME, MOTHER, WORLD, new BlockPoint(0, 64, 0)).ok().toOptional().orElseThrow();
        return registry;
    }

    private static CitizenPosition.State row(UUID id) {
        return new CitizenPosition.State(new CitizenPopulation.Identity(id, HOME), none());
    }

    private static CitizenSpatialArchive.Snapshot saved() {
        return new CitizenSpatialArchive.Snapshot(16, List.of(
                new CitizenSpatialArchive.Partition(none(), List.of(row(MOTHER), row(OTHER))),
                new CitizenSpatialArchive.Partition(none(), List.of(row(FATHER)))), 10, List.of(FIRST, SECOND));
    }

    @Test
    void activeRestorePreservesInspectionOrderAndConfinesMutation() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var root = new MemoryBudget(65536);
            try (var scope = new MemoryScope(root, backend); var settlements = settlements(root)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(512).ok().toOptional().orElseThrow(), 2)
                        .ok().toOptional().orElseThrow();
                long baseline = root.reservedBytes();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(8, 16, 1024, 8192);
                var restored = CitizenSpatialPool.restoreActiveCheckpoint(saved(), settlements, registry,
                        root, backend, catalog, config, 3).ok().toOptional().orElseThrow();
                var pool = restored.pool();
                try (var state = restored.demography()) {
                    assertEquals(saved(), restored.snapshot());
                    assertEquals(2, state.pendingCount());
                    assertTrue(state.reserves(FIRST.id()));
                    assertFalse(state.reserves(FATHER));
                    assertEquals(new CitizenPopulation.Identity(MOTHER, HOME), pool.identity(MOTHER).toOptional().orElseThrow());
                    assertTrue(pool.identity(new UUID(9, 9)).isNone());
                    assertThrows(IllegalArgumentException.class, () -> state.advanceTo(9));
                    assertEquals(CitizenDemographicState.Admission.INVALID_EVENT,
                            state.schedule(pool, FIRST).err().toOptional().orElseThrow());
                    var absent = CitizenBirthEvent.schedule(HOME, MOTHER, new UUID(9, 9), 10);
                    assertEquals(CitizenDemographicState.Admission.UNKNOWN_PARENT,
                            state.schedule(pool, absent).err().toOptional().orElseThrow());
                    assertEquals(new CitizenDemographicState.QueueRejected(CitizenBirthQueue.Rejection.DUPLICATE_EVENT),
                            state.schedule(pool, SECOND).err().toOptional().orElseThrow());
                    assertFalse(state.hasDueWithin(2));
                    assertEquals(1, state.process(1, event -> fail("not due")).inspected());
                    assertEquals(List.of(SECOND, FIRST), state.snapshot());
                    state.advanceTo(290);
                    assertTrue(state.hasDueWithin(1));
                    assertEquals(1, state.process(1, event -> {
                        assertEquals(SECOND, event);
                        assertThrows(IllegalStateException.class, state::close);
                        assertThrows(IllegalStateException.class, () -> state.advanceTo(291));
                        assertThrows(IllegalStateException.class, () -> state.process(1, e -> fail("nested")));
                        return CitizenBirthQueue.Outcome.RETRY;
                    }).inspected());
                    assertEquals(List.of(FIRST, SECOND), state.snapshot());
                    assertEquals(1, state.process(1, event -> CitizenBirthQueue.Outcome.CANCELLED).cancelled());
                    assertFalse(state.reserves(FIRST.id()));
                    var replacement = CitizenBirthEvent.schedule(HOME, MOTHER, FATHER, 290);
                    assertEquals(replacement, state.schedule(pool, replacement).ok().toOptional().orElseThrow());
                    assertEquals(List.of(SECOND, replacement), restored.snapshot().births());
                    assertEquals(290, restored.snapshot().day());
                }
                for (var id : List.of(MOTHER, OTHER, FATHER)) {
                    assertTrue(pool.remove(id, pool.referenceFor(id).toOptional().orElseThrow()));
                }
                assertEquals(2, pool.reclaimEmpty(2));
                assertEquals(baseline, root.reservedBytes());
            }
            assertEquals(0, root.reservedBytes());
        }
    }

    @Test
    void queueAndResidentRefusalsNeverPublishPartialState() throws IOException {
        for (var backend : MemoryBackend.values()) {
            var root = new MemoryBudget(65536);
            try (var scope = new MemoryScope(root, backend); var settlements = settlements(root)) {
                var registry = PartitionRegistry.allocate(scope.allocateArena(512).ok().toOptional().orElseThrow(), 2)
                        .ok().toOptional().orElseThrow();
                var catalog = CitizenDemographicStorageTest.completeCatalog();
                var config = new CitizenPartitionPool.Configuration(8, 16, 1024, 8192);
                long baseline = root.reservedBytes();
                assertEquals(new CitizenSpatialPool.DemographyRejected(CitizenDemographicState.Admission.CAPACITY),
                        CitizenSpatialPool.restoreActiveCheckpoint(saved(), settlements, registry, root, backend,
                                catalog, config, 1).err().toOptional().orElseThrow());
                var denied = root.child(0);
                assertInstanceOf(CitizenSpatialPool.DemographyRejected.class,
                        CitizenSpatialPool.restoreActiveCheckpoint(saved(), settlements, registry, denied, backend,
                                catalog, config, 2).err().toOptional().orElseThrow());
                var queueOnly = root.child(CitizenBirthQueue.memoryBytes(2));
                assertInstanceOf(CitizenSpatialPool.ProvisionRejected.class,
                        CitizenSpatialPool.restoreActiveCheckpoint(saved(), settlements, registry, queueOnly, backend,
                                catalog, config, 2).err().toOptional().orElseThrow());
                assertEquals(0, queueOnly.reservedBytes());
                assertEquals(0, registry.size());
                assertEquals(baseline, root.reservedBytes());
                assertThrows(IllegalArgumentException.class, () ->
                        CitizenSpatialPool.restoreActiveCheckpoint(saved(), settlements, registry, root, backend,
                                catalog, config, 0));
                assertEquals(baseline, root.reservedBytes());
            }
            assertEquals(0, root.reservedBytes());
        }
    }
}
