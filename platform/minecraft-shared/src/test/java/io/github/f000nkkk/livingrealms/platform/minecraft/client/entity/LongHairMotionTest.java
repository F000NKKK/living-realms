package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class LongHairMotionTest {
    @Test
    void respondsToMotionAndSettlesWithoutIdleSway() {
        var clock = new LongHairMotion();
        assertEquals(LongHairMotion.Pose.REST, clock.sample(0, 0, 0, 0, 0, 1));
        var moving = clock.sample(1, .2, .15, .3, 0, 1);
        assertTrue(moving.pitch() > 0);
        assertTrue(moving.roll() < 0);
        assertEquals(moving, clock.sample(1, .3, .2, .4, 0, 1));
        assertEquals(moving.pitch() / 2, clock.sample(1, .2, .15, .3, 0, .5F).pitch());
        for (int i = 2; i < 50; i++) clock.sample(i, .2, .15, .3, 0, 1);
        assertEquals(LongHairMotion.Pose.REST, clock.sample(50, .2, .15, .3, 0, 1));
    }

    @Test
    void nearbyMotionSurvivesAndRemoteMotionFadesWithoutAnEdgeJump() {
        var pose = new LongHairMotion.Pose(.12F, -.07F);
        assertSame(pose, pose.atDistanceSq(18 * 18));
        assertEquals(.06F, pose.atDistanceSq(450).pitch(), 1e-6F);
        assertEquals(-.035F, pose.atDistanceSq(450).roll(), 1e-6F);
        assertEquals(LongHairMotion.Pose.REST, pose.atDistanceSq(24 * 24));
        assertEquals(LongHairMotion.Pose.REST, pose.atDistanceSq(800));
        assertEquals(LongHairMotion.Pose.REST, pose.atDistanceSq(Double.NaN));
        assertEquals(0, pose.atDistanceSq(575.9).pitch(), 1e-6F);
        assertSame(LongHairMotion.Pose.REST, LongHairMotion.Pose.REST.atDistanceSq(450));
    }

    @Test
    void headTurnDrivesInertiaAcrossTheAngleBoundaryAndInvalidSamplesReset() {
        var clock = new LongHairMotion();
        clock.sample(0, 0, 0, 0, 179, 1);
        float roll = clock.sample(1, 0, 0, 0, -179, 1).roll();
        assertTrue(roll < 0 && roll > -.005F);
        assertEquals(LongHairMotion.Pose.REST, clock.sample(2, 0, 0, 0, Float.NaN, 1));
        assertEquals(LongHairMotion.Pose.REST, clock.sample(3, 0, 0, 0, -179, 1));
    }

    @Test
    void headingIsLocalAndAbruptPositionJumpsDoNotFlingTheLocks() {
        var clock = new LongHairMotion();
        clock.sample(0, 0, 0, 0, 90, 1);
        var moving = clock.sample(1, -.4, 0, 0, 90, 1);
        assertTrue(moving.pitch() > 0);
        assertEquals(0, moving.roll(), 1e-6F);
        assertEquals(LongHairMotion.Pose.REST, clock.sample(2, 40, 0, 0, 90, 1));
        clock.sample(3, 39.5, 0, 0, 90, 1);
        assertEquals(LongHairMotion.Pose.REST, clock.sample(8, 39.49, 0, 0, 90, 1));
    }
    @Test
    void respondsToTheActualIdleHeadGestureWithoutSubframeVelocity() {
        var clock = new LongHairMotion();
        var rawOnly = new LongHairMotion();
        int identity = 123456;
        boolean noticeable = false;
        for (int tick = 0; tick < 240; tick++) {
            float heading = LongHairMotion.headingWithIdleGaze(tick, identity, 0, 0, 0, 4);
            var first = clock.sample(tick, 0, 0, 0, heading, 1);
            noticeable |= Math.abs(first.roll()) > .001F;
            assertEquals(0, first.pitch(), 1e-6F);
            assertTrue(Math.abs(first.roll()) < .02F);
            assertEquals(first, clock.sample(tick, 0, 0, 0, heading + 20, 1));
            assertEquals(LongHairMotion.Pose.REST, rawOnly.sample(tick, 0, 0, 0, 0, 1));
            assertEquals(0, LongHairMotion.headingWithIdleGaze(tick, identity, 0, 0, .5F, 4));
            assertEquals(0, LongHairMotion.headingWithIdleGaze(tick, identity, 0, 0, 0, 400));
        }
        assertTrue(noticeable, "a rendered idle look should move the locks once, not leave them rigid");
    }
}
