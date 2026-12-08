package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Axis;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Vector;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.spatial.SpatialViewportRay.*;
import static org.junit.jupiter.api.Assertions.*;

final class SpatialViewportRayTest {
    private static final ClipRow X = new ClipRow(2, 0, 0, 0);
    private static final ClipRow Y = new ClipRow(0, 1, 0, 0);
    private static final ClipRow Z = new ClipRow(0, 0, 0, -1);
    private static final ClipRow W = new ClipRow(0, 0, 1, 0.5);
    private static final ClipRow ZERO = new ClipRow(0, 0, 0, 0);
    private static final Vector EYE = new Vector(29_000_000.5, 64.5, -29_000_000.5);
    private static final Frame FRAME = new Frame(EYE, X, Y, Z, W);
    private static final double EPS = 1e-12;

    @Test
    void centerAndOffCenterUseActualProjectionAndLogicalGuiScale() {
        var center = ray(FRAME, 400, 200, 800, 400).toOptional().orElseThrow();
        assertSame(EYE, center.origin());
        assertEquals(new Vector(0, 0, -1), center.direction());
        var corner = ray(FRAME, 0, 0, 800, 400).toOptional().orElseThrow().direction();
        assertEquals(-2 / Math.sqrt(6), corner.x(), EPS);
        assertEquals(1 / Math.sqrt(6), corner.y(), EPS);
        assertEquals(-1 / Math.sqrt(6), corner.z(), EPS);
        assertEquals(ray(FRAME, 600, 300, 800, 400), ray(FRAME, 300, 150, 400, 200));
        assertEquals(1 / Math.sqrt(2),
                ray(FRAME, 600, 200, 800, 400).toOptional().orElseThrow().direction().x(), EPS);
        assertEquals(-1 / Math.sqrt(5),
                ray(FRAME, 400, 300, 800, 400).toOptional().orElseThrow().direction().y(), EPS);
    }

    @Test
    void supportsCameraRotationAndHomogeneousSignWithoutWorldPrecisionLoss() {
        var rotated = new Frame(EYE, Z, Y, X, W);
        var center = ray(rotated, 50, 50, 100, 100).toOptional().orElseThrow();
        assertEquals(new Vector(-1, 0, 0), center.direction());
        var neg = new Frame(EYE, new ClipRow(-2, 0, 0, 0), new ClipRow(0, -1, 0, 0),
                new ClipRow(0, 0, 0, 1), new ClipRow(0, 0, -1, -0.5));
        assertEquals(ray(FRAME, 75, 75, 100, 100), ray(neg, 75, 75, 100, 100));
        var tiny = new Frame(EYE, X, Y, Z, new ClipRow(0, 0, 0, Double.MIN_VALUE));
        assertEquals(new Vector(0, 0, -1),
                ray(tiny, 50, 50, 100, 100).toOptional().orElseThrow().direction());
        var anchor = new BlockPoint(29_000_000, 64, -29_000_010);
        assertEquals(0, SpatialAxisManipulator.project(
                ray(FRAME, 50, 50, 100, 100).toOptional().orElseThrow(),
                anchor, Axis.X).toOptional().orElseThrow(), EPS);
    }

    @Test
    void refusesInvalidViewportAndProjection() {
        assertTrue(ray(FRAME, 0, 0, 0, 100).isNone());
        assertTrue(ray(FRAME, 0, 0, 100, 0).isNone());
        assertTrue(ray(FRAME, -1, 0, 100, 100).isNone());
        assertTrue(ray(FRAME, 100, 0, 100, 100).isNone());
        assertTrue(ray(FRAME, 0, -1, 100, 100).isNone());
        assertTrue(ray(FRAME, 0, 100, 100, 100).isNone());
        assertTrue(ray(FRAME, Double.NaN, 0, 100, 100).isNone());
        assertTrue(ray(FRAME, 0, Double.POSITIVE_INFINITY, 100, 100).isNone());
        assertTrue(ray(new Frame(new Vector(Double.NaN, 0, 0), X, Y, Z, W), 0, 0, 100, 100).isNone());
        assertTrue(ray(new Frame(EYE, X, Y, Z, ZERO), 0, 0, 100, 100).isNone());
        var bad = new ClipRow(0, 0, 0, Double.POSITIVE_INFINITY);
        assertTrue(ray(new Frame(EYE, X, Y, Z, bad), 0, 0, 100, 100).isNone());
        assertTrue(ray(new Frame(EYE, ZERO, ZERO, ZERO, W), 0, 0, 100, 100).isNone());
        assertTrue(ray(new Frame(EYE, bad, Y, Z, W), 0, 0, 100, 100).isNone());
    }

    @Test
    void seededPerspectiveProjectionAgreesWithIndependentDirectionAndGuiScale() {
        var random = new java.util.Random(0x51A7);
        for (int i = 0; i < 512; i++) {
            double x = random.nextInt(800);
            double y = random.nextInt(400);
            double dx = (x / 400 - 1) * 2;
            double dy = 1 - y / 200;
            double norm = Math.sqrt(dx * dx + dy * dy + 1);
            var ray = ray(FRAME, x, y, 800, 400).toOptional().orElseThrow();
            assertEquals(dx / norm, ray.direction().x(), EPS);
            assertEquals(dy / norm, ray.direction().y(), EPS);
            assertEquals(-1 / norm, ray.direction().z(), EPS);
            assertEquals(ray(FRAME, x / 2, y / 2, 400, 200), someRay(ray));
        }
    }

    private static io.github.f000nkkk.livingrealms.foundation.types.Option<SpatialAxisManipulator.Ray> someRay(
            SpatialAxisManipulator.Ray ray) {
        return io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some(ray);
    }
}
