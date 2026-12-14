package io.github.f000nkkk.livingrealms.core.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenMealPolicyTest {
    @Test
    void independentMealsBeginAtChildhoodAndContinuePastWorkingAge() {
        for (var sex : CitizenLifeProfile.Sex.values()) {
            var life = new CitizenLifeProfile(sex, 0);
            assertFalse(CitizenMealPolicy.independentVisit(life, -1));
            assertFalse(CitizenMealPolicy.independentVisit(life, 0));
            assertFalse(CitizenMealPolicy.independentVisit(life, CitizenLifeProfile.CHILD_AGE_DAYS - 1));
            for (var stage : CitizenLifeProfile.Stage.values()) {
                if (stage == CitizenLifeProfile.Stage.INFANT) continue;
                assertTrue(CitizenMealPolicy.independentVisit(life, stage.startAgeDays()));
            }
            assertFalse(life.isAdultAt(CitizenLifeProfile.CHILD_AGE_DAYS));
            assertFalse(life.isAdultAt(CitizenLifeProfile.ELDER_AGE_DAYS));
        }
    }

    @Test
    void futureBirthAndExtremeDatesCannotOverflowMealAdmission() {
        var sex = CitizenLifeProfile.Sex.FEMALE;
        assertFalse(CitizenMealPolicy.independentVisit(new CitizenLifeProfile(sex, Long.MAX_VALUE), 0));
        assertTrue(CitizenMealPolicy.independentVisit(new CitizenLifeProfile(sex, Long.MIN_VALUE), 0));
        assertTrue(CitizenMealPolicy.independentVisit(new CitizenLifeProfile(sex, 0), Long.MAX_VALUE));
        assertThrows(NullPointerException.class, () -> CitizenMealPolicy.independentVisit(null, 0));
    }

    @Test
    void boundedPriorityRetainsStableTiesAndPeriodicOrdinaryOrder() {
        var candidates = java.util.List.of("ordinary", "hungry", "unknown", "alsoHungry", "critical");
        var debt = java.util.Map.of("ordinary", 0, "hungry", 6, "unknown", 0, "alsoHungry", 6, "critical", 12);
        var expected = java.util.List.of("critical", "hungry", "alsoHungry", "ordinary", "unknown");
        int phase = 0;
        for (int i = 0; i < 12; i++) {
            var ordered = CitizenMealPolicy.orderCandidates(candidates, debt::get, phase);
            assertEquals(i % 4 == 3 ? candidates : expected, ordered);
            phase = CitizenMealPolicy.nextPhase(phase);
        }
        assertEquals(0, phase);
        assertEquals(java.util.List.of(), CitizenMealPolicy.orderCandidates(java.util.List.<String>of(), debt::get, 0));
        assertEquals(java.util.List.of("ordinary", "hungry", "unknown", "alsoHungry", "critical"), candidates);
    }

    @Test
    void rejectsUnboundedCandidateInputAndInvalidPhase() {
        var tooMany = java.util.Collections.nCopies(9, 0);
        assertThrows(IllegalArgumentException.class, () -> CitizenMealPolicy.orderCandidates(tooMany, n -> n, 0));
        assertThrows(IllegalArgumentException.class, () -> CitizenMealPolicy.orderCandidates(java.util.List.of(0), n -> n, -1));
        assertThrows(IllegalArgumentException.class, () -> CitizenMealPolicy.orderCandidates(java.util.List.of(0), n -> n, 4));
        assertThrows(IllegalArgumentException.class, () -> CitizenMealPolicy.nextPhase(-1));
        assertThrows(IllegalArgumentException.class, () -> CitizenMealPolicy.nextPhase(4));
        assertEquals(8, CitizenMealPolicy.orderCandidates(java.util.Collections.nCopies(8, 0), n -> n, 0).size());
    }

    @Test
    void infantAndCaregiverAgeBoundariesAreIndependentOfEmployment() {
        var life = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0);
        assertFalse(CitizenMealPolicy.requiresCare(life, -1));
        assertTrue(CitizenMealPolicy.requiresCare(life, 0));
        assertTrue(CitizenMealPolicy.requiresCare(life, CitizenLifeProfile.CHILD_AGE_DAYS - 1));
        assertFalse(CitizenMealPolicy.requiresCare(life, CitizenLifeProfile.CHILD_AGE_DAYS));
        assertFalse(CitizenMealPolicy.requiresCare(new CitizenLifeProfile(life.sex(), 1), 0));
        assertFalse(CitizenMealPolicy.caregiverAge(life, -1));
        assertFalse(CitizenMealPolicy.caregiverAge(life, CitizenLifeProfile.ADULT_AGE_DAYS - 1));
        assertTrue(CitizenMealPolicy.caregiverAge(life, CitizenLifeProfile.ADULT_AGE_DAYS));
        assertTrue(CitizenMealPolicy.caregiverAge(life, CitizenLifeProfile.ELDER_AGE_DAYS));
        assertTrue(CitizenMealPolicy.caregiverAge(new CitizenLifeProfile(life.sex(), Long.MIN_VALUE), 0));
    }

    @Test
    void caregiverSelectionAlternatesParentsAndNeverInventsUnknownKinship() {
        var infant = new java.util.UUID(0, 1);
        var mother = new java.util.UUID(0, 2);
        var father = new java.util.UUID(0, 3);
        var parents = new CitizenLineage.Parents(mother, father);
        assertEquals(mother, CitizenMealPolicy.caregiver(infant, parents, 0, id -> true).orElseThrow());
        assertEquals(father, CitizenMealPolicy.caregiver(infant, parents, 1, id -> true).orElseThrow());
        assertEquals(father, CitizenMealPolicy.caregiver(infant, parents, 0, father::equals).orElseThrow());
        assertEquals(mother, CitizenMealPolicy.caregiver(infant, parents, 1, mother::equals).orElseThrow());
        assertTrue(CitizenMealPolicy.caregiver(infant, parents, 0, id -> false).isEmpty());
        assertTrue(CitizenMealPolicy.caregiver(infant, parents, -1, id -> fail("negative day")).isEmpty());
        assertTrue(CitizenMealPolicy.caregiver(infant, new CitizenLineage.Founder(), 0, id -> fail("unknown parents")).isEmpty());
        assertTrue(CitizenMealPolicy.caregiver(mother, parents, 0, id -> fail("self parent")).isEmpty());
        assertTrue(CitizenMealPolicy.caregiver(father, parents, 0, id -> fail("self parent")).isEmpty());
    }

    @Test
    void handoffRequiresRecordedParentAndRejectsSelfOrUnrelatedCarrier() {
        var infant = new java.util.UUID(0, 1);
        var mother = new java.util.UUID(0, 2);
        var father = new java.util.UUID(0, 3);
        var other = new java.util.UUID(0, 4);
        var parents = new CitizenLineage.Parents(mother, father);
        assertTrue(CitizenMealPolicy.recordedParent(infant, parents, mother));
        assertTrue(CitizenMealPolicy.recordedParent(infant, parents, father));
        assertFalse(CitizenMealPolicy.recordedParent(infant, parents, other));
        assertFalse(CitizenMealPolicy.recordedParent(infant, parents, infant));
        assertFalse(CitizenMealPolicy.recordedParent(infant, new CitizenLineage.Founder(), mother));
        assertFalse(CitizenMealPolicy.recordedParent(infant, new CitizenLineage.Parents(infant, father), father));
        assertFalse(CitizenMealPolicy.recordedParent(infant, new CitizenLineage.Parents(mother, infant), mother));
        assertThrows(NullPointerException.class, () -> CitizenMealPolicy.recordedParent(null, parents, mother));
        assertThrows(NullPointerException.class, () -> CitizenMealPolicy.recordedParent(infant, null, mother));
        assertThrows(NullPointerException.class, () -> CitizenMealPolicy.recordedParent(infant, parents, null));
    }
}
