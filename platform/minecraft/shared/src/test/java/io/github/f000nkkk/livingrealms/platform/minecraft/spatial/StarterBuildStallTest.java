package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.List;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterWorkReservations.NativeOutcome;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StarterBuildStallTest {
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
    void leavesTimeForTemporaryObstructionButCannotRetryForever() {
        var stall = new StarterBuildStall();
        for (int attempt = 1; attempt < StarterBuildStall.MAX_ATTEMPTS; attempt++) {
            assertFalse(stall.exhausted(), "premature halt at " + attempt);
        }
        assertTrue(stall.exhausted());
        assertTrue(stall.exhausted());
    }

    @Test
    void actualProgressGrantsTheNextPlacementAFreshWindow() {
        var stall = new StarterBuildStall();
        for (int leg = 0; leg < 3; leg++) {
            for (int attempt = 1; attempt < StarterBuildStall.MAX_ATTEMPTS; attempt++) {
                assertFalse(stall.exhausted());
            }
            stall.progressed();
        }
        for (int attempt = 1; attempt < StarterBuildStall.MAX_ATTEMPTS; attempt++) {
            assertFalse(stall.exhausted());
        }
        assertTrue(stall.exhausted());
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
}
