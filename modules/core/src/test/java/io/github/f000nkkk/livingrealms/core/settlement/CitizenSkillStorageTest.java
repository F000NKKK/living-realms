package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentSchema;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenSkillStorageTest {
    private static final UUID HOME = new UUID(7, 11);
    private static final UUID FIRST = new UUID(19, 23);
    private static final UUID SECOND = new UUID(29, 31);
    private static final CitizenSkills.Trade TRADE = CitizenSkills.Trade.BUILDER;

    @Test
    void onlyAdultsGainIndependentSkillsAndRetainThemAtRetirement() {
        assertEquals(8, CitizenSkillStorage.SCHEMA.rowBytes());
        for (var backend : MemoryBackend.values()) {
            var catalog = CitizenDemographicStorageTest.catalog(CitizenLifeStorage.SCHEMA, CitizenSkillStorage.SCHEMA);
            var budget = new MemoryBudget(131072);
            try (var settlements = CitizenDemographicStorageTest.settlements();
                 var store = EcsStorage.open(budget, backend, 65536, 8, catalog).ok().toOptional().orElseThrow();
                 var foreign = EcsStorage.open(budget, backend, 65536, 8, catalog).ok().toOptional().orElseThrow()) {
                var population = new CitizenPopulation(store, catalog);
                var lives = new CitizenLifeStorage(store, catalog);
                var skills = new CitizenSkillStorage(store, catalog);
                var first = population.admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                var second = population.admit(settlements, SECOND, HOME).ok().toOptional().orElseThrow();
                var outsider = new CitizenPopulation(foreign, catalog).admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                assertTrue(skills.profile(first).isNone());
                assertTrue(skills.award(first, TRADE, 100, 0).isErrAnd(CitizenSkillStorage.Admission.NOT_ADULT::equals));
                assertTrue(lives.initialize(first, new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0)).isOk());
                int adult = CitizenLifeProfile.ADULT_AGE_DAYS;
                int elder = CitizenLifeProfile.ELDER_AGE_DAYS;
                assertTrue(skills.award(first, TRADE, 100, adult - 1).isErrAnd(CitizenSkillStorage.Admission.NOT_ADULT::equals));
                assertTrue(skills.profile(first).isNone());
                var learned = CitizenSkills.EMPTY.gain(TRADE, 100);
                assertEquals(learned, skills.award(first, TRADE, 100, adult).ok().toOptional().orElseThrow());
                assertEquals(learned, skills.initialize(first, learned).ok().toOptional().orElseThrow());
                assertTrue(skills.initialize(first, CitizenSkills.EMPTY).isErrAnd(CitizenSkillStorage.Admission.CONFLICT::equals));
                var updated = learned.gain(CitizenSkills.Trade.MINER, 80);
                assertEquals(updated, skills.award(first, CitizenSkills.Trade.MINER, 80, elder - 1).ok().toOptional().orElseThrow());
                assertTrue(skills.award(first, TRADE, 100, elder).isErrAnd(CitizenSkillStorage.Admission.NOT_ADULT::equals));
                assertEquals(updated, skills.profile(first).toOptional().orElseThrow());
                assertTrue(skills.profile(second).isNone());
                assertEquals(CitizenSkills.EMPTY, skills.initialize(second, CitizenSkills.EMPTY).ok().toOptional().orElseThrow());
                assertTrue(skills.profile(second).isSome());
                assertThrows(IllegalArgumentException.class, () -> skills.award(first, TRADE, 0, adult));
                assertThrows(IllegalArgumentException.class, () -> skills.award(first, TRADE, 1, -1));
                assertThrows(NullPointerException.class, () -> skills.award(first, null, 1, adult));
                assertThrows(NullPointerException.class, () -> skills.initialize(first, null));
                assertTrue(store.destroyLocal(first.handle()));
                for (var ref : java.util.List.of(first, outsider)) {
                    assertTrue(skills.profile(ref).isNone());
                    assertTrue(skills.initialize(ref, learned).isErrAnd(CitizenSkillStorage.Admission.NOT_CITIZEN::equals));
                    assertTrue(skills.award(ref, TRADE, 1, adult).isErrAnd(CitizenSkillStorage.Admission.NOT_CITIZEN::equals));
                }
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void allocationRefusalPreservesResidentAndSchemaIsValidated() {
        for (var backend : MemoryBackend.values()) {
            var catalog = CitizenDemographicStorageTest.catalog(CitizenLifeStorage.SCHEMA, CitizenSkillStorage.SCHEMA);
            var budget = new MemoryBudget(80);
            try (var settlements = CitizenDemographicStorageTest.settlements();
                 var store = EcsStorage.open(budget, backend, 80, 1, catalog).ok().toOptional().orElseThrow()) {
                var population = new CitizenPopulation(store, catalog);
                var ref = population.admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                var skills = new CitizenSkillStorage(store, catalog);
                assertInstanceOf(CitizenSkillStorage.AllocationRejected.class,
                        skills.initialize(ref, CitizenSkills.EMPTY).err().toOptional().orElseThrow());
                assertTrue(skills.profile(ref).isNone());
                assertTrue(population.identity(ref).isSome());
                assertEquals(1, store.size());
                var missing = CitizenDemographicStorageTest.catalog(CitizenLifeStorage.SCHEMA);
                assertThrows(IllegalArgumentException.class, () -> new CitizenSkillStorage(store, missing));
                var invalid = CitizenDemographicStorageTest.catalog(CitizenLifeStorage.SCHEMA,
                        new ComponentSchema(CitizenSkillStorage.SCHEMA.id(), 2, CitizenSkillStorage.SCHEMA.fields()));
                assertThrows(IllegalArgumentException.class, () -> new CitizenSkillStorage(store, invalid));
                assertThrows(NullPointerException.class, () -> new CitizenSkillStorage(null, catalog));
                assertThrows(NullPointerException.class, () -> new CitizenSkillStorage(store, null));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
