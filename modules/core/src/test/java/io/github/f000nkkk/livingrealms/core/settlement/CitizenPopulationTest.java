package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.ecs.ArchetypeLayout;
import io.github.f000nkkk.livingrealms.core.ecs.ArchetypeSignature;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentSchema;
import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenPopulationTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final UUID SETTLEMENT = new UUID(7, 11);
    private static final UUID FOUNDER = new UUID(13, 17);
    private static final UUID CITIZEN = new UUID(19, 23);
    private static final UUID SECOND = new UUID(19, 29);
    private static final UUID THIRD = new UUID(31, 23);
    private static final UUID UNKNOWN = new UUID(37, 41);
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(-100, -64, -100),
            new BlockPoint(100, 319, 100));

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        assertTrue(builder.register(CitizenPopulation.SCHEMA).isOk());
        return builder.build(Revision.INITIAL);
    }

    private static SettlementRegistry settlements(MemoryBudget budget) {
        var registry = SettlementRegistry.create(Map.of(WORLD, BOUNDS), 1, budget).ok().toOptional().orElseThrow();
        assertTrue(registry.found(SETTLEMENT, FOUNDER, WORLD, new BlockPoint(0, 64, 0)).isOk());
        return registry;
    }

    @Test
    void identityUsesEcsColumnsAndRejectsDuplicateUnknownAndStaleReferences() {
        assertEquals(32, CitizenPopulation.SCHEMA.rowBytes());
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(8192 + SettlementRegistry.memoryBytes(1));
            var catalog = catalog();
            try (var settlements = settlements(budget);
                    var store = EcsStorage.open(budget, backend, 4096, 4, catalog).ok().toOptional().orElseThrow();
                    var foreign = EcsStorage.open(budget, backend, 4096, 4, catalog).ok().toOptional().orElseThrow()) {
                var population = new CitizenPopulation(store, catalog);
                assertTrue(population.admit(settlements, CITIZEN, UNKNOWN)
                        .isErrAnd(CitizenPopulation.Admission.UNKNOWN_SETTLEMENT::equals));
                assertEquals(0, store.size());
                assertEquals(Map.of(), population.countBySettlement().ok().toOptional().orElseThrow());
                assertEquals(Map.of(), population.referenceIndex().ok().toOptional().orElseThrow());
                assertTrue(population.referenceFor(CITIZEN).isNone());
                assertThrows(NullPointerException.class, () -> population.referenceFor(null));
                var first = population.admit(settlements, CITIZEN, SETTLEMENT).ok().toOptional().orElseThrow();
                assertEquals(new CitizenPopulation.Identity(CITIZEN, SETTLEMENT),
                        population.identity(first).toOptional().orElseThrow());
                assertTrue(population.admit(settlements, CITIZEN, SETTLEMENT)
                        .isErrAnd(CitizenPopulation.Admission.DUPLICATE::equals));
                var second = population.admit(settlements, SECOND, SETTLEMENT).ok().toOptional().orElseThrow();
                var third = population.admit(settlements, THIRD, SETTLEMENT).ok().toOptional().orElseThrow();
                assertEquals(new CitizenPopulation.Identity(SECOND, SETTLEMENT),
                        population.identity(second).toOptional().orElseThrow());
                assertEquals(new CitizenPopulation.Identity(THIRD, SETTLEMENT),
                        population.identity(third).toOptional().orElseThrow());
                assertEquals(first, population.referenceFor(CITIZEN).toOptional().orElseThrow());
                assertEquals(second, population.referenceFor(SECOND).toOptional().orElseThrow());
                assertEquals(third, population.referenceFor(THIRD).toOptional().orElseThrow());
                assertTrue(population.referenceFor(new UUID(19, 999)).isNone());
                assertTrue(population.referenceFor(UNKNOWN).isNone());
                var blank = store.tryCreateLocal(new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of())), 1)
                        .ok().toOptional().orElseThrow();
                assertTrue(population.identity(store.referenceLocal(blank).toOptional().orElseThrow()).isNone());
                assertTrue(population.admit(settlements, UNKNOWN, SETTLEMENT)
                        .isErrAnd(CitizenPopulation.Admission.CAPACITY::equals));
                var other = new CitizenPopulation(foreign, catalog)
                        .admit(settlements, CITIZEN, SETTLEMENT).ok().toOptional().orElseThrow();
                assertTrue(population.identity(other).isNone());
                var counts = population.countBySettlement().ok().toOptional().orElseThrow();
                assertEquals(Map.of(SETTLEMENT, 3), counts);
                assertEquals(List.of(CITIZEN, SECOND, THIRD), population.residentIds(SETTLEMENT).ok().toOptional().orElseThrow());
                assertEquals(List.of(), population.residentIds(UNKNOWN).ok().toOptional().orElseThrow());
                assertThrows(NullPointerException.class, () -> population.residentIds(null));
                var index = population.referenceIndex().ok().toOptional().orElseThrow();
                assertEquals(Map.of(CITIZEN, first, SECOND, second, THIRD, third), index);
                assertThrows(UnsupportedOperationException.class, () -> index.remove(CITIZEN));
                assertThrows(UnsupportedOperationException.class, () -> counts.put(UNKNOWN, 1));
                assertTrue(store.destroyLocal(first.handle()));
                assertTrue(population.identity(first).isNone());
                assertTrue(population.referenceFor(CITIZEN).isNone());
                assertEquals(Map.of(SETTLEMENT, 2), population.countBySettlement().ok().toOptional().orElseThrow());
                assertEquals(2, population.countFor(SETTLEMENT));
                assertEquals(0, population.countFor(new UUID(99, 99)));
                assertThrows(NullPointerException.class, () -> population.countFor(null));
                var restored = population.admit(settlements, CITIZEN, SETTLEMENT).ok().toOptional().orElseThrow();
                assertNotEquals(first, restored);
                assertEquals(first, index.get(CITIZEN));
                assertFalse(store.isLive(index.get(CITIZEN)));
                assertEquals(Map.of(CITIZEN, restored, SECOND, second, THIRD, third),
                        population.referenceIndex().ok().toOptional().orElseThrow());
                assertEquals(restored, population.referenceFor(CITIZEN).toOptional().orElseThrow());
                assertEquals(new CitizenPopulation.Identity(CITIZEN, SETTLEMENT),
                        population.identity(restored).toOptional().orElseThrow());
                assertTrue(population.identity(first).isNone());
                assertThrows(NullPointerException.class, () -> population.identity(null));
                assertThrows(NullPointerException.class, () -> population.admit(null, CITIZEN, SETTLEMENT));
                assertThrows(NullPointerException.class, () -> population.admit(settlements, null, SETTLEMENT));
                assertThrows(NullPointerException.class, () -> population.admit(settlements, CITIZEN, null));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void admissionIsBoundedAndMemoryRejectionDoesNotPublish() {
        var budget = new MemoryBudget(131072);
        var catalog = catalog();
        try (var settlements = settlements(budget);
                var limited = EcsStorage.openReclaimable(budget, MemoryBackend.HEAP, 512, 1, catalog, 512)
                        .ok().toOptional().orElseThrow();
                var store = EcsStorage.open(budget, MemoryBackend.HEAP, 65536,
                        CitizenPopulation.MAX_ADMISSION_ROWS + 1, catalog).ok().toOptional().orElseThrow()) {
            assertTrue(new CitizenPopulation(limited, catalog).admit(settlements, CITIZEN, SETTLEMENT)
                    .isErrAnd(error -> error instanceof CitizenPopulation.AllocationRejected));
            assertEquals(0, limited.size());
            var population = new CitizenPopulation(store, catalog);
            for (int i = 0; i < CitizenPopulation.MAX_ADMISSION_ROWS; i++) {
                assertTrue(population.admit(settlements, new UUID(19, i), SETTLEMENT).isOk());
            }
            assertEquals(CitizenPopulation.MAX_ADMISSION_ROWS, store.size());
            assertTrue(population.admit(settlements, UNKNOWN, SETTLEMENT)
                    .isErrAnd(CitizenPopulation.Admission.CAPACITY::equals));
            assertEquals(CitizenPopulation.MAX_ADMISSION_ROWS, store.size());
            assertEquals(Map.of(SETTLEMENT, CitizenPopulation.MAX_ADMISSION_ROWS),
                    population.countBySettlement().ok().toOptional().orElseThrow());
            store.tryCreateLocal(new ArchetypeLayout(ArchetypeSignature.of(catalog,
                    List.of(CitizenPopulation.SCHEMA.id()))), 1).ok().toOptional().orElseThrow();
            assertTrue(population.countBySettlement().isErrAnd(CitizenPopulation.Admission.CAPACITY::equals));
            assertTrue(population.referenceIndex().isErrAnd(CitizenPopulation.Admission.CAPACITY::equals));
            assertTrue(population.residentIds(SETTLEMENT).isErrAnd(CitizenPopulation.Admission.CAPACITY::equals));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void indexRejectsAmbiguousPersistentIds() {
        var catalog = catalog();
        var budget = new MemoryBudget(4096);
        for (var backend : MemoryBackend.values()) {
            try (var store = EcsStorage.open(budget, backend, 4096, 4, catalog).ok().toOptional().orElseThrow()) {
                var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(CitizenPopulation.SCHEMA.id())));
                long first = store.tryCreateLocal(layout, 2).ok().toOptional().orElseThrow();
                long second = store.tryCreateLocal(layout, 2).ok().toOptional().orElseThrow();
                for (long handle : new long[]{first, second}) {
                    store.setLong(handle, 0, 0, CITIZEN.getMostSignificantBits());
                    store.setLong(handle, 0, 1, CITIZEN.getLeastSignificantBits());
                }
                var population = new CitizenPopulation(store, catalog);
                assertTrue(population.referenceIndex().isErrAnd(CitizenPopulation.Admission.DUPLICATE::equals));
                assertTrue(store.destroyLocal(second));
                assertEquals(Map.of(CITIZEN, store.referenceLocal(first).toOptional().orElseThrow()),
                        population.referenceIndex().ok().toOptional().orElseThrow());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void catalogMustBeRegisteredCompatibleAndLocal() {
        var catalog = catalog();
        var budget = new MemoryBudget(4096);
        try (var store = EcsStorage.open(budget, MemoryBackend.HEAP, 4096, 1, catalog)
                .ok().toOptional().orElseThrow()) {
            assertThrows(NullPointerException.class, () -> new CitizenPopulation(null, catalog));
            assertThrows(NullPointerException.class, () -> new CitizenPopulation(store, null));
            var missing = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
            assertThrows(IllegalArgumentException.class, () -> new CitizenPopulation(store, missing));
            var incompatible = new ComponentTypeRegistry.Builder();
            assertTrue(incompatible.register(new ComponentSchema(CitizenPopulation.SCHEMA.id(), 2,
                    CitizenPopulation.SCHEMA.fields())).isOk());
            assertThrows(IllegalArgumentException.class,
                    () -> new CitizenPopulation(store, incompatible.build(Revision.INITIAL)));
            assertThrows(IllegalArgumentException.class, () -> new CitizenPopulation(store, catalog()));
        }
        assertEquals(0, budget.reservedBytes());
    }
}
