package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.ecs.EcsStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenEducationTest {
    private static final CitizenSkills.Trade BUILDER = CitizenSkills.Trade.BUILDER;
    private static final CitizenSkills.Trade FARMER = CitizenSkills.Trade.FARMER;
    private static final UUID HOME = new UUID(7, 11);
    private static final UUID FIRST = new UUID(19, 23);
    private static final UUID SECOND = new UUID(29, 31);

    @Test
    void educationEvidenceHasIndependentBoundedFieldsAndStableSubjects() {
        var evidence = CitizenEducation.EMPTY;
        assertTrue(evidence.strongestSubject().isNone());
        for (var trade : CitizenSkills.Trade.values()) {
            for (int i = 0; i < 10; i++) evidence = evidence.recordLesson(trade, 10);
            assertEquals(100, evidence.taughtExperience(trade));
            assertEquals(10, evidence.completedLessons(trade));
            assertTrue(evidence.certified(trade));
        }
        assertEquals(BUILDER, evidence.strongestSubject().toOptional().orElseThrow());
        assertEquals(evidence, new CitizenEducation(evidence.packed()));
        var full = evidence;
        assertThrows(IllegalArgumentException.class, () -> full.recordLesson(BUILDER, 1));
        assertThrows(IllegalArgumentException.class, () -> CitizenEducation.EMPTY.recordLesson(FARMER, 0));
        assertThrows(IllegalArgumentException.class, () -> CitizenEducation.EMPTY.recordLesson(FARMER, 11));
        assertThrows(IllegalArgumentException.class, () -> new CitizenEducation(1L << 60));
        assertThrows(IllegalArgumentException.class, () -> new CitizenEducation(1));
        assertThrows(IllegalArgumentException.class, () -> new CitizenEducation(128));
        assertThrows(IllegalArgumentException.class, () -> new CitizenEducation(128 + 11));
        assertThrows(IllegalArgumentException.class, () -> new CitizenEducation(101 | (11L << 7)));
        var partial = CitizenEducation.EMPTY.recordLesson(FARMER, 8).recordLesson(BUILDER, 5);
        assertEquals(FARMER, partial.strongestSubject().toOptional().orElseThrow());
        assertFalse(partial.certified(FARMER));
        assertEquals(0, partial.taughtExperience(CitizenSkills.Trade.MINER));
        var life = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0);
        assertFalse(partial.graduationAge(life, CitizenLifeProfile.ADULT_AGE_DAYS - 1));
        assertTrue(partial.graduationAge(life, CitizenLifeProfile.ADULT_AGE_DAYS));
        assertFalse(partial.certified(FARMER));
    }

    @Test
    void graduationDistinguishesReadinessAndIncompleteEducation() {
        var life = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0);
        long adult = CitizenLifeProfile.ADULT_AGE_DAYS;
        var partial = CitizenEducation.EMPTY.recordLesson(BUILDER, 5);
        var full = CitizenEducation.EMPTY;
        for (int i = 0; i < 10; i++) full = full.recordLesson(BUILDER, 10);
        assertEquals(CitizenEducation.Qualification.NONE, full.qualification(FARMER, life, adult));
        assertEquals(CitizenEducation.Qualification.STUDYING, partial.qualification(BUILDER, life, adult - 1));
        assertEquals(CitizenEducation.Qualification.INCOMPLETE, partial.qualification(BUILDER, life, adult));
        assertEquals(CitizenEducation.Qualification.READY, full.qualification(BUILDER, life, adult - 1));
        assertEquals(CitizenEducation.Qualification.CERTIFIED, full.qualification(BUILDER, life, adult));
        assertEquals(CitizenEducation.Qualification.CERTIFIED,
                full.qualification(BUILDER, life, CitizenLifeProfile.ELDER_AGE_DAYS));
        assertEquals(CitizenEducation.Qualification.NONE, CitizenEducation.EMPTY.qualification(BUILDER, life, adult));
        var evidence = full;
        assertThrows(IllegalArgumentException.class, () -> evidence.qualification(BUILDER, life, -1));
    }

    @Test
    void jointLessonRefusesMemoryPressureWithoutPublishingEitherComponent() {
        for (var backend : MemoryBackend.values()) {
            var catalog = CitizenDemographicStorageTest.catalog(CitizenLifeStorage.SCHEMA,
                    CitizenSkillStorage.SCHEMA, CitizenEducationStorage.SCHEMA);
            var budget = new MemoryBudget(65536);
            try (var settlements = CitizenDemographicStorageTest.settlements();
                 var store = EcsStorage.openReclaimable(budget, backend, 4096, 8, catalog, 65536)
                         .ok().toOptional().orElseThrow()) {
                var population = new CitizenPopulation(store, catalog);
                var lives = new CitizenLifeStorage(store, catalog);
                var education = new CitizenEducationStorage(store, catalog);
                var skills = new CitizenSkillStorage(store, catalog);
                var ref = population.admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                assertTrue(lives.initialize(ref, new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0)).isOk());
                int day = CitizenLifeProfile.ADOLESCENT_AGE_DAYS;
                var mentorLife = new CitizenLifeProfile(CitizenLifeProfile.Sex.MALE, -CitizenLifeProfile.ADULT_AGE_DAYS);
                var mentorSkills = CitizenSkills.EMPTY.gain(BUILDER, 500);
                var held = budget.reserve(budget.availableBytes()).ok().toOptional().orElseThrow();
                try {
                    assertTrue(skills.learnWithEducation(ref, BUILDER, mentorLife, mentorSkills, day).isErr());
                    assertTrue(skills.profile(ref).isNone());
                    assertTrue(education.profile(ref).isNone());
                    assertTrue(population.identity(ref).isSome());
                } finally {
                    held.close();
                }
                assertEquals(CitizenSkills.EMPTY.gain(BUILDER, 5),
                        skills.learnWithEducation(ref, BUILDER, mentorLife, mentorSkills, day).ok().toOptional().orElseThrow());
                assertEquals(CitizenEducation.EMPTY.recordLesson(BUILDER, 5), education.profile(ref).toOptional().orElseThrow());
                assertEquals(CitizenSkills.EMPTY.gain(BUILDER, 10),
                        skills.learnWithEducation(ref, BUILDER, mentorLife, mentorSkills, day).ok().toOptional().orElseThrow());
                assertEquals(2, education.profile(ref).toOptional().orElseThrow().completedLessons(BUILDER));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void storageIsLazyAgeGatedAndIndependentOfWorkExperience() {
        assertEquals(8, CitizenEducationStorage.SCHEMA.rowBytes());
        for (var backend : MemoryBackend.values()) {
            var catalog = CitizenDemographicStorageTest.catalog(CitizenLifeStorage.SCHEMA,
                    CitizenSkillStorage.SCHEMA, CitizenEducationStorage.SCHEMA);
            var budget = new MemoryBudget(131072);
            try (var settlements = CitizenDemographicStorageTest.settlements();
                 var store = EcsStorage.open(budget, backend, 65536, 8, catalog).ok().toOptional().orElseThrow();
                 var foreign = EcsStorage.open(budget, backend, 65536, 8, catalog).ok().toOptional().orElseThrow()) {
                var population = new CitizenPopulation(store, catalog);
                var lives = new CitizenLifeStorage(store, catalog);
                var education = new CitizenEducationStorage(store, catalog);
                var skills = new CitizenSkillStorage(store, catalog);
                var ref = population.admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                var other = population.admit(settlements, SECOND, HOME).ok().toOptional().orElseThrow();
                var outsider = new CitizenPopulation(foreign, catalog).admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                int adolescent = CitizenLifeProfile.ADOLESCENT_AGE_DAYS;
                int adult = CitizenLifeProfile.ADULT_AGE_DAYS;
                assertTrue(education.profile(ref).isNone());
                assertTrue(education.recordLesson(ref, BUILDER, 5, adolescent).isErr());
                assertTrue(lives.initialize(ref, new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0)).isOk());
                assertTrue(education.recordLesson(ref, BUILDER, 5, adolescent - 1).isErr());
                var evidence = CitizenEducation.EMPTY.recordLesson(BUILDER, 5);
                assertEquals(evidence, education.recordLesson(ref, BUILDER, 5, adolescent).ok().toOptional().orElseThrow());
                assertEquals(evidence, education.initialize(ref, evidence).ok().toOptional().orElseThrow());
                assertTrue(education.initialize(ref, CitizenEducation.EMPTY).isErr());
                assertTrue(education.recordLesson(ref, BUILDER, 5, adult).isErr());
                assertTrue(skills.profile(ref).isNone());
                assertTrue(skills.award(ref, BUILDER, 500, adult).isOk());
                assertEquals(evidence, education.profile(ref).toOptional().orElseThrow());
                assertTrue(education.profile(other).isNone());
                assertTrue(education.profile(outsider).isNone());
                assertTrue(education.recordLesson(outsider, BUILDER, 5, adolescent).isErr());
                assertThrows(IllegalArgumentException.class, () -> education.recordLesson(ref, BUILDER, 0, adolescent));
                assertTrue(store.destroyLocal(ref.handle()));
                assertTrue(education.profile(ref).isNone());
                assertTrue(education.initialize(ref, evidence).isErr());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
