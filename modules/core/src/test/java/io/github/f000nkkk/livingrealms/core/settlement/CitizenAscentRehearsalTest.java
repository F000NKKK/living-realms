package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.settlement.CitizenAscentRehearsal.Mode.CLIMB;
import static io.github.f000nkkk.livingrealms.core.settlement.CitizenAscentRehearsal.Mode.STEP;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenAscentRehearsalTest {

    private static final CitizenFootSupport BASE = surface(0, 64, 0, 0);

    private static CitizenFootSupport surface(int x, int y, int z, double offset) {
        return new CitizenFootSupport(new BlockPoint(x, y, z), new BlockPoint(x, offset == 0 ? y - 1 : y, z), offset);
    }

    @Test
    void shortestAdultCanReachAFullBlockAndTallestChildCannot() {
        var tallGenome = new CitizenGenetics.Genome(-1L);
        var shortGenome = new CitizenGenetics.Genome(0L);
        int year = CitizenLifeProfile.DAYS_PER_YEAR;
        var life = new CitizenLifeProfile(CitizenLifeProfile.Sex.FEMALE, 0);
        double adult = 1.8 * CitizenAppearance.derive(shortGenome, life, 20L * year).scale();
        double child = 1.8 * CitizenAppearance.derive(tallGenome, life, 12L * year - 1).scale();
        var upper = surface(1, 65, 0, 0);
        assertEquals(CLIMB, CitizenAscentRehearsal.plan(BASE, upper, adult, 0.51, 0.51).toOptional().orElseThrow().mode());
        assertTrue(CitizenAscentRehearsal.plan(BASE, upper, child, 0.43, 0.43).isNone());
        assertEquals(STEP, CitizenAscentRehearsal.plan(BASE, surface(1, 64, 0, 3.0 / 16),
                child, 0.43, 0.43).toOptional().orElseThrow().mode());
    }

    @Test
    void supportsFractionalHeightIndependentOfBlockTypeAndRejectsUnsafeDirectionAndBody() {
        assertEquals(STEP, CitizenAscentRehearsal.plan(BASE, surface(1, 64, 0, 0.5),
                1.8, 0.6, 0.6).toOptional().orElseThrow().mode());
        assertEquals(CLIMB, CitizenAscentRehearsal.plan(BASE, surface(1, 64, 0, 0.5),
                1.3, 0.43, 0.43).toOptional().orElseThrow().mode());
        for (var target : List.of(surface(0, 64, 0, 0), surface(1, 64, 1, 0),
                surface(1, 65, 0, 1.0 / 16), surface(1, 63, 0, 0))) {
            assertTrue(CitizenAscentRehearsal.plan(BASE, target, 1.8, 0.6, 0.6).isNone());
        }
        for (double invalid : new double[]{0, -0.5, Double.NaN, Double.POSITIVE_INFINITY, 2.01}) {
            assertTrue(CitizenAscentRehearsal.plan(BASE, surface(1, 64, 0, 0), invalid, 0.6, 0.6).isNone());
        }
        assertTrue(CitizenAscentRehearsal.plan(BASE, surface(1, 65, 0, 0), 1.8, 1, 0.6).isNone());
    }

    @Test
    void rejectsInvalidWidthAndDepthAndKeepsHalfBlockStepLimit() {
        var flat = surface(1, 64, 0, 0);
        for (double invalid : new double[]{0, -0.5, Double.NaN, Double.POSITIVE_INFINITY, 1.01}) {
            assertTrue(CitizenAscentRehearsal.plan(BASE, flat, 1.8, invalid, 0.6).isNone());
            assertTrue(CitizenAscentRehearsal.plan(BASE, flat, 1.8, 0.6, invalid).isNone());
        }
        // Even a two-block-tall citizen must climb beyond the half-block step cap.
        var upper = surface(1, 64, 0, 0.625);
        assertEquals(CLIMB, CitizenAscentRehearsal.plan(BASE, upper, 2, 0.6, 0.6)
                .toOptional().orElseThrow().mode());
        assertTrue(CitizenAscentRehearsal.plan(BASE, surface(0, 65, 1, 0), 1.8, 0.6, 1).isNone());
    }

    @Test
    void stepClearanceNeverRequiresGripsAndChecksBothDirections() {
        var plan = CitizenAscentRehearsal.plan(BASE, surface(1, 64, 0, 0.5), 1.8, 0.6, 0.6)
                .toOptional().orElseThrow();
        assertEquals(STEP, plan.mode());
        assertTrue(plan.grasp().isNone());
        var seen = new ArrayList<CitizenFootSupport.Sweep>();
        assertTrue(plan.clears(seen::add, grasp -> fail("step requested grips")));
        assertEquals(4, seen.size());
        for (int i = 0; i < 2; i++) {
            assertEquals(seen.get(i).from(), seen.get(3 - i).to());
            assertEquals(seen.get(i).to(), seen.get(3 - i).from());
        }
    }

    @Test
    void passingTheFirstTreadKeepsOneSoleInContactThroughEachTransfer() {
        for (double rise : new double[]{0, 3.0 / 16, 0.5}) {
            var upper = surface(1, 64, 0, rise);
            checkFootTransfer(BASE, upper);
            checkFootTransfer(upper, BASE);
        }
        var climb = CitizenAscentRehearsal.plan(BASE, surface(1, 65, 0, 0), 1.8, .6, .6)
                .toOptional().orElseThrow();
        assertTrue(climb.stepFeet(.5).isNone());
    }

    private static void checkFootTransfer(CitizenFootSupport start, CitizenFootSupport end) {
        var plan = CitizenAscentRehearsal.plan(start, end, 1.8, .6, .6).toOptional().orElseThrow();
        for (double invalid : new double[]{Double.NaN, -.01, 1.01}) {
            assertTrue(plan.stepFeet(invalid).isNone());
        }
        for (int i = 0; i <= 16; i++) {
            var feet = plan.stepFeet(i / 16.0).toOptional().orElseThrow();
            if (i <= 8) assertEquals(start.feet(), feet.trail());
            if (i >= 8) assertEquals(end.feet(), feet.lead());
            if (i == 0) assertEquals(start.feet(), feet.lead());
            if (i == 16) assertEquals(end.feet(), feet.trail());
            var moving = i < 8 ? feet.lead() : feet.trail();
            if (i % 8 != 0 && moving.x() > 1 && end.feet().y() != start.feet().y()) {
                assertTrue(moving.y() >= Math.max(start.feet().y(), end.feet().y()));
            }
        }
    }

    @Test
    void pelvisStaysWithinLegReachDuringTransferAndRejectsImpossiblePoses() {
        var upper = surface(1, 64, 0, 0.5);
        var plan = CitizenAscentRehearsal.plan(BASE, upper, 1.8, .6, .6).toOptional().orElseThrow();
        assertTrue(plan.walkingPose(-.01, .7).isNone());
        assertTrue(plan.walkingPose(1.01, .7).isNone());
        assertTrue(plan.walkingPose(.5, Double.NaN).isNone());
        assertTrue(plan.walkingPose(.5, 1.01).isNone());
        var climb = CitizenAscentRehearsal.plan(BASE, surface(1, 65, 0, 0), 1.8, .6, .6)
                .toOptional().orElseThrow();
        assertTrue(climb.walkingPose(.5, .7).isNone());
        assertTrue(plan.walkingPose(.5, .2).isNone());
        var start = plan.walkingPose(0, .7).toOptional().orElseThrow();
        var end = plan.walkingPose(1, .7).toOptional().orElseThrow();
        for (int i = 0; i <= 100; i++) {
            var pose = plan.walkingPose(i / 100.0, .7).toOptional().orElseThrow();
            assertEquals(.35, sagittalDistance(pose.hip(), pose.leadKnee()), 1e-10);
            assertEquals(.35, sagittalDistance(pose.feet().lead(), pose.leadKnee()), 1e-10);
            assertEquals(.35, sagittalDistance(pose.hip(), pose.trailKnee()), 1e-10);
            assertEquals(.35, sagittalDistance(pose.feet().trail(), pose.trailKnee()), 1e-10);
            if (i <= 50) assertEquals(start.feet().trail(), pose.feet().trail());
            if (i >= 50) assertEquals(end.feet().lead(), pose.feet().lead());
        }
    }

    private static double sagittalDistance(CitizenFootSupport.Feet from, CitizenFootSupport.Feet to) {
        return Math.hypot(from.x() - to.x(), from.y() - to.y());
    }

    @Test
    void checksEveryMonotoneSwingIntervalAndStopsAtTheFirstBlockedBoot() {
        for (double rise : new double[]{0, 3.0 / 16, 0.5}) {
            var upper = surface(1, 64, 0, rise);
            checkSwing(BASE, upper);
            checkSwing(upper, BASE);
        }
        var plan = CitizenAscentRehearsal.plan(BASE, surface(1, 64, 0, 0.5), 1.8, .6, .6)
                .toOptional().orElseThrow();
        assertFalse(plan.clearsWalkingSwing(0, sweep -> fail("invalid leg length")));
        assertFalse(plan.clearsWalkingSwing(.2, sweep -> true));
        var visits = new AtomicInteger();
        assertFalse(plan.clearsWalkingSwing(.7, sweep -> visits.incrementAndGet() != 3));
        assertEquals(3, visits.get());
    }

    private static void checkSwing(CitizenFootSupport source, CitizenFootSupport target) {
        var plan = CitizenAscentRehearsal.plan(source, target, 1.8, .6, .6).toOptional().orElseThrow();
        var sweeps = new ArrayList<CitizenFootSupport.Sweep>();
        assertTrue(plan.clearsWalkingSwing(.7, sweeps::add));
        assertEquals(8, sweeps.size());
        for (int i = 0; i < sweeps.size(); i++) {
            var sweep = sweeps.get(i);
            for (int j = 0; j <= 10; j++) {
                var pose = plan.walkingPose((i + j / 10.0) / sweeps.size(), .7).toOptional().orElseThrow();
                var sole = i < 4 ? pose.feet().lead() : pose.feet().trail();
                assertBetween(sole.x(), sweep.from().x(), sweep.to().x());
                assertBetween(sole.y(), sweep.from().y(), sweep.to().y());
                assertBetween(sole.z(), sweep.from().z(), sweep.to().z());
            }
        }
    }

    private static void assertBetween(double value, double a, double b) {
        assertTrue(value >= Math.min(a, b) - 1e-10 && value <= Math.max(a, b) + 1e-10);
    }

    @Test
    void localVisualPoseUsesTheSameSolverAndRejectsUnsupportedRises() {
        var nativePose = CitizenAscentRehearsal.plan(BASE, surface(1, 64, 0, .5), 1.8, .6, .6)
                .toOptional().orElseThrow().walkingPose(.5, .76).toOptional().orElseThrow();
        var local = CitizenAscentRehearsal.visualPose(.5, 2.0 / 3, .76).toOptional().orElseThrow();
        assertEquals(nativePose.hip().x() - .5, local.hip().x(), 1e-10);
        assertEquals(nativePose.hip().y() - 64, local.hip().y(), 1e-10);
        var start = CitizenAscentRehearsal.visualPose(.5, 0, .76).toOptional().orElseThrow();
        assertEquals(new CitizenFootSupport.Feet(0, 0, 0), start.feet().trail());
        assertTrue(CitizenAscentRehearsal.visualPose(.5, -.01, .76).isNone());
        assertTrue(CitizenAscentRehearsal.visualPose(.5, 1.01, .76).isNone());
        assertTrue(CitizenAscentRehearsal.visualPose(.51, .5, .76).isNone());
        assertTrue(CitizenAscentRehearsal.visualPose(Double.NaN, .5, .76).isNone());
    }

    @Test
    void sourceApproachChecksEachBootBeforeReachingTheRiser() {
        var plan = CitizenAscentRehearsal.plan(BASE, surface(1, 64, 0, .5), 1.8, .6, .6)
                .toOptional().orElseThrow();
        var seen = new ArrayList<CitizenFootSupport.Sweep>();
        assertTrue(plan.clearsWalkingApproach(.75, seen::add));
        assertEquals(4, seen.size());
        assertEquals(BASE.feet(), seen.getFirst().from());
        assertEquals(plan.walkingPose(0, .75).toOptional().orElseThrow().feet().trail(), seen.getLast().to());
        assertFalse(plan.clearsWalkingApproach(.75, sweep -> false));
        var climb = CitizenAscentRehearsal.plan(BASE, surface(1, 65, 0, 0), 1.8, .6, .6)
                .toOptional().orElseThrow();
        assertFalse(climb.clearsWalkingApproach(.75, sweep -> fail("climb requested a walking approach")));
    }

    @Test
    void liveVisualTransferContinuesToTheDestinationAndChecksTheDeparture() {
        var upper = surface(1, 64, 0, .5);
        var plan = CitizenAscentRehearsal.plan(BASE, upper, 1.8, .6, .6).toOptional().orElseThrow();
        var seen = new ArrayList<CitizenFootSupport.Sweep>();
        assertTrue(plan.clearsWalkingDeparture(.75, seen::add));
        assertEquals(4, seen.size());
        assertEquals(upper.feet(), seen.getLast().to());
        var atRiser = CitizenAscentRehearsal.terrainVisualPose(.5, .5, .75).toOptional().orElseThrow();
        assertEquals(.5, atRiser.feet().lead().y());
        assertEquals(0, atRiser.feet().trail().y());
        var start = CitizenAscentRehearsal.terrainVisualPose(.5, 0, .75).toOptional().orElseThrow();
        var end = CitizenAscentRehearsal.terrainVisualPose(.5, 1, .75).toOptional().orElseThrow();
        assertEquals(start.feet().lead(), start.feet().trail());
        assertEquals(new CitizenFootSupport.Feet(0, 0, 0), start.feet().lead());
        assertEquals(end.feet().lead(), end.feet().trail());
        assertEquals(new CitizenFootSupport.Feet(1, .5, 0), end.feet().lead());
        for (double invalid : new double[]{-.01, 1.01, Double.NaN}) {
            assertTrue(CitizenAscentRehearsal.terrainVisualPose(.5, invalid, .75).isNone());
        }
        assertTrue(CitizenAscentRehearsal.terrainVisualPose(.51, .5, .75).isNone());
        var climb = CitizenAscentRehearsal.plan(BASE, surface(1, 65, 0, 0), 1.8, .6, .6)
                .toOptional().orElseThrow();
        assertFalse(climb.clearsWalkingDeparture(.75, sweep -> fail("climb requested a walking departure")));
    }

    @Test
    void stagedTreadBlendsContactsAndPreservesPlantedFeetThroughoutTheTransfer() {
        assertStagedContacts(.675, new double[]{.16, .14, .12});
        assertStagedContacts(.75, new double[]{.16, .11, .06});
        assertStagedContacts(.3525, new double[]{.25});
    }

    private static void assertStagedContacts(double length, double[] rearContacts) {
        double[] rises = {3.0 / 16, 11.0 / 32, .5};
        for (int index = 0; index < rearContacts.length; index++) {
            double rise = rises[index];
            double rear = rearContacts[index];
            var source = new CitizenFootSupport.Feet(0, 0, 0);
            var target = new CitizenFootSupport.Feet(1, rise, 0);
            for (int sample = 0; sample <= 100; sample++) {
                double progress = sample / 100.0;
                var pose = terrainPose(rise, progress, length);
                var feet = pose.feet();
                assertEquals(length / 2, sagittalDistance(pose.hip(), pose.leadKnee()), 1e-10);
                assertEquals(length / 2, sagittalDistance(feet.lead(), pose.leadKnee()), 1e-10);
                assertEquals(length / 2, sagittalDistance(pose.hip(), pose.trailKnee()), 1e-10);
                assertEquals(length / 2, sagittalDistance(feet.trail(), pose.trailKnee()), 1e-10);
                if (progress >= .25 && progress <= .5) {
                    assertEquals(rear, feet.trail().x(), 1e-10);
                    assertEquals(0, feet.trail().y());
                }
                if (progress >= .5 && progress <= .75) {
                    assertEquals(.65, feet.lead().x(), 1e-10);
                    assertEquals(rise, feet.lead().y());
                }
                if (sample == 0) {
                    assertEquals(source, feet.lead());
                    assertEquals(source, feet.trail());
                }
                if (sample == 100) {
                    assertEquals(target, feet.lead());
                    assertEquals(target, feet.trail());
                }
            }
            var lifted = terrainPose(rise, .375, length);
            assertTrue(lifted.feet().lead().x() > rear);
            assertTrue(lifted.feet().lead().x() < .65);
            assertTrue(lifted.feet().lead().y() > rise);
        }
        if (rearContacts.length == rises.length) {
            var midpoint = terrainPose(.5, .5, length);
            assertEquals(length == .75 ? .195 : .225, midpoint.hip().x(), 1e-10);
        }
    }

    @Test
    void visualTreadFallbackAndReachBoundariesRetainDistinctContactsAndSwingCurves() {
        double length = .75;
        double low = 3.0 / 16;
        assertEquals(.34, terrainPose(Math.nextDown(low), .25, length).feet().trail().x(), 1e-10);
        assertEquals(.16, terrainPose(low, .25, length).feet().trail().x(), 1e-10);
        for (double rise : new double[]{0, -.5, .125}) {
            var approach = terrainPose(rise, .25, length);
            var center = terrainPose(rise, .5, length);
            var departure = terrainPose(rise, .875, length);
            assertEquals(.34, approach.feet().lead().x(), 1e-10);
            assertEquals(.34, center.feet().trail().x(), 1e-10);
            assertEquals(.66, center.feet().lead().x(), 1e-10);
            assertEquals(rise, center.feet().lead().y());
            assertEquals(1, departure.feet().lead().x(), 1e-10);
            assertEquals(.66, departure.feet().trail().x(), 1e-10);
        }

        double shortLeg = .6;
        double stagedLimit = shortLeg * .82;
        assertTrue(terrainPose(stagedLimit, .25, shortLeg).feet().trail().x() < .16);
        assertEquals(.34, terrainPose(Math.nextUp(stagedLimit), .25, shortLeg).feet().trail().x(), 1e-10);
        double tallLimit = shortLeg * .83;
        assertTrue(terrainPose(tallLimit, .375, shortLeg).feet().lead().x() > .34);
        assertEquals(.34, terrainPose(Math.nextUp(tallLimit), .375, shortLeg).feet().lead().x(), 1e-10);

        double tinyLeg = .3;
        double overlapStart = .55 * tinyLeg;
        assertEquals(.34, terrainPose(overlapStart, .375, tinyLeg).feet().lead().x(), 1e-10);
        assertTrue(terrainPose(Math.nextUp(overlapStart), .375, tinyLeg).feet().lead().x() > .34);
        assertTrue(CitizenAscentRehearsal.terrainVisualPose(.5, .5, .1).isNone());
    }

    private static CitizenAscentRehearsal.StepPose terrainPose(double rise, double progress, double length) {
        return CitizenAscentRehearsal.terrainVisualPose(rise, progress, length).toOptional().orElseThrow();
    }

    @Test
    void eachCardinalLedgeHasTwoGripsAndDistinctApproachLiftAndPullPhases() {
        for (var target : List.of(surface(1, 65, 0, 0), surface(-1, 65, 0, 0),
                surface(0, 65, 1, 0), surface(0, 65, -1, 0))) {
            var plan = CitizenAscentRehearsal.plan(BASE, target, 1.8, 0.6, 0.6).toOptional().orElseThrow();
            var phases = plan.sweeps();
            assertEquals(3, phases.size());
            assertEquals(BASE.feet(), phases.getFirst().from());
            assertEquals(target.feet(), phases.getLast().to());
            assertEquals(phases.get(0).to(), phases.get(1).from());
            assertEquals(phases.get(1).to(), phases.get(2).from());
            assertEquals(64, phases.get(0).to().y());
            assertEquals(65, phases.get(1).to().y());
            assertEquals(phases.get(1).from().x(), phases.get(1).to().x());
            assertEquals(phases.get(1).from().z(), phases.get(1).to().z());
            var grasp = plan.grasp().toOptional().orElseThrow();
            assertNotEquals(grasp.left(), grasp.right());
            for (var hand : List.of(grasp.left(), grasp.right())) {
                assertEquals(65, hand.y());
                assertEquals(target.cell().x(), (int) Math.floor(hand.x()));
                assertEquals(target.cell().z(), (int) Math.floor(hand.z()));
            }
        }
    }

    @Test
    void failedGripsAndAnyForwardOrReverseSweepBlockWithoutGrantingMovement() {
        var plan = CitizenAscentRehearsal.plan(BASE, surface(1, 65, 0, 0), 1.8, 0.6, 0.6)
                .toOptional().orElseThrow();
        assertFalse(plan.clears(s -> fail("body checked without a viable ledge"), g -> false));
        var seen = new ArrayList<CitizenFootSupport.Sweep>();
        assertTrue(plan.clears(seen::add, g -> true));
        assertEquals(6, seen.size());
        for (int i = 0; i < 3; i++) {
            assertEquals(seen.get(i).from(), seen.get(5 - i).to());
            assertEquals(seen.get(i).to(), seen.get(5 - i).from());
        }
        for (int collision = 1; collision <= 6; collision++) {
            var calls = new AtomicInteger();
            int blocked = collision;
            assertFalse(plan.clears(s -> calls.incrementAndGet() != blocked, g -> true));
            assertEquals(blocked, calls.get());
        }
    }
}
