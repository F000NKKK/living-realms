package io.github.f000nkkk.livingrealms.platform.render;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile.Sex;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile.Stage;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.render.CitizenHairSilhouette.*;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class CitizenHairSilhouetteTest {
    @Test
    void onlyAdultFemaleVisualSlotsOneAndTwoGainNewGeometry() {
        for (var sex : Sex.values()) for (var stage : Stage.values()) for (int slot=-1; slot<=3; slot++) {
            var expected = sex == Sex.FEMALE && stage == Stage.ADULT
                    ? switch (slot) { case 1 -> BOB; case 2 -> LONG; default -> ORIGINAL; }
                    : ORIGINAL;
            assertEquals(expected, CitizenHairSilhouette.select(sex, stage, slot));
        }
    }
}
