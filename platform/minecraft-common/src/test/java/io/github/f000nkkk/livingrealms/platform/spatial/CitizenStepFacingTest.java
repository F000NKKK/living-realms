package io.github.f000nkkk.livingrealms.platform.spatial;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class CitizenStepFacingTest {
    @Test
    void cardinalSamplesConvergeWithinOneEightTickStep() {
        assertEquals(-90F, apply(0, .125, 0));
        assertEquals(90F, apply(0, -.125, 0));
        assertEquals(0F, apply(90, 0, .125));
        assertEquals(180F, Math.abs(apply(0, 0, -.125)));
    }

    @Test
    void headingSlewsAtMostThirtyDegreesAndWrapsTheShortWay() {
        assertEquals(-30F, CitizenStepFacing.yaw(0, .125, 0));
        assertEquals(30F, CitizenStepFacing.yaw(0, -.125, 0));
        assertEquals(30F, CitizenStepFacing.yaw(0, -1, 0));
        assertEquals(180F, CitizenStepFacing.yaw(179, 0, -.125));
        assertEquals(-180F, CitizenStepFacing.yaw(-179, 0, -.125));
        assertEquals(250F, CitizenStepFacing.yaw(220, .125, 0));
    }

    @Test
    void noHeadingIsInventedForStationaryDiagonalOrDiscontinuousSamples() {
        assertEquals(73F, CitizenStepFacing.yaw(73, 0, 0));
        assertEquals(73F, CitizenStepFacing.yaw(73, .125, -.125));
        assertEquals(73F, CitizenStepFacing.yaw(73, 2, 0));
        assertEquals(73F, CitizenStepFacing.yaw(73, 0, Double.POSITIVE_INFINITY));
        assertEquals(73F, CitizenStepFacing.yaw(73, Double.NaN, 0));
        assertTrue(Float.isNaN(CitizenStepFacing.yaw(Float.NaN, .125, 0)));
    }

    private static float apply(float yaw, double x, double z) {
        for (int tick = 0; tick < 8; tick++) {
            yaw = CitizenStepFacing.yaw(yaw, x, z);
        }
        return yaw;
    }
}
