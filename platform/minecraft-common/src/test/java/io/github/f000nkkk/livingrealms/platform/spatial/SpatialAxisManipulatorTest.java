package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.*;
import static org.junit.jupiter.api.Assertions.*;

final class SpatialAxisManipulatorTest {
    private static final BlockPoint POINT = new BlockPoint(0, 0, 0);
    private static Ray ray(double x, double y, double z, double dx, double dy, double dz) {
        return new Ray(new Vector(x, y, z), new Vector(dx, dy, dz));
    }

    @Test
    void picksBothSignsAndAllAxesWithNormalizedNonUnitDirections() {
        var x = ray(1.5, 0.5, 5, 0, 0, -7);
        var y = ray(0.5, -0.5, 5, 0, 0, -2);
        var z = ray(5, 0.5, 1.5, -3, 0, 0);
        assertEquals(new Hit(Axis.X, 1), pick(x, POINT, Axis.X).toOptional().orElseThrow());
        assertEquals(new Hit(Axis.Y, -1), pick(y, POINT, Axis.X).toOptional().orElseThrow());
        assertEquals(new Hit(Axis.Z, 1), pick(z, POINT, Axis.Y).toOptional().orElseThrow());
        assertEquals(-1.0, project(ray(-0.5, 0.5, 5, 0, 0, -1), POINT, Axis.X).toOptional().orElseThrow());
        assertTrue(project(x, POINT, Axis.Z).isNone());
        assertTrue(project(ray(1, 1, 5, 0, 0, 1), POINT, Axis.X).isNone());
    }

    @Test
    void rejectsMalformedRaysAndUnstableNearParallelProjection() {
        for (var invalid : new Ray[]{ray(Double.NaN, 0, 0, 1, 0, 0),
                ray(0, Double.POSITIVE_INFINITY, 0, 1, 0, 0), ray(0, 0, Double.NaN, 1, 0, 0),
                ray(0, 0, 0, Double.NaN, 0, 0), ray(0, 0, 0, 0, Double.NaN, 0),
                ray(0, 0, 0, 0, 0, Double.NaN), ray(0, 0, 0, 0, 0, 0),
                ray(0, 0, 0, Double.MAX_VALUE, Double.MAX_VALUE, 0)}) {
            assertTrue(project(invalid, POINT, Axis.X).isNone());
            assertTrue(pick(invalid, POINT, Axis.X).isNone());
        }
        assertTrue(project(ray(0, 0, 0, 1, 1e-6, 0), POINT, Axis.X).isNone());
        assertTrue(project(ray(Double.MAX_VALUE, 0, 0, -1, 1, 0), POINT, Axis.Y).isNone());
        assertTrue(project(ray(Double.MAX_VALUE, Double.MAX_VALUE, 0, -1, -1, 0), POINT, Axis.X).isNone());
    }

    @Test
    void finiteGuidesUseSharedLengthsAndActiveTieBreak() {
        var tip = ray(2.1, 0.5, 5, 0, 0, -1);
        assertEquals(Axis.X, pick(tip, POINT, Axis.X).toOptional().orElseThrow().axis());
        assertTrue(pick(tip, POINT, Axis.Y).isNone());
        assertTrue(pick(ray(5, 5, 5, 0, 0, -1), POINT, Axis.X).isNone());
        var centre = ray(0.5, 0.5, 5, 0, 0, -1);
        assertEquals(Axis.Y, pick(centre, POINT, Axis.Y).toOptional().orElseThrow().axis());
        assertEquals(Axis.X, pick(centre, POINT, Axis.Z).toOptional().orElseThrow().axis());
        assertTrue(pick(ray(0.5, 0.5, 5, 0, 0, 1), POINT, Axis.X).isNone());
        assertTrue(pick(ray(1.5, 0.75, 5, 0, 0, -1), POINT, Axis.X).isNone());
        assertEquals(Axis.X, pick(ray(1.76, 0.5, 5, 0, 0, -1), POINT, Axis.Y)
                .toOptional().orElseThrow().axis());
    }

    @Test
    void distanceBandsAreBoundedAndUseThreeDimensionalCameraDistance() {
        var anchor = new BlockPoint(29_000_000, -64, -29_000_000);
        double x = anchor.x() + 0.5, y = anchor.y() + 0.5, z = anchor.z() + 0.5;
        assertEquals(GuideScale.NEAR, GuideScale.forEye(new Vector(x, y, z), anchor));
        assertEquals(GuideScale.NEAR, GuideScale.forEye(new Vector(x + 16, y, z), anchor));
        assertEquals(GuideScale.MEDIUM, GuideScale.forEye(new Vector(x, y + 16.01, z), anchor));
        assertEquals(GuideScale.MEDIUM, GuideScale.forEye(new Vector(x, y, z + 32), anchor));
        assertEquals(GuideScale.FAR, GuideScale.forEye(new Vector(x - 32.01, y, z), anchor));
        assertEquals(GuideScale.FAR, GuideScale.forEye(new Vector(x, y, z - 64), anchor));
        assertEquals(GuideScale.DISTANT, GuideScale.forEye(new Vector(x, y - 64.01, z), anchor));
        assertEquals(GuideScale.MEDIUM, GuideScale.forEye(new Vector(x+12, y+12, z), anchor));
        assertEquals(GuideScale.DISTANT, GuideScale.forEye(new Vector(Double.MAX_VALUE, y, z), anchor));
        assertEquals(GuideScale.NEAR, GuideScale.forEye(new Vector(Double.NaN, y, z), anchor));
        assertEquals(GuideScale.NEAR, GuideScale.forEye(new Vector(x, Double.POSITIVE_INFINITY, z), anchor));
        assertEquals(1, GuideScale.NEAR.factor());
        assertEquals(2, GuideScale.MEDIUM.factor());
        assertEquals(4, GuideScale.FAR.factor());
        assertEquals(8, GuideScale.DISTANT.factor());
    }

    @Test
    void scaledPickingMatchesGuideReachAndToleranceWithoutChangingBlockCoordinates() {
        for (var scale : GuideScale.values()) {
            double length = ACTIVE_LENGTH * scale.factor();
            double radius = PICK_RADIUS * scale.factor();
            var active = ray(0.5+length, 0.5+radius*0.75, 100, 0, 0, -1);
            var hit = pick(active, POINT, Axis.X, scale).toOptional().orElseThrow();
            assertEquals(Axis.X, hit.axis());
            assertEquals(length, hit.coordinate(), 1e-12);
            assertTrue(pick(active, POINT, Axis.Y, scale).isNone());
            assertTrue(pick(ray(0.5+length, 0.5+radius*1.25, 100, 0, 0, -1), POINT, Axis.X, scale).isNone());
            assertTrue(pick(ray(0.5+length+radius*2, 0.5, 100, 0, 0, -1), POINT, Axis.X, scale).isNone());
            double idle = IDLE_LENGTH * scale.factor();
            assertEquals(Axis.X, pick(ray(0.5-idle, 0.5, 100, 0, 0, -1), POINT, Axis.Y, scale)
                    .toOptional().orElseThrow().axis());
            assertEquals(length, project(active, POINT, Axis.X).toOptional().orElseThrow(), 1e-12);
        }
    }

    @Test
    void worldTranslationAndRayScaleDoNotAlterProjection() {
        var random = new java.util.Random(0x5A15);
        for (int i = 0; i < 512; i++) {
            var p = new BlockPoint(random.nextInt(59_000_001)-29_500_000, random.nextInt(384)-64,
                    random.nextInt(59_000_001)-29_500_000);
            double x = random.nextInt(201)-100;
            double scale = random.nextInt(100)+1;
            var r = ray(p.x()+0.5+x, p.y()+0.5, p.z()+10.5, 0, 0, -scale);
            assertEquals(x, project(r, p, Axis.X).toOptional().orElseThrow(), 1e-9);
        }
    }
}
