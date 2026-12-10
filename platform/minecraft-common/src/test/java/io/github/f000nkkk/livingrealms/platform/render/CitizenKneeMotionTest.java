package io.github.f000nkkk.livingrealms.platform.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenKneeMotionTest {
    @Test
    void onlyTheForwardMovingLegBendsAndNeverPastTwelveDegrees() {
        for (int step = 0; step < 400; step++) {
            float position = step / 20F;
            float left = CitizenKneeMotion.angle(position, 0.6F, true);
            float right = CitizenKneeMotion.angle(position, 0.6F, false);
            assertTrue(left >= 0 && left <= CitizenKneeMotion.MAX_BEND);
            assertTrue(right >= 0 && right <= CitizenKneeMotion.MAX_BEND);
            assertEquals(0, Math.min(left, right));
        }
        float forwardRight = (float) (Math.PI / 2 / CitizenKneeMotion.WALK_PHASE);
        assertEquals(CitizenKneeMotion.MAX_BEND, CitizenKneeMotion.angle(forwardRight, 0.5F, false), 0.00001F);
        assertTrue(CitizenKneeMotion.angle(forwardRight, 0.2F, false) <
                CitizenKneeMotion.angle(forwardRight, 0.5F, false));
    }

    @Test
    void noBendAtRestOrOnBadInputAndHingeDoesNotMoveExteriorAtRest() {
        assertEquals(0, CitizenKneeMotion.angle(7, 0, false));
        assertEquals(0, CitizenKneeMotion.angle(7, 0.03F, false));
        assertEquals(0, CitizenKneeMotion.angle(Float.NaN, 1F, false));
        assertEquals(0, CitizenKneeMotion.angle(7, Float.POSITIVE_INFINITY, false));
        for (float exterior : new float[]{0F, 0.13F, 0.25F, 0.38F}) {
            float half = CitizenKneeMotion.segmentGrow(exterior);
            assertEquals(-exterior, -half - half, 0.00001F);
            assertEquals(0, half - half, 0.00001F);
            assertEquals(12F + exterior, CitizenKneeMotion.JOINT_Y * 2 + half + half, 0.00001F);
        }
    }
}
