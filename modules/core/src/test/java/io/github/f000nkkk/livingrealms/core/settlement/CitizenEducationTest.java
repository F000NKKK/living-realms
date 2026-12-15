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

    @Test
    void lessonsRejectInvalidMentorsAndLearnersBeforeAllocatingAndStopAtCap() {
        for (var backend : MemoryBackend.values()) {
            var catalog = CitizenDemographicStorageTest.catalog(CitizenLifeStorage.SCHEMA,
                    CitizenSkillStorage.SCHEMA, CitizenEducationStorage.SCHEMA);
            var budget = new MemoryBudget(131072);
            try (var settlements = CitizenDemographicStorageTest.settlements();
                 var store = EcsStorage.open(budget, backend, 65536, 8, catalog).ok().toOptional().orElseThrow()) {
                var population = new CitizenPopulation(store, catalog);
                var lives = new CitizenLifeStorage(store, catalog);
                var skills = new CitizenSkillStorage(store, catalog);
                var education = new CitizenEducationStorage(store, catalog);
                var ref = population.admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                var stale = population.admit(settlements, SECOND, HOME).ok().toOptional().orElseThrow();
                assertTrue(store.destroyLocal(stale.handle()));
                var learner = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0);
                var adult = new CitizenLifeProfile(CitizenLifeProfile.Sex.MALE, -CitizenLifeProfile.ADULT_AGE_DAYS);
                var master = CitizenSkills.EMPTY.gain(BUILDER, 3000);
                int day = CitizenLifeProfile.ADOLESCENT_AGE_DAYS;

                for (boolean joint : new boolean[]{false, true}) {
                    java.util.function.Function<io.github.f000nkkk.livingrealms.core.ecs.EntityRef,
                            io.github.f000nkkk.livingrealms.foundation.types.Result<CitizenSkills, CitizenSkillStorage.Failure>> teach =
                            who -> joint ? skills.learnWithEducation(who, BUILDER, adult, master, day)
                                    : skills.learn(who, BUILDER, adult, master, day);
                    assertTrue(teach.apply(stale).isErrAnd(CitizenSkillStorage.Admission.NOT_CITIZEN::equals));
                    assertTrue(teach.apply(ref).isErrAnd(CitizenSkillStorage.Admission.NOT_ADOLESCENT::equals));
                }
                assertTrue(lives.initialize(ref, learner).isOk());
                assertThrows(IllegalArgumentException.class, () -> skills.learn(ref, BUILDER, adult, master, -1));
                assertThrows(IllegalArgumentException.class, () -> skills.learnWithEducation(ref, BUILDER, adult, master, -1));
                assertTrue(skills.learn(ref, BUILDER, learner, master, day)
                        .isErrAnd(CitizenSkillStorage.Admission.INVALID_MENTOR::equals));
                assertTrue(skills.learnWithEducation(ref, BUILDER, learner, master, day)
                        .isErrAnd(CitizenSkillStorage.Admission.INVALID_MENTOR::equals));
                assertTrue(skills.learn(ref, BUILDER, adult, CitizenSkills.EMPTY, day)
                        .isErrAnd(CitizenSkillStorage.Admission.MENTOR_UNQUALIFIED::equals));
                assertTrue(skills.learnWithEducation(ref, BUILDER, adult, CitizenSkills.EMPTY, day)
                        .isErrAnd(CitizenSkillStorage.Admission.MENTOR_UNQUALIFIED::equals));
                assertTrue(skills.profile(ref).isNone());
                assertTrue(education.profile(ref).isNone());

                assertEquals(10, skills.learn(ref, BUILDER, adult, master, day)
                        .ok().toOptional().orElseThrow().experience(BUILDER));
                assertTrue(education.profile(ref).isNone());
                for (int i = 0; i < 9; i++) {
                    assertTrue(skills.learnWithEducation(ref, BUILDER, adult, master, day).isOk());
                }
                var full = skills.profile(ref).toOptional().orElseThrow();
                var evidence = education.profile(ref).toOptional().orElseThrow();
                assertEquals(100, full.experience(BUILDER));
                assertEquals(90, evidence.taughtExperience(BUILDER));
                assertEquals(9, evidence.completedLessons(BUILDER));
                assertEquals(full, skills.learn(ref, BUILDER, adult, master, day).ok().toOptional().orElseThrow());
                assertEquals(full, skills.learnWithEducation(ref, BUILDER, adult, master, day)
                        .ok().toOptional().orElseThrow());
                assertEquals(evidence, education.profile(ref).toOptional().orElseThrow());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void inconsistentEvidenceAndExhaustedLessonCountsDoNotPublishSkillChanges() {
        for (var backend : MemoryBackend.values()) {
            var catalog = CitizenDemographicStorageTest.catalog(CitizenLifeStorage.SCHEMA,
                    CitizenSkillStorage.SCHEMA, CitizenEducationStorage.SCHEMA);
            var budget = new MemoryBudget(65536);
            try (var settlements = CitizenDemographicStorageTest.settlements();
                 var store = EcsStorage.open(budget, backend, 65536, 8, catalog).ok().toOptional().orElseThrow()) {
                var population = new CitizenPopulation(store, catalog);
                var lives = new CitizenLifeStorage(store, catalog);
                var skills = new CitizenSkillStorage(store, catalog);
                var education = new CitizenEducationStorage(store, catalog);
                var ref = population.admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                var other = population.admit(settlements, SECOND, HOME).ok().toOptional().orElseThrow();
                var learner = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0);
                var adult = new CitizenLifeProfile(CitizenLifeProfile.Sex.MALE, -CitizenLifeProfile.ADULT_AGE_DAYS);
                var master = CitizenSkills.EMPTY.gain(BUILDER, 3000);
                int day = CitizenLifeProfile.ADOLESCENT_AGE_DAYS;
                assertTrue(lives.initialize(ref, learner).isOk());
                assertTrue(lives.initialize(other, learner).isOk());
                var inconsistent = CitizenEducation.EMPTY.recordLesson(BUILDER, 5);
                assertTrue(education.initialize(ref, inconsistent).isOk());
                assertTrue(skills.learnWithEducation(ref, BUILDER, adult, master, day)
                        .isErrAnd(CitizenSkillStorage.Admission.CONFLICT::equals));
                assertTrue(skills.profile(ref).isNone());
                assertEquals(inconsistent, education.profile(ref).toOptional().orElseThrow());

                var capped = CitizenEducation.EMPTY;
                for (int i = 0; i < CitizenEducation.MAX_LESSONS_PER_TRADE; i++) capped = capped.recordLesson(BUILDER, 1);
                var known = CitizenSkills.EMPTY.gain(BUILDER, 31);
                assertTrue(skills.initialize(other, known).isOk());
                assertTrue(education.initialize(other, capped).isOk());
                assertTrue(skills.learnWithEducation(other, BUILDER, adult, master, day)
                        .isErrAnd(CitizenSkillStorage.Admission.CONFLICT::equals));
                assertTrue(education.recordLesson(other, BUILDER, 1, day)
                        .isErrAnd(CitizenEducationStorage.Admission.CAPACITY::equals));
                assertEquals(known, skills.profile(other).toOptional().orElseThrow());
                assertEquals(capped, education.profile(other).toOptional().orElseThrow());
                for (int i = 0; i < 10; i++) assertTrue(education.recordLesson(other, FARMER, 10, day).isOk());
                var full = education.profile(other).toOptional().orElseThrow();
                assertEquals(100, full.taughtExperience(FARMER));
                assertTrue(education.recordLesson(other, FARMER, 1, day)
                        .isErrAnd(CitizenEducationStorage.Admission.CAPACITY::equals));
                assertThrows(IllegalArgumentException.class, () -> education.recordLesson(other, FARMER, 11, day));
                assertThrows(IllegalArgumentException.class, () -> education.recordLesson(other, FARMER, 1, -1));
                assertEquals(full, education.profile(other).toOptional().orElseThrow());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void educationAllocationRefusalAndSchemaMismatchPreserveResident() {
        for (var backend : MemoryBackend.values()) {
            var catalog = CitizenDemographicStorageTest.catalog(CitizenLifeStorage.SCHEMA,
                    CitizenSkillStorage.SCHEMA, CitizenEducationStorage.SCHEMA);
            var budget = new MemoryBudget(80);
            try (var settlements = CitizenDemographicStorageTest.settlements();
                 var store = EcsStorage.open(budget, backend, 80, 1, catalog).ok().toOptional().orElseThrow()) {
                var population = new CitizenPopulation(store, catalog);
                var ref = population.admit(settlements, FIRST, HOME).ok().toOptional().orElseThrow();
                var education = new CitizenEducationStorage(store, catalog);
                assertInstanceOf(CitizenEducationStorage.AllocationRejected.class,
                        education.initialize(ref, CitizenEducation.EMPTY).err().toOptional().orElseThrow());
                assertTrue(education.profile(ref).isNone());
                assertTrue(population.identity(ref).isSome());
                assertEquals(1, store.size());
                var missing = CitizenDemographicStorageTest.catalog(CitizenLifeStorage.SCHEMA, CitizenSkillStorage.SCHEMA);
                assertThrows(IllegalArgumentException.class, () -> new CitizenEducationStorage(store, missing));
                var incompatible = CitizenDemographicStorageTest.catalog(CitizenLifeStorage.SCHEMA,
                        CitizenSkillStorage.SCHEMA, new io.github.f000nkkk.livingrealms.core.ecs.ComponentSchema(
                                CitizenEducationStorage.SCHEMA.id(), 2, CitizenEducationStorage.SCHEMA.fields()));
                assertThrows(IllegalArgumentException.class, () -> new CitizenEducationStorage(store, incompatible));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
