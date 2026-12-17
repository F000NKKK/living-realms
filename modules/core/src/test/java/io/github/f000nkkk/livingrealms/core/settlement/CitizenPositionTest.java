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

final class CitizenPositionTest {

    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId OTHER = new NamespacedId("minecraft", "the_nether");
    private static final UUID SETTLEMENT = new UUID(7, 11);
    private static final UUID FOUNDER = new UUID(13, 17);
    private static final UUID CITIZEN = new UUID(19, 23);
    private static final UUID SECOND = new UUID(29, 31);
    private static final BlockPoint CENTER = new BlockPoint(0, 64, 0);
    private static final Cuboid BOUNDS = new Cuboid(new BlockPoint(-100, -64, -100),
            new BlockPoint(100, 319, 100));
    private static final int ARENA_BYTES = 4096;

    private static ComponentTypeRegistry catalog(ComponentSchema position) {
        var builder = new ComponentTypeRegistry.Builder();
        assertTrue(builder.register(CitizenPopulation.SCHEMA).isOk());
        assertTrue(builder.register(position).isOk());
        return builder.build(Revision.INITIAL);
    }

    private static SettlementRegistry settlements() {
        var result = SettlementRegistry.create(Map.of(WORLD, BOUNDS, OTHER, BOUNDS), 2, new MemoryBudget(65536));
        return result.ok().toOptional().orElseThrow();
    }

    @Test
    void demographicSnapshotRetainsOnlyPairingFactsAcrossPlacementAndProfileInitialization() {
        for (var backend : MemoryBackend.values()) {
            var builder = new ComponentTypeRegistry.Builder();
            for (var schema : List.of(CitizenPopulation.SCHEMA, CitizenPosition.SCHEMA,
                    CitizenGenomeStorage.SCHEMA, CitizenLifeStorage.SCHEMA, CitizenLineageStorage.SCHEMA)) {
                assertTrue(builder.register(schema).isOk());
            }
            var catalog = builder.build(Revision.INITIAL);
            var budget = new MemoryBudget(65536);
            // Leave room for each intermediate archetype in the relocation sequence.
            try (var settlements = settlements();
                 var store = EcsStorage.open(budget, backend, 65536, 8, catalog).ok().toOptional().orElseThrow()) {
                assertTrue(settlements.found(SETTLEMENT, FOUNDER, WORLD, CENTER).isOk());
                var population = new CitizenPopulation(store, catalog);
                var positions = new CitizenPosition(store, catalog);
                var second = population.admit(settlements, SECOND, SETTLEMENT).ok().toOptional().orElseThrow();
                var first = population.admit(settlements, CITIZEN, SETTLEMENT).ok().toOptional().orElseThrow();
                var life = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0);
                assertTrue(new CitizenGenomeStorage(store, catalog).initialize(first, new CitizenGenetics.Genome(0)).isOk());
                assertTrue(new CitizenLifeStorage(store, catalog).initialize(first, life).isOk());
                assertTrue(new CitizenLineageStorage(store, catalog).initialize(first, new CitizenLineage.Founder()).isOk());
                var original = positions.demographicSnapshot().ok().toOptional().orElseThrow();
                assertEquals(List.of(CITIZEN, SECOND), original.stream().map(row -> row.identity().citizen()).toList());
                assertTrue(original.getFirst().hasGenome());
                assertEquals(life, original.getFirst().life().toOptional().orElseThrow());
                assertEquals(new CitizenLineage.Founder(), original.getFirst().lineage().toOptional().orElseThrow());
                assertFalse(original.getLast().hasGenome());
                assertTrue(original.getLast().life().isNone());
                assertTrue(original.getLast().lineage().isNone());
                assertThrows(UnsupportedOperationException.class, original::clear);
                assertTrue(positions.placeRest(settlements, first, WORLD, new CitizenPosition.Rest(CENTER, 512)).isOk());
                assertEquals(original, positions.demographicSnapshot().ok().toOptional().orElseThrow());
                assertTrue(new CitizenGenomeStorage(store, catalog).initialize(second, new CitizenGenetics.Genome(-1)).isOk());
                var changed = positions.demographicSnapshot().ok().toOptional().orElseThrow();
                assertTrue(changed.getLast().hasGenome());
                assertFalse(original.getLast().hasGenome());
                assertEquals(positions.snapshot().ok().toOptional().orElseThrow().stream()
                        .map(row -> new CitizenPosition.DemographicRow(row.identity(), row.genome().isSome(),
                                row.life(), row.lineage())).toList(), changed);
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void assignAndUpdateKeepIdentityAcrossArchetypeRelocation() {
        assertEquals(16, CitizenPosition.SCHEMA.rowBytes());
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog(CitizenPosition.SCHEMA);
            var budget = new MemoryBudget(2L * ARENA_BYTES);
            try (var settlements = settlements();
                    var empty = settlements();
                    var store = EcsStorage.open(budget, backend, ARENA_BYTES, 4, catalog).ok().toOptional().orElseThrow();
                    var foreign = EcsStorage.open(budget, backend, ARENA_BYTES, 4, catalog).ok().toOptional().orElseThrow()) {
                var home = settlements.found(SETTLEMENT, FOUNDER, WORLD, CENTER).ok().toOptional().orElseThrow();
                var population = new CitizenPopulation(store, catalog);
                var positions = new CitizenPosition(store, catalog);
                var first = population.admit(settlements, CITIZEN, SETTLEMENT).ok().toOptional().orElseThrow();
                var second = population.admit(settlements, SECOND, SETTLEMENT).ok().toOptional().orElseThrow();
                assertTrue(positions.position(first).isNone());
                assertEquals(Map.of(SETTLEMENT, new CitizenPosition.PlacementCounts(0, 2)),
                        positions.placementCounts().ok().toOptional().orElseThrow());
                assertTrue(positions.place(empty, first, WORLD, CENTER).isErrAnd(CitizenPosition.Admission.UNKNOWN_SETTLEMENT::equals));
                assertTrue(positions.place(settlements, first, OTHER, CENTER).isErrAnd(CitizenPosition.Admission.WRONG_DIMENSION::equals));
                assertTrue(positions.place(settlements, first, WORLD, new BlockPoint(80, 64, 0))
                        .isErrAnd(CitizenPosition.Admission.OUTSIDE_TERRITORY::equals));
                assertTrue(positions.position(first).isNone());
                var origin = new BlockPoint(0, 0, 0);
                assertEquals(origin, positions.place(settlements, first, WORLD, origin).ok().toOptional().orElseThrow());
                assertEquals(origin, positions.position(first).toOptional().orElseThrow());
                assertEquals(new CitizenPopulation.Identity(CITIZEN, SETTLEMENT), population.identity(first).toOptional().orElseThrow());
                assertTrue(positions.position(second).isNone());
                assertEquals(Map.of(SETTLEMENT, new CitizenPosition.PlacementCounts(1, 1)),
                        positions.placementCounts().ok().toOptional().orElseThrow());
                assertEquals(home.territory().min(), positions.place(settlements, first, WORLD, home.territory().min())
                        .ok().toOptional().orElseThrow());
                assertEquals(home.territory().min(), positions.position(first).toOptional().orElseThrow());
                assertTrue(positions.place(settlements, first, WORLD, new BlockPoint(-16, -65, -16))
                        .isErrAnd(CitizenPosition.Admission.OUTSIDE_TERRITORY::equals));
                assertEquals(home.territory().min(), positions.position(first).toOptional().orElseThrow());
                assertTrue(positions.place(settlements, second, WORLD, home.territory().max()).isOk());
                assertEquals(home.territory().max(), positions.position(second).toOptional().orElseThrow());
                assertEquals(2, population.snapshot().ok().toOptional().orElseThrow().size());
                assertEquals(Map.of(SETTLEMENT, new CitizenPosition.PlacementCounts(2, 0)),
                        positions.placementCounts().ok().toOptional().orElseThrow());
                assertTrue(positions.unplace(first).isOkAnd(Boolean.TRUE::equals));
                assertTrue(positions.position(first).isNone());
                assertTrue(positions.unplace(first).isOkAnd(Boolean.FALSE::equals));
                assertEquals(new CitizenPopulation.Identity(CITIZEN, SETTLEMENT),
                        population.identity(first).toOptional().orElseThrow());
                assertEquals(home.territory().max(), positions.position(second).toOptional().orElseThrow());
                assertTrue(positions.place(settlements, first, WORLD, CENTER).isOk());
                var nonCitizen = store.tryCreateLocal(new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of())), 1)
                        .ok().toOptional().orElseThrow();
                var blank = store.referenceLocal(nonCitizen).toOptional().orElseThrow();
                var outsider = new CitizenPopulation(foreign, catalog).admit(settlements, CITIZEN, SETTLEMENT)
                        .ok().toOptional().orElseThrow();
                assertTrue(store.destroyLocal(first.handle()));
                assertEquals(Map.of(SETTLEMENT, new CitizenPosition.PlacementCounts(1, 0)),
                        positions.placementCounts().ok().toOptional().orElseThrow());
                for (var reference : List.of(blank, outsider, first)) {
                    assertTrue(positions.position(reference).isNone());
                    assertTrue(positions.unplace(reference).isErrAnd(CitizenPosition.Admission.NOT_CITIZEN::equals));
                    assertTrue(positions.place(settlements, reference, WORLD, CENTER)
                            .isErrAnd(CitizenPosition.Admission.NOT_CITIZEN::equals));
                }
                assertEquals(home.territory().max(), positions.position(second).toOptional().orElseThrow());
                assertThrows(NullPointerException.class, () -> positions.position(null));
                assertThrows(NullPointerException.class, () -> positions.unplace(null));
                assertThrows(NullPointerException.class, () -> positions.place(null, second, WORLD, CENTER));
                assertThrows(NullPointerException.class, () -> positions.place(settlements, second, null, CENTER));
                assertThrows(NullPointerException.class, () -> positions.place(settlements, second, WORLD, null));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void allocationRefusalRetainsUnpositionedCitizen() {
        var catalog = catalog(CitizenPosition.SCHEMA);
        // Capacity one: registry and location columns use 32 aligned bytes,
        // identity chunk uses 40. An 80-byte arena cannot add a positioned chunk.
        int arenaBytes = 80;
        var budget = new MemoryBudget(arenaBytes);
        try (var settlements = settlements();
                var store = EcsStorage.open(budget, MemoryBackend.HEAP, arenaBytes, 1, catalog)
                        .ok().toOptional().orElseThrow()) {
            assertTrue(settlements.found(SETTLEMENT, FOUNDER, WORLD, CENTER).isOk());
            var population = new CitizenPopulation(store, catalog);
            var reference = population.admit(settlements, CITIZEN, SETTLEMENT).ok().toOptional().orElseThrow();
            var positions = new CitizenPosition(store, catalog);
            assertTrue(positions.place(settlements, reference, WORLD, CENTER)
                    .isErrAnd(error -> error instanceof CitizenPosition.AllocationRejected));
            assertTrue(positions.position(reference).isNone());
            assertEquals(new CitizenPopulation.Identity(CITIZEN, SETTLEMENT), population.identity(reference).toOptional().orElseThrow());
            assertEquals(1, store.size());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void reverseMigrationRefusalRetainsPositionAndIdentity() {
        var catalog = catalog(CitizenPosition.SCHEMA);
        // Construct a positioned row directly so there is no cached identity-only chunk.
        // The aligned one-slot registry/location prefix is 32 bytes; the combined
        // layout fits, but there is no room for another 40-byte identity-only row.
        var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog,
                List.of(CitizenPopulation.SCHEMA.id(), CitizenPosition.SCHEMA.id())));
        int arenaBytes = Math.toIntExact(layout.endOffset(32, 1));
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(arenaBytes);
            try (var settlements = settlements();
                    var store = EcsStorage.open(budget, backend, arenaBytes, 1, catalog)
                            .ok().toOptional().orElseThrow()) {
                assertTrue(settlements.found(SETTLEMENT, FOUNDER, WORLD, CENTER).isOk());
                long handle = store.tryCreateLocal(layout, 1).ok().toOptional().orElseThrow();
                int identity = catalog.find(CitizenPopulation.SCHEMA.id()).toOptional().orElseThrow().ordinal();
                store.setLong(handle, identity, 0, CITIZEN.getMostSignificantBits());
                store.setLong(handle, identity, 1, CITIZEN.getLeastSignificantBits());
                store.setLong(handle, identity, 2, SETTLEMENT.getMostSignificantBits());
                store.setLong(handle, identity, 3, SETTLEMENT.getLeastSignificantBits());
                var reference = store.referenceLocal(handle).toOptional().orElseThrow();
                var positions = new CitizenPosition(store, catalog);
                var population = new CitizenPopulation(store, catalog);
                assertTrue(positions.place(settlements, reference, WORLD, CENTER).isOk());
                var before = positions.snapshot().ok().toOptional().orElseThrow();
                assertTrue(positions.unplace(reference)
                        .isErrAnd(error -> error instanceof CitizenPosition.AllocationRejected));
                assertEquals(before, positions.snapshot().ok().toOptional().orElseThrow());
                assertEquals(CENTER, positions.position(reference).toOptional().orElseThrow());
                assertEquals(reference, population.referenceFor(CITIZEN).toOptional().orElseThrow());
                assertEquals(new CitizenPopulation.Identity(CITIZEN, SETTLEMENT),
                        population.identity(reference).toOptional().orElseThrow());
                assertEquals(1, store.size());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void requiresRegisteredCompatibleSchemaAndLocalCatalog() {
        var catalog = catalog(CitizenPosition.SCHEMA);
        var budget = new MemoryBudget(ARENA_BYTES);
        try (var store = EcsStorage.open(budget, MemoryBackend.HEAP, ARENA_BYTES, 1, catalog)
                .ok().toOptional().orElseThrow()) {
            var missing = new ComponentTypeRegistry.Builder();
            assertTrue(missing.register(CitizenPopulation.SCHEMA).isOk());
            assertThrows(IllegalArgumentException.class, () -> new CitizenPosition(store, missing.build(Revision.INITIAL)));
            var incompatible = catalog(new ComponentSchema(CitizenPosition.SCHEMA.id(), 1, CitizenPosition.SCHEMA.fields()));
            assertThrows(IllegalArgumentException.class, () -> new CitizenPosition(store, incompatible));
            assertThrows(IllegalArgumentException.class, () -> new CitizenPosition(store, catalog(CitizenPosition.SCHEMA)));
            assertThrows(NullPointerException.class, () -> new CitizenPosition(null, catalog));
            assertThrows(NullPointerException.class, () -> new CitizenPosition(store, null));
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void collisionQueriesReadOnlyActualCellsAndRespectIdentityAndSettlement() {
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog(CitizenPosition.SCHEMA);
            var budget = new MemoryBudget(ARENA_BYTES);
            UUID otherSettlement = new UUID(7, 12);
            var east = new BlockPoint(1, 64, 0);
            try (var settlements = settlements();
                 var store = EcsStorage.open(budget, backend, ARENA_BYTES, 4, catalog).ok().toOptional().orElseThrow()) {
                assertTrue(settlements.found(SETTLEMENT, FOUNDER, WORLD, CENTER).isOk());
                assertTrue(settlements.found(otherSettlement, SECOND, OTHER, CENTER).isOk());
                var population = new CitizenPopulation(store, catalog);
                var positions = new CitizenPosition(store, catalog);
                var first = population.admit(settlements, CITIZEN, SETTLEMENT).ok().toOptional().orElseThrow();
                var second = population.admit(settlements, SECOND, SETTLEMENT).ok().toOptional().orElseThrow();
                var other = population.admit(settlements, FOUNDER, otherSettlement).ok().toOptional().orElseThrow();
                assertFalse(positions.occupiedByOther(SETTLEMENT, CENTER, CITIZEN));
                assertTrue(positions.placeRest(settlements, first, WORLD, new CitizenPosition.Rest(CENTER, 512)).isOk());
                assertTrue(positions.place(settlements, other, OTHER, CENTER).isOk());
                assertFalse(positions.occupiedByOther(SETTLEMENT, CENTER, CITIZEN));
                assertTrue(positions.occupiedByOther(SETTLEMENT, CENTER, SECOND));
                assertFalse(positions.occupiedByOther(SETTLEMENT, east, SECOND));
                assertFalse(positions.occupiedByOther(SETTLEMENT, new BlockPoint(0, 65, 0), SECOND));
                assertFalse(positions.occupiedByOther(SETTLEMENT, new BlockPoint(0, 64, 1), SECOND));
                assertTrue(positions.place(settlements, second, WORLD, CENTER).isOk());
                assertTrue(positions.occupiedByOther(SETTLEMENT, CENTER, CITIZEN));
                assertTrue(positions.unplace(first).isOk());
                assertFalse(positions.occupiedByOther(SETTLEMENT, CENTER, SECOND));
                assertTrue(positions.occupiedByOther(otherSettlement, CENTER, SECOND));
                var locations = positions.locations().ok().toOptional().orElseThrow();
                assertEquals(List.of(FOUNDER, CITIZEN, SECOND), locations.stream()
                        .map(location -> location.identity().citizen()).toList());
                assertTrue(locations.get(1).position().isNone());
                assertEquals(CENTER, locations.get(2).position().toOptional().orElseThrow());
                assertThrows(UnsupportedOperationException.class, locations::clear);
                var demographic = positions.demographicSnapshot().ok().toOptional().orElseThrow();
                assertEquals(List.of(FOUNDER, CITIZEN, SECOND), demographic.stream()
                        .map(row -> row.identity().citizen()).toList());
                assertTrue(demographic.stream().allMatch(row -> !row.hasGenome()
                        && row.life().isNone() && row.lineage().isNone()));
                var localLocations = positions.locations(SETTLEMENT).ok().toOptional().orElseThrow();
                assertEquals(List.of(CITIZEN, SECOND), localLocations.stream()
                        .map(location -> location.identity().citizen()).toList());
                assertTrue(localLocations.getFirst().position().isNone());
                assertEquals(CENTER, localLocations.getLast().position().toOptional().orElseThrow());
                assertEquals(List.of(FOUNDER), positions.locations(otherSettlement).ok().toOptional().orElseThrow()
                        .stream().map(location -> location.identity().citizen()).toList());
                assertTrue(positions.locations(new UUID(99, 99)).ok().toOptional().orElseThrow().isEmpty());
                assertThrows(UnsupportedOperationException.class, localLocations::clear);
                assertThrows(NullPointerException.class, () -> positions.locations(null));
                var local = positions.positionedSnapshot(SETTLEMENT).ok().toOptional().orElseThrow();
                assertEquals(List.of(SECOND), local.stream().map(state -> state.identity().citizen()).toList());
                assertEquals(CENTER, local.getFirst().position().toOptional().orElseThrow());
                assertEquals(List.of(FOUNDER), positions.positionedSnapshot(otherSettlement).ok().toOptional().orElseThrow()
                        .stream().map(state -> state.identity().citizen()).toList());
                var family = positions.familySnapshot(SETTLEMENT).ok().toOptional().orElseThrow();
                assertEquals(List.of(CITIZEN, SECOND), family.stream().map(state -> state.identity().citizen()).toList());
                assertTrue(family.stream().allMatch(state -> state.position().isNone() && state.genome().isNone()
                        && state.life().isNone() && state.lineage().isNone()));
                assertTrue(positions.familySnapshot(new UUID(99, 99)).ok().toOptional().orElseThrow().isEmpty());
                assertThrows(UnsupportedOperationException.class, local::clear);
                assertThrows(NullPointerException.class, () -> positions.positionedSnapshot(null));
                assertThrows(NullPointerException.class, () -> positions.familySnapshot(null));
                assertTrue(positions.place(settlements, second, WORLD, east).isOk());
                assertEquals(CENTER, local.getFirst().position().toOptional().orElseThrow());
                assertEquals(east, positions.positionedSnapshot(SETTLEMENT).ok().toOptional().orElseThrow()
                        .getFirst().position().toOptional().orElseThrow());
                assertFalse(positions.occupiedByOther(SETTLEMENT, CENTER, CITIZEN));
                assertTrue(positions.occupiedByOther(SETTLEMENT, east, CITIZEN));
                assertEquals(CENTER, locations.get(2).position().toOptional().orElseThrow());
                assertEquals(CENTER, localLocations.getLast().position().toOptional().orElseThrow());
                assertEquals(east, positions.locations(SETTLEMENT).ok().toOptional().orElseThrow()
                        .getLast().position().toOptional().orElseThrow());
                assertThrows(NullPointerException.class, () -> positions.occupiedByOther(SETTLEMENT, null, CITIZEN));
                assertThrows(NullPointerException.class, () -> positions.occupiedByOther(null, CENTER, CITIZEN));
                assertThrows(NullPointerException.class, () -> positions.occupiedByOther(SETTLEMENT, CENTER, null));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void positionedSnapshotSortsResidentsAndPreservesOptionalEducationEvidence() {
        for (var backend : MemoryBackend.values()) {
            var builder = new ComponentTypeRegistry.Builder();
            for (var schema : List.of(CitizenPopulation.SCHEMA, CitizenPosition.SCHEMA,
                    CitizenLifeStorage.SCHEMA, CitizenEducationStorage.SCHEMA)) {
                assertTrue(builder.register(schema).isOk());
            }
            var catalog = builder.build(Revision.INITIAL);
            var budget = new MemoryBudget(65536);
            try (var settlements = settlements();
                 var store = EcsStorage.open(budget, backend, 65536, 8, catalog).ok().toOptional().orElseThrow()) {
                assertTrue(settlements.found(SETTLEMENT, FOUNDER, WORLD, CENTER).isOk());
                var population = new CitizenPopulation(store, catalog);
                var positions = new CitizenPosition(store, catalog);
                var second = population.admit(settlements, SECOND, SETTLEMENT).ok().toOptional().orElseThrow();
                var first = population.admit(settlements, CITIZEN, SETTLEMENT).ok().toOptional().orElseThrow();
                var evidence = CitizenEducation.EMPTY.recordLesson(CitizenSkills.Trade.BUILDER, 5);
                assertTrue(new CitizenEducationStorage(store, catalog).initialize(first, evidence).isOk());
                assertTrue(positions.place(settlements, second, WORLD, new BlockPoint(1, 64, 0)).isOk());
                var waiting = positions.positionedSnapshot(SETTLEMENT).ok().toOptional().orElseThrow();
                assertEquals(List.of(SECOND), waiting.stream().map(row -> row.identity().citizen()).toList());
                assertTrue(waiting.getFirst().education().isNone());
                assertTrue(positions.place(settlements, first, WORLD, CENTER).isOk());
                var placed = positions.positionedSnapshot(SETTLEMENT).ok().toOptional().orElseThrow();
                assertEquals(List.of(CITIZEN, SECOND), placed.stream().map(row -> row.identity().citizen()).toList());
                assertEquals(evidence, placed.getFirst().education().toOptional().orElseThrow());
                assertTrue(placed.getLast().education().isNone());
                assertEquals(List.of(), positions.positionedSnapshot(new UUID(99, 99)).ok().toOptional().orElseThrow());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
