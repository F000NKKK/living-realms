package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyFrustumTest {

    private static List<SurveyFrustum.Plane> cube() {
        return List.of(
                new SurveyFrustum.Plane(1, 0, 0, 2),
                new SurveyFrustum.Plane(-1, 0, 0, 2),
                new SurveyFrustum.Plane(0, 1, 0, 2),
                new SurveyFrustum.Plane(0, -1, 0, 2),
                new SurveyFrustum.Plane(0, 0, 1, 2),
                new SurveyFrustum.Plane(0, 0, -1, 2));
    }

    private static SurveyFrustum create(double x, double y, double z, List<SurveyFrustum.Plane> planes) {
        return SurveyFrustum.create(x, y, z, planes)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void degenerateBoundsOutsideTheFrustumAreStillCulled() {
        var frustum = create(0, 0, 0, cube());
        assertFalse(frustum.includes(3, 0, 0, 3, 1, 1), "zero-width plane outside X");
        assertFalse(frustum.includes(0, 3, 0, 1, 3, 1), "zero-height plane outside Y");
        assertFalse(frustum.includes(0, 0, 3, 1, 1, 3), "zero-depth plane outside Z");
        assertFalse(frustum.includes(3, 3, 3, 3, 3, 3), "point outside");
        assertTrue(frustum.includes(2, 2, 2, 2, 2, 2), "point touching the corner");
    }

    @Test
    void exactVisibilityMarginIsInclusive() {
        var plane = new SurveyFrustum.Plane(1, 0, 0, 0);
        var frustum = create(0, 0, 0, java.util.Collections.nCopies(6, plane));
        assertTrue(frustum.includes(-1e-7, 0, 0, -1e-7, 1, 1));
        assertFalse(frustum.includes(-1e-6, 0, 0, -1e-6, 1, 1));
    }

    @Test
    void rejectsOutsideEachPlaneButKeepsContactAndPartialIntersection() {
        var frustum = create(0, 0, 0, cube());
        assertTrue(frustum.includesBlock(0, 0, 0));
        for (int[] point : new int[][] {{-4,0,0},{3,0,0},{0,-4,0},{0,3,0},{0,0,-4},{0,0,3}}) {
            assertFalse(frustum.includesBlock(point[0], point[1], point[2]));
        }
        for (int[] point : new int[][] {{-3,0,0},{2,0,0},{0,-3,0},{0,2,0},{0,0,-3},{0,0,2}}) {
            assertTrue(frustum.includesBlock(point[0], point[1], point[2]));
        }
        assertTrue(frustum.includes(-10, -10, -10, 10, 10, 10));
        assertTrue(frustum.includes(2.00000001, 0, 0, 3, 1, 1));
        assertFalse(frustum.includes(2.00001, 0, 0, 3, 1, 1));
    }

    @Test
    void cameraTranslationScalingAndSnapshotIndependence() {
        var source = new ArrayList<>(cube());
        var frustum = create(Integer.MAX_VALUE, Integer.MIN_VALUE, -20, source);
        source.clear();
        assertTrue(frustum.includesBlock(Integer.MAX_VALUE, Integer.MIN_VALUE, -20));
        assertFalse(frustum.includesBlock(Integer.MAX_VALUE - 4, Integer.MIN_VALUE, -20));
        assertFalse(frustum.includesBlock(Integer.MAX_VALUE, Integer.MIN_VALUE + 3, -20));
        for (double scale : new double[] {Double.MIN_VALUE, 0.125, 1.0e300}) {
            var scaled = cube().stream().map(p -> new SurveyFrustum.Plane(
                    p.a() * scale, p.b() * scale, p.c() * scale, p.d() * scale)).toList();
            var normalized = create(0, 0, 0, scaled);
            assertTrue(normalized.includesBlock(2, 0, 0));
            assertFalse(normalized.includesBlock(3, 0, 0));
        }
    }

    @Test
    void malformedFrameDataReturnsTypedErrors() {
        assertThrows(NullPointerException.class, () -> SurveyFrustum.create(0, 0, 0, null));
        for (double[] point : new double[][] {{Double.NaN,0,0},{0,Double.POSITIVE_INFINITY,0},
                {0,0,Double.NEGATIVE_INFINITY}}) {
            assertTrue(SurveyFrustum.create(point[0], point[1], point[2], cube())
                    .isErrAnd(SurveyFrustum.Error.ORIGIN::equals));
        }
        assertTrue(SurveyFrustum.create(0, 0, 0, List.of()).isErrAnd(SurveyFrustum.Error.PLANE_COUNT::equals));
        var oversized = new ArrayList<>(cube());
        oversized.add(cube().getFirst());
        assertTrue(SurveyFrustum.create(0, 0, 0, oversized).isErrAnd(SurveyFrustum.Error.PLANE_COUNT::equals));
        for (var plane : new SurveyFrustum.Plane[] {null, new SurveyFrustum.Plane(0,0,0,1),
                new SurveyFrustum.Plane(Double.NaN,1,1,1), new SurveyFrustum.Plane(1,Double.NaN,1,1),
                new SurveyFrustum.Plane(1,1,Double.NaN,1), new SurveyFrustum.Plane(1,0,0,Double.NaN),
                new SurveyFrustum.Plane(Double.MIN_VALUE,0,0,Double.MAX_VALUE)}) {
            var invalid = new ArrayList<>(cube());
            invalid.set(5, plane);
            assertTrue(SurveyFrustum.create(0, 0, 0, invalid).isErrAnd(SurveyFrustum.Error.PLANE::equals));
        }
    }

    @Test
    void unusableQueryGeometryFailsOpen() {
        var frustum = create(0, 0, 0, cube());
        for (double[] box : new double[][] {{Double.NaN,0,0,1,1,1},{0,Double.NaN,0,1,1,1},
                {0,0,Double.NaN,1,1,1},{0,0,0,Double.POSITIVE_INFINITY,1,1},
                {0,0,0,1,Double.POSITIVE_INFINITY,1},{0,0,0,1,1,Double.POSITIVE_INFINITY},
                {2,0,0,1,1,1},{0,2,0,1,1,1},{0,0,2,1,1,1}}) {
            assertTrue(frustum.includes(box[0], box[1], box[2], box[3], box[4], box[5]));
        }
        var extreme = create(-Double.MAX_VALUE, 0, 0, cube());
        assertTrue(extreme.includes(Double.MAX_VALUE,0,0,Double.MAX_VALUE,1,1));
        assertTrue(extreme.includes(0,0,0,Double.MAX_VALUE,1,1));
        var diagonal = new SurveyFrustum.Plane(-1, -1, 0, 0);
        var overflow = create(0,0,0, java.util.Collections.nCopies(6, diagonal));
        assertTrue(overflow.includes(Double.MAX_VALUE,Double.MAX_VALUE,0,
                Double.MAX_VALUE,Double.MAX_VALUE,1));
        var cancellation = new SurveyFrustum.Plane(1, -1, 0, 0);
        var finiteSum = create(0,0,0, java.util.Collections.nCopies(6, cancellation));
        assertTrue(finiteSum.includes(Double.MAX_VALUE,Double.MAX_VALUE,0,
                Double.MAX_VALUE,Double.MAX_VALUE,1));
        var mixed = new SurveyFrustum.Plane(1, -1, 0, Double.MAX_VALUE);
        var overflowMagnitude = create(0,0,0, java.util.Collections.nCopies(6, mixed));
        assertTrue(overflowMagnitude.includes(-Double.MAX_VALUE,Double.MAX_VALUE,0,
                -Double.MAX_VALUE,Double.MAX_VALUE,1));
    }

    @Test
    void perspectivePlanesMatchIndependentEightVertexOracle() {
        // Looking along +Z: near 1, far 24, horizontal slope 1, vertical slope 1/2.
        var planes = List.of(new SurveyFrustum.Plane(1,0,1,0), new SurveyFrustum.Plane(-1,0,1,0),
                new SurveyFrustum.Plane(0,2,1,0), new SurveyFrustum.Plane(0,-2,1,0),
                new SurveyFrustum.Plane(0,0,1,-1), new SurveyFrustum.Plane(0,0,-1,24));
        var frustum = create(0,0,0,planes);
        assertTrue(frustum.includesBlock(0,0,1));
        assertFalse(frustum.includesBlock(0,0,-2));
        assertFalse(frustum.includesBlock(20,0,2));
        assertFalse(frustum.includesBlock(0,10,2));
        assertFalse(frustum.includesBlock(0,0,25));
        var random = new Random(20261209L);
        for (int i = 0; i < 10_000; i++) {
            int x = random.nextInt(-40, 41);
            int y = random.nextInt(-40, 41);
            int z = random.nextInt(-40, 41);
            int maxX = x + random.nextInt(1, 8);
            int maxY = y + random.nextInt(1, 8);
            int maxZ = z + random.nextInt(1, 8);
            boolean expected = true;
            for (var plane : planes) {
                double maximum = Double.NEGATIVE_INFINITY;
                for (int vx : new int[] {x, maxX}) {
                    for (int vy : new int[] {y, maxY}) {
                        for (int vz : new int[] {z, maxZ}) {
                            maximum = Math.max(maximum, plane.a()*vx + plane.b()*vy + plane.c()*vz + plane.d());
                        }
                    }
                }
                if (maximum < 0) {
                    expected = false;
                    break;
                }
            }
            assertEquals(expected, frustum.includes(x,y,z,maxX,maxY,maxZ));
        }
    }
}
