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
