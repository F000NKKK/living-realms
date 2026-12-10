package io.github.f000nkkk.livingrealms.core.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenAppearanceTest {
    private static final CitizenGenetics.Genome LOW = new CitizenGenetics.Genome(0);
    private static final CitizenGenetics.Genome HIGH = new CitizenGenetics.Genome(-1L);
    private static final CitizenLifeProfile LIFE = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0);

    @Test
    void phenotypePreservesEveryLocusAndBiologicalIdentity() {
        for (var locus : CitizenGenetics.Locus.values()) {
            assertEquals(0, CitizenAppearance.derive(LOW, LIFE, 0).variant(locus));
            assertEquals(15, CitizenAppearance.derive(HIGH, LIFE, 0).variant(locus));
        }
        var adult = CitizenAppearance.derive(HIGH, LIFE, 18L * 365);
        assertEquals(HIGH, adult.genome());
        assertEquals(LIFE.sex(), adult.sex());
        assertEquals(CitizenLifeProfile.Stage.ADULT, adult.stage());
        assertEquals(1F, adult.scale());
        assertEquals(0.85F, CitizenAppearance.derive(LOW, LIFE, 18L * 365).scale());
    }

    @Test
    void growthIsMonotonicAndWithinAdultCollisionEnvelope() {
        float previous = 0;
        for (int day = 0; day <= 70 * 365; day++) {
            var appearance = CitizenAppearance.derive(HIGH, LIFE, day);
            assertTrue(appearance.scale() >= previous && appearance.scale() <= 1F);
            assertEquals(LIFE.stage(day), appearance.stage());
            previous = appearance.scale();
        }
        assertEquals(0.35F, CitizenAppearance.derive(HIGH, LIFE, 0).scale());
        assertEquals(CitizenLifeProfile.Stage.ELDER, CitizenAppearance.derive(HIGH, LIFE, 65L * 365).stage());
    }

    @Test
    void rejectsInvalidAppearance() {
        var sex = LIFE.sex();
        var stage = CitizenLifeProfile.Stage.ADULT;
        assertThrows(NullPointerException.class, () -> new CitizenAppearance(null, sex, stage, 1));
        assertThrows(NullPointerException.class, () -> new CitizenAppearance(LOW, null, stage, 1));
        assertThrows(NullPointerException.class, () -> new CitizenAppearance(LOW, sex, null, 1));
        for (float scale : new float[]{Float.NaN, Float.POSITIVE_INFINITY, 0, -1, 1.01F}) {
            assertThrows(IllegalArgumentException.class, () -> new CitizenAppearance(LOW, sex, stage, scale));
        }
        assertThrows(IllegalArgumentException.class, () -> CitizenAppearance.derive(LOW, LIFE, -1));
        assertThrows(NullPointerException.class, () -> CitizenAppearance.derive(null, LIFE, 0));
        assertThrows(NullPointerException.class, () -> CitizenAppearance.derive(LOW, null, 0));
        assertThrows(NullPointerException.class, () -> CitizenAppearance.derive(LOW, LIFE, 0).variant(null));
    }
}
