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

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenDemographicStorageTest {
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final UUID HOME = new UUID(7, 11), OWNER = new UUID(13, 17), FIRST = new UUID(19, 23),
            SECOND = new UUID(29, 31), MOTHER = new UUID(37, 41), FATHER = new UUID(43, 47);
    private static final int ARENA_BYTES = 65536;
    private static final CitizenLifeProfile FEMALE = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0);
    private static final CitizenLifeProfile MALE = new CitizenLifeProfile(CitizenLifeProfile.Sex.MALE, -100);
    private static final CitizenGenetics.Genome GENOME = new CitizenGenetics.Genome(-1L);
    private static final CitizenLineage FOUNDER = new CitizenLineage.Founder();
    private static final CitizenLineage PARENTS = new CitizenLineage.Parents(MOTHER, FATHER);

    static ComponentTypeRegistry catalog(ComponentSchema... additional) {
        var builder = new ComponentTypeRegistry.Builder();
        assertTrue(builder.register(CitizenPopulation.SCHEMA).isOk());
        for (var schema : additional) assertTrue(builder.register(schema).isOk());
        return builder.build(Revision.INITIAL);
    }

    static ComponentTypeRegistry completeCatalog() {
        return catalog(CitizenPosition.SCHEMA, CitizenGenomeStorage.SCHEMA, CitizenLifeStorage.SCHEMA, CitizenLineageStorage.SCHEMA);
    }

    static SettlementRegistry settlements() {
        var result = SettlementRegistry.create(Map.of(WORLD,
                new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))), 1,
                new MemoryBudget(65536)).ok().toOptional().orElseThrow();
        assertTrue(result.found(HOME, OWNER, WORLD, new BlockPoint(0, 64, 0)).isOk());
        return result;
    }

    @Test
    void writeOnceComponentsAndDetachedSnapshotsAcrossBothBackends() {
        for (var backend : MemoryBackend.values()) {
            var catalog = completeCatalog();
            var budget = new MemoryBudget(2L * ARENA_BYTES);
            try (var settlements = settlements();
                    var store = EcsStorage.open(budget, backend, ARENA_BYTES, 32, catalog).ok().toOptional().orElseThrow();
                    var foreign = EcsStorage.open(budget, backend, ARENA_BYTES, 32, catalog).ok().toOptional().orElseThrow()) {
                var population = new CitizenPopulation(store, catalog);
                var positions = new CitizenPosition(store, catalog);
                var genomes = new CitizenGenomeStorage(store, catalog);
                var lives = new CitizenLifeStorage(store, catalog);
                var lineages = new CitizenLineageStorage(store, catalog);
                var first = population.admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                var second = population.admit(settlements, SECOND, HOME).ok().toOptional().orElseThrow();
                var firstIdentity = new CitizenPopulation.Identity(FIRST, HOME);
                var secondIdentity = new CitizenPopulation.Identity(SECOND, HOME);
                assertTrue(lives.profile(first).isNone());
                assertTrue(lineages.lineage(first).isNone());
                assertEquals(List.of(new CitizenPosition.State(firstIdentity, none()), new CitizenPosition.State(secondIdentity, none())),
                        positions.snapshot().ok().toOptional().orElseThrow());
                assertEquals(FEMALE, lives.initialize(first, FEMALE).ok().toOptional().orElseThrow());
                assertEquals(FEMALE, lives.initialize(first, FEMALE).ok().toOptional().orElseThrow());
                assertTrue(lives.initialize(first, MALE).isErrAnd(CitizenLifeStorage.Admission.CONFLICT::equals));
                assertEquals(FEMALE, lives.profile(first).toOptional().orElseThrow());
                assertEquals(MALE, lives.initialize(second, MALE).ok().toOptional().orElseThrow());
                assertEquals(MALE, lives.profile(second).toOptional().orElseThrow());
                assertTrue(lineages.initialize(first, new CitizenLineage.Parents(FIRST, FATHER))
                        .isErrAnd(CitizenLineageStorage.Admission.SELF_PARENT::equals));
                assertTrue(lineages.initialize(first, new CitizenLineage.Parents(MOTHER, FIRST))
                        .isErrAnd(CitizenLineageStorage.Admission.SELF_PARENT::equals));
                assertEquals(FOUNDER, lineages.initialize(first, FOUNDER).ok().toOptional().orElseThrow());
                assertEquals(FOUNDER, lineages.initialize(first, FOUNDER).ok().toOptional().orElseThrow());
                assertTrue(lineages.initialize(first, PARENTS).isErrAnd(CitizenLineageStorage.Admission.CONFLICT::equals));
                assertEquals(PARENTS, lineages.initialize(second, PARENTS).ok().toOptional().orElseThrow());
                assertEquals(PARENTS, lineages.initialize(second, PARENTS).ok().toOptional().orElseThrow());
                assertEquals(PARENTS, lineages.lineage(second).toOptional().orElseThrow());
                assertEquals(FOUNDER, lineages.lineage(first).toOptional().orElseThrow());
                assertEquals(GENOME, genomes.initialize(first, GENOME).ok().toOptional().orElseThrow());
                var point = new BlockPoint(1, 64, 0);
                assertTrue(positions.place(settlements, first, WORLD, point).isOk());
                var detached = positions.snapshot().ok().toOptional().orElseThrow();
                assertEquals(List.of(new CitizenPosition.State(firstIdentity, some(point), some(GENOME), some(FEMALE), some(FOUNDER)),
                        new CitizenPosition.State(secondIdentity, none(), none(), some(MALE), some(PARENTS))), detached);
                assertThrows(UnsupportedOperationException.class, detached::clear);
                var blankHandle = store.tryCreateLocal(new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of())), 1)
                        .ok().toOptional().orElseThrow();
                var blank = store.referenceLocal(blankHandle).toOptional().orElseThrow();
                var outsider = new CitizenPopulation(foreign, catalog).admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                assertTrue(store.destroyLocal(first.handle()));
                for (var reference : List.of(blank, outsider, first)) {
                    assertTrue(lives.profile(reference).isNone());
                    assertTrue(lineages.lineage(reference).isNone());
                    assertTrue(lives.initialize(reference, FEMALE).isErrAnd(CitizenLifeStorage.Admission.NOT_CITIZEN::equals));
                    assertTrue(lineages.initialize(reference, FOUNDER).isErrAnd(CitizenLineageStorage.Admission.NOT_CITIZEN::equals));
                }
                assertEquals(2, detached.size());
                assertEquals(PARENTS, lineages.lineage(second).toOptional().orElseThrow());
                assertThrows(NullPointerException.class, () -> lives.initialize(second, null));
                assertThrows(NullPointerException.class, () -> lineages.initialize(second, null));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void allocationRefusalLeavesIdentityAndAbsentComponents() {
        for (var backend : MemoryBackend.values()) {
            int bytes = 80;
            var catalog = completeCatalog();
            var budget = new MemoryBudget(bytes);
            try (var settlements = settlements();
                    var store = EcsStorage.open(budget, backend, bytes, 1, catalog).ok().toOptional().orElseThrow()) {
                var population = new CitizenPopulation(store, catalog);
                var reference = population.admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                var lives = new CitizenLifeStorage(store, catalog);
                var lineages = new CitizenLineageStorage(store, catalog);
                assertInstanceOf(CitizenLifeStorage.AllocationRejected.class,
                        lives.initialize(reference, FEMALE).err().toOptional().orElseThrow());
                assertInstanceOf(CitizenLineageStorage.AllocationRejected.class,
                        lineages.initialize(reference, PARENTS).err().toOptional().orElseThrow());
                assertTrue(lives.profile(reference).isNone());
                assertTrue(lineages.lineage(reference).isNone());
                assertEquals(new CitizenPopulation.Identity(FIRST, HOME), population.identity(reference).toOptional().orElseThrow());
                assertEquals(1, store.size());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void schemaMismatchIsRejectedEvenForOptionalSnapshotFields() {
        var full = completeCatalog();
        var budget = new MemoryBudget(ARENA_BYTES);
        try (var store = EcsStorage.open(budget, MemoryBackend.HEAP, ARENA_BYTES, 1, full).ok().toOptional().orElseThrow()) {
            var missing = catalog(CitizenPosition.SCHEMA);
            assertThrows(IllegalArgumentException.class, () -> new CitizenLifeStorage(store, missing));
            assertThrows(IllegalArgumentException.class, () -> new CitizenLineageStorage(store, missing));
            var invalidLife = catalog(CitizenPosition.SCHEMA, incompatible(CitizenLifeStorage.SCHEMA));
            var invalidLineage = catalog(CitizenPosition.SCHEMA, incompatible(CitizenLineageStorage.SCHEMA));
            var invalidGenome = catalog(CitizenPosition.SCHEMA, incompatible(CitizenGenomeStorage.SCHEMA));
            assertThrows(IllegalArgumentException.class, () -> new CitizenLifeStorage(store, invalidLife));
            assertThrows(IllegalArgumentException.class, () -> new CitizenLineageStorage(store, invalidLineage));
            for (var invalid : List.of(invalidLife, invalidLineage, invalidGenome)) {
                // Use the same catalog as the store. A foreign catalog is rejected by
                // the prepared query before the optional schema validator is reached.
                var invalidBudget = new MemoryBudget(ARENA_BYTES);
                try (var invalidStore = EcsStorage.open(invalidBudget, MemoryBackend.HEAP, ARENA_BYTES, 1, invalid)
                        .ok().toOptional().orElseThrow()) {
                    var failure = assertThrows(IllegalArgumentException.class, () -> new CitizenPosition(invalidStore, invalid));
                    assertTrue(failure.getMessage().startsWith("Incompatible optional citizen schema:"));
                }
                assertEquals(0, invalidBudget.reservedBytes());
            }
            assertThrows(NullPointerException.class, () -> new CitizenLifeStorage(null, full));
            assertThrows(NullPointerException.class, () -> new CitizenLifeStorage(store, null));
            assertThrows(NullPointerException.class, () -> new CitizenLineageStorage(null, full));
            assertThrows(NullPointerException.class, () -> new CitizenLineageStorage(store, null));
        }
        assertEquals(0, budget.reservedBytes());
    }

    private static ComponentSchema incompatible(ComponentSchema schema) {
        return new ComponentSchema(schema.id(), 2, schema.fields());
    }
}
