package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenRehearsalModelPoseTest {
    @Test
    void reconstructsBothPlantedSolesAtTheTransferAndReusesPosesOnReturn() {
        var pose = CitizenRehearsalModelPose.sample(.5, 20F, 1, 1);
        assertNotNull(pose);
        assertEquals(pose, CitizenRehearsalModelPose.sample(.5, 40F, 1, 1));
        assertSole(pose, pose.leadHip(), pose.leadKnee(), .66, .5);
        assertSole(pose, pose.trailHip(), pose.trailKnee(), .34, 0);
        assertEquals(0, CitizenRehearsalModelPose.sample(.5, 0, 1, 1).down(), 1e-10);
        assertNull(CitizenRehearsalModelPose.sample(.5, 60, 1, 1));
        assertNull(CitizenRehearsalModelPose.sample(.5, 20F, .3F, .8F));
    }

    @Test
    void approachUsesAlternateContactAndBeginsAtTheNativeRestPosition() {
        var rest = CitizenRehearsalModelPose.sample(.5, 0, 1, 1);
        assertSole(rest, rest.leadHip(), rest.leadKnee(), 0, 0);
        assertSole(rest, rest.trailHip(), rest.trailKnee(), 0, 0);
        var lift = CitizenRehearsalModelPose.sample(.5, 2.5F, 1, 1);
        assertSole(lift, lift.trailHip(), lift.trailKnee(), 0, 0);
        var follow = CitizenRehearsalModelPose.sample(.5, 7.5F, 1, 1);
        assertSole(follow, follow.leadHip(), follow.leadKnee(), .34, 0);
        var edge = CitizenRehearsalModelPose.sample(.5, 10, 1, 1);
        assertSole(edge, edge.leadHip(), edge.leadKnee(), .34, 0);
        assertSole(edge, edge.trailHip(), edge.trailKnee(), .34, 0);
    }

    @Test
    void livePoseCancelsServerRootTranslationWithoutMovingEitherPlantedFoot() {
        var pose = CitizenRehearsalModelPose.terrain(.5, 8, 1, 1, 0, .5);
        assertNotNull(pose);
        assertSole(pose, pose.leadHip(), pose.leadKnee(), .66, 0);
        assertSole(pose, pose.trailHip(), pose.trailKnee(), .34, -.5);
        var arrived = CitizenRehearsalModelPose.terrain(.5, 16, 1, 1, 1, .5);
        assertNotNull(arrived);
        assertSole(arrived, arrived.leadHip(), arrived.leadKnee(), 0, 0);
        assertSole(arrived, arrived.trailHip(), arrived.trailKnee(), 0, 0);
        assertNull(CitizenRehearsalModelPose.terrain(.5, 8, 1, 1, 3, 0));
    }

    private static void assertSole(CitizenRehearsalModelPose pose, double hip, double knee, double x, double y) {
        double lower = hip + knee;
        double forward = -(pose.back() + 6 * (Math.sin(hip) + Math.sin(lower))) / 16;
        double height = (12 - pose.down() - 6 * (Math.cos(hip) + Math.cos(lower))) / 16;
        assertEquals(x, forward, 1e-6);
        assertEquals(y, height, 1e-6);
    }
}
