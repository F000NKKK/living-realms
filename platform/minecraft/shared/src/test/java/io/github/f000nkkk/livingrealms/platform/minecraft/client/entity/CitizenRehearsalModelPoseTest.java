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
        assertBoot(pose, pose.leadHip(), pose.leadKnee(), 1, .65, 0);
        assertBoot(pose, pose.trailHip(), pose.trailKnee(), 1, .06, -.5);
        var arrived = CitizenRehearsalModelPose.terrain(.5, 16, 1, 1, 1, .5);
        assertNotNull(arrived);
        assertSole(arrived, arrived.leadHip(), arrived.leadKnee(), 0, 0);
        assertSole(arrived, arrived.trailHip(), arrived.trailKnee(), 0, 0);
        assertNull(CitizenRehearsalModelPose.terrain(.5, 8, 1, 1, 3, 0));
    }

    @Test
    void cardinalTerrainTransfersAlternateTheLeadingLegWithoutDependingOnSamplePosition() {
        for (double x : new double[] {-30.5, -0.5, 0.5, 44.5}) {
            for (double z : new double[] {-40.5, -0.5, 0.5, 45.5}) {
                boolean first = CitizenRehearsalModelPose.terrainLeadsLeft(x, z, 42);
                assertNotEquals(first, CitizenRehearsalModelPose.terrainLeadsLeft(x + 1, z, 42));
                assertNotEquals(first, CitizenRehearsalModelPose.terrainLeadsLeft(x - 1, z, 42));
                assertNotEquals(first, CitizenRehearsalModelPose.terrainLeadsLeft(x, z + 1, 42));
                assertNotEquals(first, CitizenRehearsalModelPose.terrainLeadsLeft(x, z - 1, 42));
                assertNotEquals(first, CitizenRehearsalModelPose.terrainLeadsLeft(x, z, 43));
                assertEquals(first, CitizenRehearsalModelPose.terrainLeadsLeft(x + 2, z, 42));
            }
        }
        assertTrue(CitizenRehearsalModelPose.terrainLeadsLeft(.5, .5, 0));
        assertFalse(CitizenRehearsalModelPose.terrainLeadsLeft(-.5, .5, 0));
    }

    @Test
    void physicalBootEdgeTracksTheSoleThroughAscentAndDescent() {
        for (double rise : new double[]{-.5, -3.0/16, 0, 3.0/16, .5}) {
            for (float scale : new float[]{.78F, .98F, 1F, 1.08F}) {
                double unit = scale / 16.0;
                for (int i = 0; i <= 160; i++) {
                    var original = io.github.f000nkkk.livingrealms.core.settlement.CitizenAscentRehearsal
                            .terrainVisualPose(rise, i / 160.0, 12 * unit).toOptional();
                    if (original.isEmpty()) continue;
                    var expected = original.orElseThrow();
                    var pose = CitizenRehearsalModelPose.terrain(rise, i / 10F, scale, 1, .23, .1);
                    assertNotNull(pose);
                    try {
                        assertBoot(pose, pose.leadHip(), pose.leadKnee(), scale,
                                expected.feet().lead().x() - .23, expected.feet().lead().y() - .1);
                        assertBoot(pose, pose.trailHip(), pose.trailKnee(), scale,
                                expected.feet().trail().x() - .23, expected.feet().trail().y() - .1);
                    } catch (AssertionError error) {
                        throw new AssertionError("rise=" + rise + " scale=" + scale + " step=" + i, error);
                    }
                }
            }
        }
    }

    @Test
    void highAscentKeepsTheLowestBootEdgeOutOfTheRiserDuringLeadTransfer() {
        for (float scale : new float[] {.82F, .90F, .98F, 1.04F, 1.13F}) {
            for (float age = 4; age < 8; age += .025F) {
                var pose = CitizenRehearsalModelPose.terrain(.5, age, scale, 1, .23, .1);
                assertNotNull(pose, "scale=" + scale + " phase=" + age);
                double unit = scale / 16.0;
                double hip = pose.leadHip(), lower = hip + pose.leadKnee();
                double kneeX = .23 - (pose.back() + 6 * Math.sin(hip)) * unit;
                double kneeY = .1 + (12 - pose.down() - 6 * Math.cos(hip)) * unit;
                double lowestX = 0, lowestY = Double.POSITIVE_INFINITY;
                // Check the proximal corners too: once a shin rotates beyond
                // horizontal, the lowest rendered corner is not the distal sole.
                for (double y : new double[] {0, 6.38}) {
                    for (double z : new double[] {-2.38, 2.38}) {
                        double x = kneeX - (y * Math.sin(lower) + z * Math.cos(lower)) * unit;
                        double height = kneeY - (y * Math.cos(lower) - z * Math.sin(lower) - .38) * unit;
                        if (height < lowestY) {
                            lowestX = x;
                            lowestY = height;
                        }
                    }
                }
                assertTrue(lowestX <= .501 || lowestY >= .497,
                        "scale=" + scale + " phase=" + age + " x=" + lowestX + " y=" + lowestY);
            }
        }
    }

    @Test
    void bothFullBootsLimitIntrusionDuringPositiveTerrainSteps() {
        for (int riseUnits : new int[]{3, 4, 5, 6, 7, 8}) {
            double rise = riseUnits / 16.0;
            for (float scale : new float[]{.82F, .86F, .93F, 1.04F, 1.08F, 1.13F}) {
                double limit = riseUnits == 3 ? .00015 : .003;
                for (int tick = 0; tick <= 320; tick++) {
                    var pose = CitizenRehearsalModelPose.terrain(rise, tick / 20F, scale, 1, .23, .1);
                    assertNotNull(pose, "rise=" + rise + " scale=" + scale + " sample=" + tick);
                    assertTrue(bootIntrusion(pose, pose.leadHip(), pose.leadKnee(), scale, rise) < limit,
                            "leading boot: rise=" + rise + " scale=" + scale + " sample=" + tick);
                    assertTrue(bootIntrusion(pose, pose.trailHip(), pose.trailKnee(), scale, rise) < limit,
                            "trailing boot: rise=" + rise + " scale=" + scale + " sample=" + tick);
                }
            }
        }
    }

    @Test
    void keepsTheRearSolePlantedUntilTheLeadingSoleReachesTheNewTread() {
        for (double rise : new double[]{3.0 / 16, .5}) {
            double rear = rise == .5 ? .12 : .16;
            for (int tick = 80; tick <= 160; tick++) {
                var pose = CitizenRehearsalModelPose.terrain(rise, tick / 20F, .86F, 1, .23, .1);
                assertNotNull(pose);
                assertBoot(pose, pose.trailHip(), pose.trailKnee(), .86F, rear - .23, -.1);
            }
            var planted = CitizenRehearsalModelPose.terrain(rise, 8, .86F, 1, .23, .1);
            assertBoot(planted, planted.leadHip(), planted.leadKnee(), .86F, .65 - .23, rise - .1);
        }
    }

    @Test
    void theTallestResidentLiftsTheFullLeadBootClearOfAHalfBlock() {
        for (int tick = 0; tick <= 640; tick++) {
            var pose = CitizenRehearsalModelPose.terrain(.5, tick / 40F, 1, 1, .23, .1);
            assertNotNull(pose, "sample=" + tick);
            assertTrue(bootIntrusion(pose, pose.leadHip(), pose.leadKnee(), 1, .5) < .00001,
                    "tall leading boot at sample " + tick);
            assertTrue(bootIntrusion(pose, pose.trailHip(), pose.trailKnee(), 1, .5) < .00001,
                    "tall trailing boot at sample " + tick);
        }
    }

    @Test
    void aShorterChildKeepsAContinuousPoseOnTheLowTread() {
        for (int tick = 0; tick <= 320; tick++) {
            assertNotNull(CitizenRehearsalModelPose.terrain(3.0 / 16, tick / 20F, .5F, .8F, .23, .1),
                    "short child at sample " + tick);
        }
    }

    private record BootPoint(double forward, double height) {
        double coordinate(boolean horizontal) {
            return horizontal ? forward : height;
        }
    }

    private static double bootIntrusion(CitizenRehearsalModelPose pose, double hip, double knee,
            float scale, double rise) {
        double unit = scale / 16.0;
        double lower = hip + knee;
        double kneeX = .23 - (pose.back() + 6 * Math.sin(hip)) * unit;
        double kneeY = .1 + (12 - pose.down() - 6 * Math.cos(hip)) * unit;
        var points = new java.util.ArrayList<BootPoint>(4);
        for (int corner = 0; corner < 4; corner++) {
            double y = corner < 2 ? 0 : 6.38;
            double z = corner == 0 || corner == 3 ? -2.38 : 2.38;
            double x = kneeX - (y * Math.sin(lower) + z * Math.cos(lower)) * unit;
            double height = kneeY - (y * Math.cos(lower) - z * Math.sin(lower) - .38) * unit;
            points.add(new BootPoint(x, height));
        }
        var clipped = clip(clip(clip(points, .501, true, true), .001, false, true), rise - .001, false, false);
        double area = 0;
        for (int i = 0; i < clipped.size(); i++) {
            var a = clipped.get(i);
            var b = clipped.get((i + 1) % clipped.size());
            area += a.forward() * b.height() - b.forward() * a.height();
        }
        return Math.abs(area) / 2;
    }

    private static java.util.List<BootPoint> clip(java.util.List<BootPoint> polygon,
            double boundary, boolean horizontal, boolean above) {
        if (polygon.isEmpty()) return polygon;
        var out = new java.util.ArrayList<BootPoint>(polygon.size() + 1);
        var previous = polygon.getLast();
        for (var point : polygon) {
            double a = previous.coordinate(horizontal);
            double b = point.coordinate(horizontal);
            boolean inside = above ? b >= boundary : b <= boundary;
            if (inside != (above ? a >= boundary : a <= boundary)) {
                double t = (boundary - a) / (b - a);
                out.add(new BootPoint(previous.forward() + (point.forward() - previous.forward()) * t,
                        previous.height() + (point.height() - previous.height()) * t));
            }
            if (inside) out.add(point);
            previous = point;
        }
        return out;
    }

    private static void assertBoot(CitizenRehearsalModelPose pose, double hip, double knee,
            float scale, double x, double y) {
        double lower = hip + knee;
        double unit = scale / 16.0;
        double forward = -(pose.back() + 6 * (Math.sin(hip) + Math.sin(lower))) * unit;
        double center = (12 - pose.down() - 6 * (Math.cos(hip) + Math.cos(lower))) * unit;
        double heel = center - unit * (.38 * Math.cos(lower) - 2.38 * Math.sin(lower));
        double toe = center - unit * (.38 * Math.cos(lower) + 2.38 * Math.sin(lower));
        double edge = Math.min(heel, toe) + .38 * unit;
        assertEquals(x, forward, 1e-5);
        assertEquals(y, edge, .0011, "center=" + center + " angle=" + lower);
    }

    private static void assertSole(CitizenRehearsalModelPose pose, double hip, double knee, double x, double y) {
        double lower = hip + knee;
        double forward = -(pose.back() + 6 * (Math.sin(hip) + Math.sin(lower))) / 16;
        double height = (12 - pose.down() - 6 * (Math.cos(hip) + Math.cos(lower))) / 16;
        assertEquals(x, forward, 1e-6);
        assertEquals(y, height, 1e-6);
    }
}
