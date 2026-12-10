package io.github.f000nkkk.livingrealms.core.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenBodyShapeTest {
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
