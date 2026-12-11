package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenRehearsalModelPoseTest {
    @Test
    void reconstructsBothPlantedSolesAtTheTransferAndReusesPosesOnReturn() {
        var pose = CitizenRehearsalModelPose.sample(.5, 12.5F, 1, 1);
        assertNotNull(pose);
        assertEquals(pose, CitizenRehearsalModelPose.sample(.5, 27.5F, 1, 1));
        assertSole(pose, pose.leadHip(), pose.leadKnee(), .66, .5);
        assertSole(pose, pose.trailHip(), pose.trailKnee(), .34, 0);
        assertEquals(0, CitizenRehearsalModelPose.sample(.5, 0, 1, 1).down(), 1e-10);
        assertNull(CitizenRehearsalModelPose.sample(.5, 40, 1, 1));
        assertNull(CitizenRehearsalModelPose.sample(.5, 12.5F, .3F, .8F));
    }

    private static void assertSole(CitizenRehearsalModelPose pose, double hip, double knee, double x, double y) {
        double lower = hip + knee;
        double forward = -(pose.back() + 6 * (Math.sin(hip) + Math.sin(lower))) / 16;
        double height = (12 - pose.down() - 6 * (Math.cos(hip) + Math.cos(lower))) / 16;
        assertEquals(x, forward, 1e-6);
        assertEquals(y, height, 1e-6);
    }
}
