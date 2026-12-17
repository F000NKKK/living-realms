package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations.NativeOutcome;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StarterBuildStallTest {
    @Test
    void committedArrivalWaitsForProjectionThenReusesTheSameStand() {
        var goal = new BlockPoint(4, 92, 4);
        var logical = some(goal);
        var nativeReady = new java.util.concurrent.atomic.AtomicBoolean(false);
        var observations = new java.util.ArrayList<BlockPoint>();
        java.util.function.Predicate<BlockPoint> live = point -> {
            observations.add(point);
            return nativeReady.get();
        };
        assertEquals(StarterBuildStall.TravelArrival.WAIT_FOR_PROJECTION,
                StarterBuildStall.arrival(goal, logical, live));
        nativeReady.set(true);
        assertEquals(StarterBuildStall.TravelArrival.REACHED,
                StarterBuildStall.arrival(goal, logical, live));
        assertEquals(List.of(goal, goal), observations, "do not replace the authored stance during reconciliation");
    }

    @Test
    void missingLogicalRestWaitsButAuthoritativelyDifferentRestRejectsOnlyTheRoute() {
        var goal = new BlockPoint(4, 92, 4);
        var interrupted = new BlockPoint(4, 92, 3);
        java.util.function.Predicate<BlockPoint> noNativeRead = point -> {
            throw new AssertionError("no native read without matching logical rest");
        };
        assertEquals(StarterBuildStall.TravelArrival.WAIT_FOR_PROJECTION,
                StarterBuildStall.arrival(goal,
                        none(), noNativeRead));
        assertEquals(StarterBuildStall.TravelArrival.UNREACHED,
                StarterBuildStall.arrival(goal,
                        some(interrupted), noNativeRead));
    }

    @Test
    void blockedWallStanceSelectsAnAlternativeForTheSameUncommittedBlock() {
        var route = new StarterBuildStall.PlacementApproach();
        var target = new BlockPoint(4, 91, 6);
        var authored = new BlockPoint(4, 92, 4);
        var from = new BlockPoint(6, 91, 4);
        var alternate = new BlockPoint(3, 91, 5);
        var lower = new BlockPoint(4, 90, 5);
        assertEquals(authored, route.stance(authored));
        route.reject(authored);
        assertEquals(null, route.stance(authored));
        assertEquals(alternate, route.choose(target, authored, from,
                java.util.Set.of(authored, alternate, lower)::contains));
        route.reject(alternate);
        assertEquals(lower, route.choose(target, authored, from,
                java.util.Set.of(authored, alternate, lower)::contains));
        route.reject(lower);
        assertEquals(null, route.choose(target, authored, from, _ -> false));
        assertEquals(authored, route.choose(target, authored, from, authored::equals), "retry after terrain changed");
        route.placed();
        assertEquals(authored, route.stance(authored));
    }

    @Test
    void alternateApproachPrefersTheResidentCurrentSafeStand() {
        var route = new StarterBuildStall.PlacementApproach();
        var target = new BlockPoint(4, 91, 6);
        var authored = new BlockPoint(4, 92, 4);
        var current = new BlockPoint(3, 91, 5);
        route.reject(authored);
        assertEquals(current, route.choose(target, authored, current, current::equals));
        assertEquals(current, route.stance(authored));
    }

    @Test
    void initialApproachKeepsAUsableCurrentStandAndFallsBackAfterRefusal() {
        var route = new StarterBuildStall.PlacementApproach();
        var target = new BlockPoint(4, 91, 6);
        var authored = new BlockPoint(4, 92, 4);
        var current = new BlockPoint(3, 91, 5);
        assertTrue(route.canPreferCurrent(authored, current));
        assertEquals(authored, route.preferCurrent(authored, current, _ -> false));
        assertEquals(current, route.preferCurrent(authored, current, current::equals));
        assertFalse(route.canPreferCurrent(authored, current));
        assertEquals(current, route.stance(authored), "keep the stand while proving retreat");
        route.reject(current);
        assertEquals(null, route.preferCurrent(authored, current, current::equals));
        assertEquals(authored, route.choose(target, authored, current, _ -> true));
        route.placed();
        assertFalse(route.canPreferCurrent(authored, authored));
        assertEquals(authored, route.preferCurrent(authored, authored, _ -> {
            throw new AssertionError("no extra terrain read at the planned stand");
        }));
    }

    @Test
    void repairApproachRotatesBetweenReachableStancesAndRechecksAfterTerrainChanges() {
        var route = new StarterBuildStall.RepairApproach();
        var missing = new BlockPoint(-16, 64, 15);
        var original = new BlockPoint(-16, 65, 16);
        var blocked = new BlockPoint(-17, 65, 15);
        var alternate = new BlockPoint(-15, 65, 15);
        var resident = new BlockPoint(-21, 65, 15);
        var available = java.util.Set.of(original, alternate);
        assertEquals(original, route.next(missing, original, resident, available::contains));
        assertEquals(alternate, route.next(missing, original, resident, available::contains));
        assertEquals(blocked, route.next(missing, original, resident, blocked::equals), "revisit newly clear terrain");
        assertEquals(null, route.next(missing, original, blocked, blocked::equals), "do not walk to the current stance");
        route.repaired();
        assertEquals(original, route.next(missing, original, resident, available::contains));
    }

    @Test
    void repairApproachDoesNotWrapWorldCoordinatesOrChoosePointsOutsideWorkReach() {
        var route = new StarterBuildStall.RepairApproach();
        var missing = new BlockPoint(Integer.MIN_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
        var tooFar = new BlockPoint(Integer.MAX_VALUE, 0, 0);
        var checked = new java.util.HashSet<BlockPoint>();
        assertEquals(null, route.next(missing, tooFar, tooFar, point -> {
            assertTrue(StarterBuildStall.RepairApproach.reach(point, missing));
            assertTrue(point.x() < 0 && point.y() > 0 && point.z() > 0);
            assertTrue(checked.add(point), "one pass examines each legal candidate once");
            return false;
        }));
        assertFalse(checked.isEmpty());
    }

    @Test
    void retriesAnAdmittedIntentWithoutRewritingTheJournalAndNeverRetriesUncertainWrites() {
        var gate = new StarterBuildStall.WriteGate();
        assertFalse(gate.ready());
        assertThrows(IllegalStateException.class, gate::enter);
        gate.saving();
        assertThrows(IllegalStateException.class, gate::saving);
        gate.confirmed();
        for (int i = 0; i < 3; i++) {
            assertTrue(gate.ready());
            assertThrows(IllegalStateException.class, gate::saving);
            gate.enter();
            assertFalse(gate.ready());
            assertThrows(IllegalStateException.class, gate::enter);
            gate.outcome(NativeOutcome.NO_EFFECT);
        }
        gate.enter();
        gate.outcome(NativeOutcome.APPLIED);
        assertFalse(gate.ready());
        gate.saving();
        gate.confirmed();
        gate.enter();
        gate.outcome(NativeOutcome.UNCERTAIN);
        assertFalse(gate.ready());
        assertThrows(IllegalStateException.class, gate::enter);
        assertThrows(IllegalStateException.class, gate::saving);
    }

    @Test
    void repeatedObstructionsOnlySuppressDuplicateFeedbackAndKeepAnAdmittedIntentReady() {
        var stall = new StarterBuildStall();
        var gate = new StarterBuildStall.WriteGate();
        gate.saving();
        gate.confirmed();
        for (var obstruction : StarterBuildStall.Obstruction.values()) {
            assertTrue(stall.firstNotice(obstruction));
            for (int attempt = 0; attempt < 500; attempt++) {
                assertFalse(stall.firstNotice(obstruction));
                assertTrue(gate.ready(), "terrain retries cannot retire the accepted intent");
            }
        }
        gate.enter();
        gate.outcome(NativeOutcome.APPLIED);
        assertFalse(gate.ready());
    }

    @Test
    void canSupersedeOnlyAReadyDebitAndNeverAnUncertainWrite() {
        var gate = new StarterBuildStall.WriteGate();
        assertThrows(IllegalStateException.class, gate::superseding);
        gate.saving();
        assertThrows(IllegalStateException.class, gate::superseding);
        gate.confirmed();
        gate.enter();
        assertThrows(IllegalStateException.class, gate::superseding);
        gate.outcome(NativeOutcome.NO_EFFECT);
        gate.superseding();
        assertFalse(gate.ready());
        gate.confirmed();
        gate.enter();
        gate.outcome(NativeOutcome.UNCERTAIN);
        assertThrows(IllegalStateException.class, gate::superseding);
    }

    @Test
    void blockedIntermediateWaypointFallsBackToTheActualRefuge() {
        var start = new BlockPoint(1, 64, 1);
        var blocked = new BlockPoint(2, 64, 1);
        var refuge = new BlockPoint(3, 64, 1);
        var route = new StarterBuildStall.ReturnRoute();
        route.planned(List.of(start, blocked, refuge));

        assertEquals(blocked, route.destination(start, refuge));
        assertEquals(refuge, route.destination(blocked, refuge));
        route.rejected(blocked, refuge);
        assertEquals(refuge, route.destination(start, refuge), "must not retry the obsolete waypoint");
        route.rejected(refuge, refuge);
        assertEquals(refuge, route.destination(start, refuge));
    }

    @Test
    void leavingThePlannedCorridorDoesNotMakeTheBuilderWalkBackToAnOldPoint() {
        var start = new BlockPoint(1, 64, 1);
        var next = new BlockPoint(2, 64, 1);
        var refuge = new BlockPoint(3, 64, 1);
        var detour = new BlockPoint(1, 64, 2);
        var route = new StarterBuildStall.ReturnRoute();
        route.planned(List.of(start, next, refuge));

        assertEquals(refuge, route.destination(detour, refuge));
        assertEquals(refuge, route.destination(refuge, refuge));
    }
    @Test
    void skipsBlockedWaypointsWithoutDiscardingTheRestOfALongCorridor() {
        var start = new BlockPoint(1, 64, 1);
        var blocked = new BlockPoint(2, 64, 1);
        var around = new BlockPoint(3, 64, 1);
        var rejoin = new BlockPoint(4, 64, 1);
        var refuge = new BlockPoint(20, 64, 1);
        var route = new StarterBuildStall.ReturnRoute();
        route.planned(List.of(start, blocked, around, rejoin, refuge));

        route.rejected(blocked, refuge);
        assertEquals(around, route.destination(start, refuge));
        route.rejected(around, refuge);
        assertEquals(rejoin, route.destination(start, refuge));
        assertEquals(rejoin, route.destination(new BlockPoint(1, 64, 2), refuge));
        assertEquals(refuge, route.destination(rejoin, refuge));
    }

    @Test
    void journaledPlacementCanChangeStandOnlyWithFreshRetreatBeforeMutation() {
        var gate = new StarterBuildStall.WriteGate();
        var current = new BlockPoint(3, 91, 5);
        var old = new BlockPoint(4, 92, 4);
        var refuge = new BlockPoint(3, 91, 6);
        gate.saving();
        assertTrue(gate.alternateWitness(current, point -> { throw new AssertionError(); },
                point -> { throw new AssertionError(); }).isEmpty());
        gate.confirmed();
        assertTrue(gate.alternateWitness(current, point -> false,
                point -> { throw new AssertionError(); }).isEmpty());
        assertTrue(gate.alternateWitness(current, point -> true, point -> List.of()).isEmpty());
        assertTrue(gate.alternateWitness(current, point -> true, point -> List.of(old, refuge)).isEmpty());
        var corridor = new java.util.ArrayList<>(List.of(current, refuge));
        var verified = gate.alternateWitness(current, current::equals, point -> corridor);
        corridor.clear();
        assertEquals(List.of(current, refuge), verified);
        assertTrue(gate.ready());
        gate.enter();
        assertTrue(gate.alternateWitness(current, point -> { throw new AssertionError(); },
                point -> { throw new AssertionError(); }).isEmpty());
        gate.outcome(NativeOutcome.NO_EFFECT);
        assertEquals(verified, gate.alternateWitness(current, current::equals, point -> verified));
        gate.enter();
        gate.outcome(NativeOutcome.UNCERTAIN);
        assertTrue(gate.alternateWitness(current, point -> { throw new AssertionError(); },
                point -> { throw new AssertionError(); }).isEmpty());
    }

    @Test
    void leaseRenewalRequiresEligibilityNeverShortensAndSaturatesAtLongLimit() {
        assertEquals(500L, StarterBuildStall.extendLease(500L, 900L, 100L, false),
                "an invalid quarry or satisfied demand must not renew the order");
        assertEquals(1_000L, StarterBuildStall.extendLease(500L, 900L, 100L, true));
        assertEquals(1_500L, StarterBuildStall.extendLease(1_500L, 900L, 100L, true),
                "a renewal cannot shorten an already longer lease");
        assertEquals(Long.MAX_VALUE,
                StarterBuildStall.extendLease(0L, Long.MAX_VALUE - 5L, 10L, true),
                "monotonic tick arithmetic must not wrap into an immediately expired lease");
        assertEquals(Long.MAX_VALUE,
                StarterBuildStall.extendLease(Long.MAX_VALUE - 1L, Long.MAX_VALUE, 100L, true));
        assertThrows(IllegalArgumentException.class,
                () -> StarterBuildStall.extendLease(0L, 0L, 0L, true));
        assertThrows(IllegalArgumentException.class,
                () -> StarterBuildStall.extendLease(0L, 0L, -1L, true));
    }
}
