package io.github.f000nkkk.livingrealms.core.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenBodyShapeTest {
    @Test
    void standingBootsScaleWithShouldersOuterShellAndLongestFootAxis() {
        var neutral = CitizenBodyShape.NEUTRAL.standingBoots(1);
        assertEquals(.11875, neutral.lateral(), 1e-8);
        assertEquals(.14875, neutral.halfWidth(), 1e-8);
        assertEquals(.14875, neutral.halfDepth(), 1e-8);

        var narrow = new CitizenBodyShape(1, .8F, .5F, 1, .75F, 1);
        var small = narrow.standingBoots(.5F);
        assertEquals(.0475, small.lateral(), 1e-8);
        assertEquals(.0371875, small.halfWidth(), 1e-8);
        assertEquals(.05578125, small.halfDepth(), 1e-8);

        var infant = CitizenBodyShape.forLife(CitizenLifeProfile.Sex.FEMALE,
                CitizenLifeProfile.Stage.INFANT);
        var full = infant.standingBoots(1);
        var half = infant.standingBoots(.5F);
        assertEquals(.11875 * infant.shoulderWidth(), full.lateral(), 1e-8);
        assertEquals(.14875 * infant.limbWidth(), full.halfWidth(), 1e-8);
        assertEquals(full.halfWidth(), full.halfDepth(), 1e-10);
        assertEquals(full.lateral() / 2, half.lateral(), 1e-10);
        assertEquals(full.halfWidth() / 2, half.halfWidth(), 1e-10);
        assertEquals(full.halfDepth() / 2, half.halfDepth(), 1e-10);
    }

    @Test
    void exactLifeProfilesAndNeutralFallback() {
        var female = CitizenLifeProfile.Sex.FEMALE;
        var male = CitizenLifeProfile.Sex.MALE;
        var stages = CitizenLifeProfile.Stage.values();
        var expected = new CitizenBodyShape[]{
                new CitizenBodyShape(1.20F, 0.82F, 0.85F, 0.78F, 0.76F, 0.80F),
                new CitizenBodyShape(1.13F, 0.88F, 0.90F, 0.88F, 0.86F, 0.88F),
                new CitizenBodyShape(1.04F, 0.94F, 0.95F, 0.96F, 0.96F, 0.96F),
                new CitizenBodyShape(1, 1, 1, 1, 1, 1),
                new CitizenBodyShape(1.02F, 0.95F, 0.94F, 0.96F, 0.98F, 0.98F)};
        for (int i = 0; i < stages.length; i++) {
            var shape = CitizenBodyShape.forLife(male, stages[i]);
            assertEquals(expected[i], shape);
            assertSame(shape, CitizenBodyShape.forLife(male, stages[i]));
            assertEquals(stages[i] == CitizenLifeProfile.Stage.ADULT
                    ? new CitizenBodyShape(1, 0.94F, 0.93F, 1, 1, 1) : shape,
                    CitizenBodyShape.forLife(female, stages[i]));
            assertEquals(12F, 12F * shape.legLength() + shape.legOffset(), 0.00001F);
            assertEquals(24F, 12F * (shape.legLength() + shape.torsoLength()) + shape.upperBodyOffset(), 0.00001F);
        }
        assertSame(CitizenBodyShape.NEUTRAL, CitizenBodyShape.forLife(male, CitizenLifeProfile.Stage.ADULT));
        assertEquals(0F, CitizenBodyShape.NEUTRAL.upperBodyOffset());
        assertThrows(NullPointerException.class, () -> CitizenBodyShape.forLife(null, stages[0]));
        assertThrows(NullPointerException.class, () -> CitizenBodyShape.forLife(male, null));
    }
}
