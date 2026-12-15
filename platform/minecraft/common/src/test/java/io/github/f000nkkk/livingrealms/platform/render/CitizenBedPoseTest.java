package io.github.f000nkkk.livingrealms.platform.render;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenBedPoseTest {
    private static BlockPoint p(int x, int z) { return new BlockPoint(x, 64, z); }

    @Test void allFourDirectionsCenterOnBedAndPointTowardHead() {
        for (int[] d : new int[][]{{1,0},{-1,0},{0,1},{0,-1}}) {
            var head = p(d[0], d[1]);
            var foot = p(0, 0);
            var stance = p(-d[1], d[0]);
            var pose = CitizenBedPose.decode(CitizenBedPose.encode(head, foot, stance)).orElseThrow();
            assertEquals(d[0], pose.directionX());
            assertEquals(d[1], pose.directionZ());
            assertEquals((head.x() + foot.x()) / 2.0 - stance.x(), pose.centerX());
            assertEquals((head.z() + foot.z()) / 2.0 - stance.z(), pose.centerZ());
            assertEquals(d[0], Math.sin(Math.toRadians(pose.yaw())), 1e-6);
            assertEquals(d[1], Math.cos(Math.toRadians(pose.yaw())), 1e-6);
            assertEquals(9.0 / 16.0, pose.surfaceY());
        }
    }

    @Test void originalStanceRejectsMovementAndNonfiniteCoordinates() {
        var stance = p(-2, 4);
        assertTrue(CitizenBedPose.atStance(stance, -1.5, 64, 4.5));
        assertTrue(CitizenBedPose.atStance(stance, -1.4375, 64, 4.5));
        assertFalse(CitizenBedPose.atStance(stance, -1.43, 64, 4.5));
        assertFalse(CitizenBedPose.atStance(stance, -1.5, 64.125, 4.5));
        assertFalse(CitizenBedPose.atStance(stance, -1.5, 64, 5.5));
        assertFalse(CitizenBedPose.atStance(stance, Double.NaN, 64, 4.5));
        assertFalse(CitizenBedPose.atStance(stance, -1.5, 64, Double.POSITIVE_INFINITY));
    }

    @Test void malformedOrRemoteCuesCannotMoveRenderOrigin() {
        assertTrue(CitizenBedPose.decode(0).isEmpty());
        assertTrue(CitizenBedPose.decode(-1).isEmpty());
        assertTrue(CitizenBedPose.decode(511).isEmpty());
        assertEquals(0, CitizenBedPose.encode(p(1,0), p(0,0), p(0,0)));
        assertEquals(0, CitizenBedPose.encode(p(1,0), p(0,0), p(10,10)));
        assertEquals(0, CitizenBedPose.encode(p(2,0), p(0,0), p(1,1)));
        assertEquals(0, CitizenBedPose.encode(p(1,0), p(0,0), new BlockPoint(0,65,1)));
        assertEquals(0, CitizenBedPose.encode(p(Integer.MAX_VALUE,0), p(Integer.MAX_VALUE-1,0), p(Integer.MIN_VALUE,0)));
    }
}
