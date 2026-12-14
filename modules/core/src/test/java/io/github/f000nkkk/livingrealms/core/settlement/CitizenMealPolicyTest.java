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
}
