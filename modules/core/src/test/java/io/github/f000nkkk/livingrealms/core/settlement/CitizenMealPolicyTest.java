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
}
