package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenLifeProfileTest {
    private static final UUID ID = new UUID(1, 2);
    private static final long YEAR = CitizenLifeProfile.DAYS_PER_YEAR;

    @Test
    void deterministicFoundersHaveTwoOfEachSexAndAdultAges() {
        for (int index = 0; index < CitizenLifeProfile.FOUNDER_COUNT; index++) {
            var profile = CitizenLifeProfile.founder(ID, index, 1000);
            assertEquals(profile, CitizenLifeProfile.founder(ID, index, 1000));
            assertEquals(index < 2 ? CitizenLifeProfile.Sex.FEMALE : CitizenLifeProfile.Sex.MALE, profile.sex());
            long age = profile.ageDays(1000);
            assertTrue(age >= 20 * YEAR && age < 36 * YEAR);
            assertEquals(CitizenLifeProfile.Stage.ADULT, profile.stage(1000));
            assertEquals(1F, profile.scale(1000));
        }
    }

    @Test
    void exactAgeBoundariesAndGrowth() {
        var profile = new CitizenLifeProfile(CitizenLifeProfile.Sex.MALE, 10);
        var stages = CitizenLifeProfile.Stage.values();
        long[] starts = {0, 2 * YEAR, 12 * YEAR, 18 * YEAR, 65 * YEAR};
        for (int index = 0; index < starts.length; index++) {
            assertEquals(starts[index], profile.ageDays(10 + starts[index]));
            assertEquals(stages[index], profile.stage(10 + starts[index]));
            if (index > 0) assertEquals(stages[index - 1], profile.stage(9 + starts[index]));
        }
        assertEquals(0.35F, profile.scale(10));
        assertEquals(0.675F, profile.scale(10 + 9 * YEAR), 0.00001F);
        assertEquals(1F, profile.scale(10 + 18 * YEAR));
    }

    @Test
    void rejectsInvalidAgeAndFounderIndex() {
        assertThrows(NullPointerException.class, () -> new CitizenLifeProfile(null, 0));
        assertThrows(NullPointerException.class, () -> CitizenLifeProfile.founder(null, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> CitizenLifeProfile.founder(ID, -1, 0));
        assertThrows(IllegalArgumentException.class, () -> CitizenLifeProfile.founder(ID, 4, 0));
        assertThrows(ArithmeticException.class, () -> CitizenLifeProfile.founder(ID, 0, Long.MIN_VALUE));
        var profile = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 5);
        assertThrows(IllegalArgumentException.class, () -> profile.ageDays(4));
        var extreme = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, Long.MIN_VALUE);
        assertThrows(ArithmeticException.class, () -> extreme.ageDays(Long.MAX_VALUE));
    }
}
