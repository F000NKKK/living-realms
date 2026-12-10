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

final class CitizenGenomeStorageTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final UUID SETTLEMENT = new UUID(7, 11);
    private static final UUID FOUNDER = new UUID(13, 17);
    private static final UUID CITIZEN = new UUID(19, 23);
    private static final BlockPoint CENTER = new BlockPoint(0, 64, 0);
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(-100, -64, -100),
            new BlockPoint(100, 319, 100));
    private static final int ARENA_BYTES = 4096;

    private static ComponentTypeRegistry catalog(ComponentSchema genome) {
        var builder = new ComponentTypeRegistry.Builder();
        assertTrue(builder.register(CitizenPopulation.SCHEMA).isOk());
        assertTrue(builder.register(genome).isOk());
        return builder.build(Revision.INITIAL);
    }

    private static SettlementRegistry settlements() {
        return SettlementRegistry.create(Map.of(WORLD, BOUNDS), 2, new MemoryBudget(65536))
                .ok().toOptional().orElseThrow();
    }

    @Test
    void genomeIsWriteOnceAndZeroIsNotAbsence() {
        assertEquals(8, CitizenGenomeStorage.SCHEMA.rowBytes());
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog(CitizenGenomeStorage.SCHEMA);
            var budget = new MemoryBudget(2L * ARENA_BYTES);
            try (var settlements = settlements();
                    var store = EcsStorage.open(budget, backend, ARENA_BYTES, 4, catalog).ok().toOptional().orElseThrow();
                    var foreign = EcsStorage.open(budget, backend, ARENA_BYTES, 4, catalog).ok().toOptional().orElseThrow()) {
                assertTrue(settlements.found(SETTLEMENT, FOUNDER, WORLD, CENTER).isOk());
                var population = new CitizenPopulation(store, catalog);
                var genomes = new CitizenGenomeStorage(store, catalog);
                var citizen = population.admit(settlements, CITIZEN, SETTLEMENT).ok().toOptional().orElseThrow();
                var other = population.admit(settlements, new UUID(29, 31), SETTLEMENT).ok().toOptional().orElseThrow();
                var zero = new CitizenGenetics.Genome(0);
                var nonzero = new CitizenGenetics.Genome(-1);
                assertTrue(genomes.genome(citizen).isNone());
                assertEquals(zero, genomes.initialize(citizen, zero).ok().toOptional().orElseThrow());
                assertEquals(zero, genomes.genome(citizen).toOptional().orElseThrow());
                assertEquals(zero, genomes.initialize(citizen, zero).ok().toOptional().orElseThrow());
                assertTrue(genomes.initialize(citizen, nonzero).isErrAnd(CitizenGenomeStorage.Admission.CONFLICT::equals));
                assertEquals(zero, genomes.genome(citizen).toOptional().orElseThrow());
                assertTrue(genomes.genome(other).isNone());
                assertEquals(nonzero, genomes.initialize(other, nonzero).ok().toOptional().orElseThrow());
                assertEquals(nonzero, genomes.genome(other).toOptional().orElseThrow());
                assertEquals(new CitizenPopulation.Identity(CITIZEN, SETTLEMENT),
                        population.identity(citizen).toOptional().orElseThrow());
                var blankHandle = store.tryCreateLocal(new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of())), 1)
                        .ok().toOptional().orElseThrow();
                var blank = store.referenceLocal(blankHandle).toOptional().orElseThrow();
                var outsider = new CitizenPopulation(foreign, catalog).admit(settlements, CITIZEN, SETTLEMENT)
                        .ok().toOptional().orElseThrow();
                assertTrue(store.destroyLocal(citizen.handle()));
                for (var reference : List.of(blank, outsider, citizen)) {
                    assertTrue(genomes.genome(reference).isNone());
                    assertTrue(genomes.initialize(reference, zero).isErrAnd(CitizenGenomeStorage.Admission.NOT_CITIZEN::equals));
                }
                assertEquals(nonzero, genomes.genome(other).toOptional().orElseThrow());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void allocationRefusalPreservesIdentity() {
        var catalog = catalog(CitizenGenomeStorage.SCHEMA);
        int arenaBytes = 80;
        var budget = new MemoryBudget(arenaBytes);
        try (var settlements = settlements();
                var store = EcsStorage.open(budget, MemoryBackend.HEAP, arenaBytes, 1, catalog)
                        .ok().toOptional().orElseThrow()) {
            assertTrue(settlements.found(SETTLEMENT, FOUNDER, WORLD, CENTER).isOk());
            var population = new CitizenPopulation(store, catalog);
            var reference = population.admit(settlements, CITIZEN, SETTLEMENT).ok().toOptional().orElseThrow();
            var genomes = new CitizenGenomeStorage(store, catalog);
            assertTrue(genomes.initialize(reference, new CitizenGenetics.Genome(1))
                    .isErrAnd(error -> error instanceof CitizenGenomeStorage.AllocationRejected));
            assertTrue(genomes.genome(reference).isNone());
            assertEquals(new CitizenPopulation.Identity(CITIZEN, SETTLEMENT), population.identity(reference).toOptional().orElseThrow());
            assertEquals(1, store.size());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void requiresRegisteredCompatibleSchema() {
        var catalog = catalog(CitizenGenomeStorage.SCHEMA);
        var budget = new MemoryBudget(ARENA_BYTES);
        try (var store = EcsStorage.open(budget, MemoryBackend.HEAP, ARENA_BYTES, 1, catalog)
                .ok().toOptional().orElseThrow()) {
            var missing = new ComponentTypeRegistry.Builder();
            assertTrue(missing.register(CitizenPopulation.SCHEMA).isOk());
            assertThrows(IllegalArgumentException.class, () -> new CitizenGenomeStorage(store, missing.build(Revision.INITIAL)));
            var incompatible = catalog(new ComponentSchema(CitizenGenomeStorage.SCHEMA.id(), 2, CitizenGenomeStorage.SCHEMA.fields()));
            assertThrows(IllegalArgumentException.class, () -> new CitizenGenomeStorage(store, incompatible));
            assertThrows(NullPointerException.class, () -> new CitizenGenomeStorage(null, catalog));
            assertThrows(NullPointerException.class, () -> new CitizenGenomeStorage(store, null));
        }
        assertEquals(0, budget.reservedBytes());
    }
}
