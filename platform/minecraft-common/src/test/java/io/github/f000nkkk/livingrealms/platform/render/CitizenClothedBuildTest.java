package io.github.f000nkkk.livingrealms.platform.render;

import java.util.EnumSet;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile.Sex;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenLifeProfile.Stage;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.render.CitizenClothedBuild.*;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenClothedBuildTest {
    @Test
    void allAndOnlyAdultFemaleBuildsVaryByStableIdentity() {
        var seen = EnumSet.noneOf(CitizenClothedBuild.class);
        for (var sex : Sex.values()) for (var age : Stage.values()) {
            for (int id=-31; id<=32; id++) {
                var fit = select(sex, age, id);
                assertEquals(fit, select(sex, age, id));
                if (sex == Sex.FEMALE && age == Stage.ADULT) {
                    assertNotEquals(ORIGINAL, fit);
                    seen.add(fit);
                } else assertEquals(ORIGINAL, fit);
            }
        }
        assertEquals(EnumSet.of(SLIM_A, SLIM_B, SLIM_C), seen);
    }

    @Test
    void depthIsBoundedBetweenCollarAndWaistAndNeutralShouldersMeet() {
        assertEquals(4 * TORSO_WIDTH, 5 * ARM_PIVOT - ARM_WIDTH, 1e-6F);
        assertEquals(0.27F, SLIM_A.frontOffset(3), 1e-6F);
        assertEquals(0.44F, SLIM_B.frontOffset(3), 1e-6F);
        assertEquals(0.62F, SLIM_C.frontOffset(3), 1e-6F);
        for (var build : CitizenClothedBuild.values()) {
            for (float end : new float[]{-1,0,9,12,16}) assertEquals(0, build.frontOffset(end));
            for (float y=0; y<=12; y+=0.125F)
                assertTrue(build.frontOffset(y)>=0 && build.frontOffset(y)<=0.62F);
            assertEquals(build.frontOffset(3), build.frontOffset(Math.nextUp(3F)), 1e-6F);
            assertEquals(build.frontOffset(6), build.frontOffset(Math.nextUp(6F)), 1e-6F);
        }
    }
}
