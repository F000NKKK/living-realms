package io.github.f000nkkk.livingrealms.platform.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenRestPoseTest {
    @Test
    void restFadesInBreathesAndExpiresWithoutRetainedState() {
        long cue = CitizenRestPose.cue(100);
        assertEquals(CitizenRestPose.AWAKE, CitizenRestPose.sample(0, 100, 0, 0, true));
        assertEquals(CitizenRestPose.AWAKE, CitizenRestPose.sample(cue, 99, 0, 0, true));
        assertEquals(0F, CitizenRestPose.sample(cue, 100, 0, 0, true).weight());
        assertEquals(.5F, CitizenRestPose.sample(cue, 104, 0, 0, true).weight(), .0001F);
        var settled = CitizenRestPose.sample(cue, 120, 0, 0, true);
        assertEquals(1F, settled.weight());
        assertTrue(settled.headPitch() >= 10F && settled.headPitch() <= 14F);
        assertTrue(Math.abs(settled.armBreath()) <= .025F);
        assertNotEquals(settled, CitizenRestPose.sample(cue, 120, 0, 30, true));
        assertEquals(.5F, CitizenRestPose.sample(cue, 196, 0, 0, true).weight(), .0001F);
        assertEquals(CitizenRestPose.AWAKE, CitizenRestPose.sample(cue, 200, 0, 0, true));
        assertEquals(CitizenRestPose.AWAKE, CitizenRestPose.sample(cue, 120, 0, 0, false));
    }

    @Test
    void interpolationClampsAndNativeTickWrapIsSafe() {
        long tick = 0xfffffffCL;
        long cue = CitizenRestPose.cue(tick);
        var pose = CitizenRestPose.sample(cue, tick + 10, .5F, -17, true);
        assertEquals(1F, pose.weight());
        assertEquals(CitizenRestPose.sample(cue, tick + 10, 0, -17, true),
                CitizenRestPose.sample(cue, tick + 10, -5, -17, true));
        assertEquals(CitizenRestPose.sample(cue, tick + 10, 1, -17, true),
                CitizenRestPose.sample(cue, tick + 10, 5, -17, true));
        assertEquals(CitizenRestPose.AWAKE,
                CitizenRestPose.sample(cue, tick + CitizenRestPose.HOLD_TICKS, 0, -17, true));
    }
}
