package io.github.f000nkkk.livingrealms.platform.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenGaitTest {
    private static final double PERIOD = Math.TAU / CitizenKneeMotion.WALK_PHASE;

    @Test
    void sameGroundDistanceHasSameFootfallRegardlessOfSpeedOrFrames() {
        var slow = new CitizenGait();
        var fast = new CitizenGait();
        slow.sample(0, 0, 0, true, 1, 0);
        fast.sample(0, 0, 0, true, 1, 0);
        for (int tick = 1; tick <= 8; tick++) {
            for (float partial : new float[]{0F, 0.1F, 0.33F, 0.59F, 0.9F}) {
                slow.sample(tick, tick * 0.0775, 0, true, 1, partial);
            }
        }
        fast.sample(1, 0.31, 0, true, 1, 1);
        var half = fast.sample(2, 0.62, 0, true, 1, 1);
        assertEquals(PERIOD / (2 * CitizenGait.STRIDE_MULTIPLIER), half.position(), 0.00001);
        assertEquals(half.position(), slow.sample(8, 0.62, 0, true, 1, 1).position(), 0.00001);
        // A second view rendered with a later partial tick samples the existing interval.
        assertEquals(PERIOD * 0.375 / CitizenGait.STRIDE_MULTIPLIER, fast.sample(2, 3.5, 0, true, 1, 0.5F).position(), 0.00001);
    }

    @Test
    void legLengthAndHorizontalTravelDriveThePhase() {
        var adult = new CitizenGait();
        var shortLegs = new CitizenGait();
        adult.sample(0, 0, 0, true, 1, 0);
        shortLegs.sample(0, 0, 0, true, 0.5F, 0);
        assertEquals(PERIOD * 0.25 / CitizenGait.STRIDE_MULTIPLIER, adult.sample(1, 0.31, 0, true, 1, 1).position(), 0.00001);
        assertEquals(PERIOD * 0.5 / CitizenGait.STRIDE_MULTIPLIER, shortLegs.sample(1, 0, -0.31, true, 0.5F, 1).position(), 0.00001);
    }

    @Test
    void stopEasesOutAtFixedPhaseAndKeepsModestJointMovementWhileWalking() {
        var gait = new CitizenGait();
        gait.sample(0, 0, 0, true, 1, 0);
        var walking = gait.sample(1, 0.16, 0, true, 1, 1);
        assertTrue(walking.strength() > 0.03F);
        assertTrue(CitizenKneeMotion.angle(walking.position(), walking.strength(), false) > 0F);
        assertTrue(CitizenElbowMotion.angle(walking.position(), walking.strength(), false) < 0F);
        walking = gait.sample(2, 0.32, 0, true, 1, 1);
        for (int tick = 3; tick < 10; tick++) {
            var rest = gait.sample(tick, 0.32 + (tick % 2 == 0 ? 0.001 : 0), 0, true, 1, 1);
            assertEquals(walking.position(), rest.position(), 0.00001);
            assertTrue(rest.strength() < walking.strength());
        }
        assertEquals(0F, gait.sample(10, 0.32, 0, true, 1, 1).strength());
    }

    @Test
    void longerStrideAndWiderSwingAtNewWalkingSpeed() {
        var gait = new CitizenGait();
        gait.sample(0, 0, 0, true, 1, 0);
        for (int tick = 1; tick <= 5; tick++) {
            gait.sample(tick, tick * .2, 0, true, 1, 1);
        }
        var pose = gait.sample(5, 1, 0, true, 1, 1);
        assertEquals(2.17, CitizenGait.ADULT_STRIDE_BLOCKS, 1e-9);
        assertEquals(PERIOD / CitizenGait.ADULT_STRIDE_BLOCKS, pose.position(), 1e-5);
        assertEquals(.735F, pose.strength(), 1e-6F);
    }

    @Test
    void teleportAirborneAndNonconsecutiveTicksResetTheClock() {
        var gait = new CitizenGait();
        gait.sample(0, 0, 0, true, 1, 0);
        assertTrue(gait.sample(1, 0.2, 0, true, 1, 1).position() > 0);
        assertEquals(new CitizenGait.Pose(0, 0), gait.sample(2, 7, 0, true, 1, 1));
        assertTrue(gait.sample(3, 7.1, 0, true, 1, 1).position() > 0);
        assertEquals(new CitizenGait.Pose(0, 0), gait.sample(4, 7.2, 0, false, 1, 1));
        assertEquals(new CitizenGait.Pose(0, 0), gait.sample(5, 7.3, 0, true, 1, 1));
        assertTrue(gait.sample(6, 7.4, 0, true, 1, 1).position() > 0);
        assertEquals(new CitizenGait.Pose(0, 0), gait.sample(10, 7.6, 0, true, 1, 1));
    }

    @Test
    void ordinaryMovementNeverFreezesAndLongRunningPhaseStaysBounded() {
        var gait = new CitizenGait();
        gait.sample(0, 0, 0, true, 1, 0);
        float previous = 0;
        for (int tick = 1; tick <= 40_000; tick++) {
            var pose = gait.sample(tick, tick * 0.1, 0, true, 1, 1);
            assertTrue(pose.position() >= 0 && pose.position() <= PERIOD + 0.000001);
            assertNotEquals(previous, pose.position());
            assertTrue(pose.strength() > 0);
            previous = pose.position();
        }
    }

    @Test
    void invalidProjectionSamplesResetRatherThanPropagateNonfiniteValues() {
        var gait = new CitizenGait();
        double[][] invalidPositions = {{Double.NaN, 0}, {0, Double.POSITIVE_INFINITY}};
        for (var position : invalidPositions) {
            gait.sample(0, 0, 0, true, 1, 0);
            assertTrue(gait.sample(1, 0.1, 0, true, 1, 1).strength() > 0);
            assertEquals(new CitizenGait.Pose(0, 0),
                    gait.sample(2, position[0], position[1], true, 1, 1));
            assertEquals(new CitizenGait.Pose(0, 0), gait.sample(3, 0.2, 0, true, 1, 1));
        }
        for (float scale : new float[]{Float.NaN, Float.POSITIVE_INFINITY, 0F, -1F}) {
            gait.sample(0, 0, 0, true, 1, 0);
            assertTrue(gait.sample(1, 0.1, 0, true, 1, 1).strength() > 0);
            assertEquals(new CitizenGait.Pose(0, 0), gait.sample(2, 0.2, 0, true, scale, 1));
            assertEquals(new CitizenGait.Pose(0, 0), gait.sample(3, 0.3, 0, true, 1, 1));
        }
    }

    @Test
    void invalidRenderFractionsDoNotAdvanceDistanceAndFiniteFractionsClamp() {
        var gait = new CitizenGait();
        gait.sample(0, 0, 0, true, 1, 0);
        var beginning = gait.sample(1, 0.2, 0, true, 1, 0);
        var end = gait.sample(1, 0.2, 0, true, 1, 1);
        assertTrue(end.position() > beginning.position());
        assertTrue(end.strength() > beginning.strength());
        for (float fraction : new float[]{Float.NaN, Float.POSITIVE_INFINITY, Float.NEGATIVE_INFINITY, -0.5F}) {
            assertEquals(beginning, gait.sample(1, 99, 99, true, 1, fraction));
        }
        assertEquals(end, gait.sample(1, 99, 99, true, 1, 1.5F));
    }

    @Test
    void supportFallbackIsLimitedToFlatNoAiNoGravityProjections() {
        assertTrue(CitizenGait.canSampleFlatProjectionSupport(true, true, -60));
        assertTrue(CitizenGait.canSampleFlatProjectionSupport(true, true, -60 + 0.00005));
        assertFalse(CitizenGait.canSampleFlatProjectionSupport(false, true, -60));
        assertFalse(CitizenGait.canSampleFlatProjectionSupport(true, false, -60));
        assertFalse(CitizenGait.canSampleFlatProjectionSupport(true, true, -59.8125));
        assertFalse(CitizenGait.canSampleFlatProjectionSupport(true, true, -59.5));
        assertFalse(CitizenGait.canSampleFlatProjectionSupport(true, true, Double.NaN));
    }
    @Test
    void sameMotionRetainsSeparateResidentFootfallPhases() {
        var left = new CitizenGait(1);
        var right = new CitizenGait(2);
        var replacement = new CitizenGait(1);
        float a = left.sample(0, 0, 0, true, 1, 0).position();
        float b = right.sample(0, 0, 0, true, 1, 0).position();
        assertNotEquals(a, b);
        assertEquals(a, replacement.sample(0, 0, 0, true, 1, 0).position());
        for (int tick = 1; tick <= 20; tick++) {
            var m = left.sample(tick, tick * .1, 0, true, 1, 1);
            var n = right.sample(tick, tick * .1, 0, true, 1, 1);
            assertEquals(m.strength(), n.strength());
            assertEquals((b - a + PERIOD) % PERIOD, (n.position() - m.position() + PERIOD) % PERIOD, 1e-5);
        }
        assertEquals(new CitizenGait.Pose(a, 0), left.sample(25, 30, 0, true, 1, 1));
    }

}
