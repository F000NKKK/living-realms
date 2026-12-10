package io.github.f000nkkk.livingrealms.platform.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenElbowMotionTest {
    @Test
    void followsTheForwardShoulderAndLimitsTheFold() {
        assertEquals(-CitizenElbowMotion.MAX_BEND, CitizenElbowMotion.angle(0, 0.5F, false), 0.00001F);
        float leftForward = (float) (Math.PI / CitizenKneeMotion.WALK_PHASE);
        assertEquals(-CitizenElbowMotion.MAX_BEND, CitizenElbowMotion.angle(leftForward, 1, true), 0.00001F);
        for (int step = 0; step < 400; step++) {
            float position = step / 20F;
            float left = CitizenElbowMotion.angle(position, 0.6F, true);
            float right = CitizenElbowMotion.angle(position, 0.6F, false);
            assertTrue(left >= -CitizenElbowMotion.MAX_BEND && left <= 0);
            assertTrue(right >= -CitizenElbowMotion.MAX_BEND && right <= 0);
            assertEquals(0, Math.max(left, right));
        }
    }

    @Test
    void foldsLessAtLowSpeedAndDoesNotFoldAtRest() {
        assertEquals(0, CitizenElbowMotion.angle(0, 0, false));
        assertEquals(0, CitizenElbowMotion.angle(0, 0.03F, false));
        assertEquals(0, CitizenElbowMotion.angle(Float.NaN, 1, false));
        assertEquals(0, CitizenElbowMotion.angle(0, Float.POSITIVE_INFINITY, false));
        assertTrue(CitizenElbowMotion.angle(0, 0.15F, false) > CitizenElbowMotion.angle(0, 0.5F, false));
    }
}
