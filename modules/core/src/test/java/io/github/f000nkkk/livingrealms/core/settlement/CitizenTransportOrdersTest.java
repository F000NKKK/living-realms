package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Priority.*;
import static io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders.Phase.*;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenTransportOrdersTest {
    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId OTHER = new NamespacedId("test", "other");
    private static final NamespacedId WHEAT = new NamespacedId("test", "wheat");
    private static final NamespacedId STONE = new NamespacedId("test", "stone");
    private static UUID id(int n) { return new UUID(0, n); }
    private static BlockPoint point(int x) { return new BlockPoint(x, 64, 0); }

    private static CitizenTransportOrders.Order order(int n, int from, int to,
            CitizenTransportOrders.Priority priority) {
        return new CitizenTransportOrders.Order(id(n), id(10), id(100), WORLD, point(from), point(to), WHEAT, 3, priority);
    }

    @Test
    void validatesRequestAndBoundsQueueWithStablePriority() {
        assertThrows(IllegalArgumentException.class, () -> order(1, 0, 0, NORMAL));
        for (int count : new int[]{0, -1}) {
            assertThrows(IllegalArgumentException.class, () -> new CitizenTransportOrders.Order(
                    id(1), id(10), id(100), WORLD, point(0), point(1), WHEAT, count, NORMAL));
        }
        var orders = new CitizenTransportOrders(new ScopedWorkQuota.Limits(32, 32, 32, 1));
        var low = order(1, 0, 1, LOW);
        var high = order(2, 2, 3, URGENT);
        var normal = order(3, 4, 5, NORMAL);
        var secondHigh = order(4, 6, 7, URGENT);
        assertTrue(orders.submit(low));
        assertTrue(orders.submit(high));
        assertFalse(orders.submit(high));
        assertTrue(orders.submit(normal));
        assertTrue(orders.submit(secondHigh));
        var pending = orders.pending();
        assertEquals(List.of(high, secondHigh, normal, low), pending);
        assertThrows(UnsupportedOperationException.class, pending::clear);
        assertTrue(orders.assign(high.id(), id(90), 3, 3, 3).isPresent());
        assertEquals(List.of(secondHigh, normal, low), orders.pending());
        for (int n = 5; n <= 32; n++)
            assertTrue(orders.submit(order(n, 2*n, 2*n+1, LOW)));
        assertFalse(orders.submit(order(33, 80, 81, LOW)));
        assertEquals(4, pending.size());
        var queued = orders.current(low.id()).orElseThrow();
        assertTrue(orders.cancelQueued(queued));
        assertFalse(orders.cancelQueued(queued));
        assertTrue(orders.submit(order(33, 80, 81, LOW)));
    }

    @Test
    void dispatchRotatesPrioritiesAndRejectsStaleQueuedCapabilities() {
        var orders = new CitizenTransportOrders();
        var urgent = order(1, 0, 1, URGENT);
        var second = order(2, 2, 3, URGENT);
        var normal = order(3, 4, 5, NORMAL);
        var low = order(4, 6, 7, LOW);
        for (var candidate : List.of(urgent, second, normal, low)) assertTrue(orders.submit(candidate));
        var proposed = orders.nextDispatchCandidate().orElseThrow();
        assertEquals(urgent, proposed.order());
        assertEquals(normal, orders.nextDispatchCandidate().orElseThrow().order());
        assertEquals(second, orders.nextDispatchCandidate().orElseThrow().order());
        assertEquals(low, orders.nextDispatchCandidate().orElseThrow().order());
        var assigned = orders.assign(proposed, id(90), 3, 3, 3).orElseThrow();
        assertTrue(orders.interrupt(assigned));
        assertTrue(orders.assign(proposed, id(91), 3, 3, 3).isEmpty());
        var fresh = orders.current(urgent.id()).orElseThrow();
        assertNotSame(proposed, fresh);
        assertTrue(orders.cancelQueued(fresh));
        assertTrue(orders.submit(urgent));
        assertTrue(orders.assign(fresh, id(91), 3, 3, 3).isEmpty());
        var restored = CitizenTransportOrders.restore(orders.limits(), orders.snapshot()).orElseThrow();
        assertEquals(second, restored.nextDispatchCandidate().orElseThrow().order());
        assertEquals(normal, restored.nextDispatchCandidate().orElseThrow().order());
        assertEquals(urgent, restored.nextDispatchCandidate().orElseThrow().order());
        assertEquals(low, restored.nextDispatchCandidate().orElseThrow().order());
        assertTrue(new CitizenTransportOrders().nextDispatchCandidate().isEmpty());
    }

    @Test
    void orphanEligibilityRequiresCompleteColdScanAndNeverOverridesAssignedCustody() {
        var source = new CitizenTransportOrders();
        var a = order(1, 0, 1, NORMAL);
        var b = order(2, 2, 3, NORMAL);
        assertTrue(source.submit(a));
        assertTrue(source.submit(b));
        source.assign(b.id(), id(90), 3, 3, 3).orElseThrow();
        var rows = source.snapshot();
        assertFalse(source.coldOrphanEligible(id(999)));
        var plain = CitizenTransportOrders.restore(source.limits(), rows).orElseThrow();
        assertFalse(plain.coldOrphanEligible(a.id()));
        var cold = CitizenTransportOrders.restoreReconciled(source.limits(), rows).orElseThrow();
        assertTrue(cold.coldOrphanEligible(a.id()));
        assertTrue(cold.coldOrphanEligible(id(999)));
        assertFalse(cold.coldOrphanEligible(b.id()));
        cold.assign(a.id(), id(91), 3, 3, 3).orElseThrow();
        assertFalse(cold.coldOrphanEligible(a.id()));
    }

    @Test
    void onlyReconciledUnstartedRowsCanRequeueAndKeepColdEvidenceAcrossCheckpoint() {
        var source = new CitizenTransportOrders();
        var a = order(1, 0, 1, NORMAL);
        var b = order(2, 2, 3, NORMAL);
        assertTrue(source.submit(a));
        assertTrue(source.submit(b));
        var one = source.assign(a.id(), id(90), 3, 3, 3).orElseThrow();
        var two = source.assign(b.id(), id(91), 3, 3, 3).orElseThrow();
        assertTrue(source.abandonPublication(source.holdPublication(two, CitizenTransportOrders.Transfer.PICKUP).orElseThrow()));
        var rows = source.snapshot();
        var plain = CitizenTransportOrders.restore(source.limits(), rows).orElseThrow();
        assertTrue(plain.nextUnstartedCandidate().isEmpty());
        assertFalse(plain.requeueUnstarted(plain.current(a.id()).orElseThrow()));
        var cold = CitizenTransportOrders.restoreReconciled(source.limits(), rows).orElseThrow();
        var ticket = cold.nextUnstartedCandidate().orElseThrow();
        assertEquals(UNCERTAIN, ticket.phase());
        assertTrue(cold.ownsWorker(id(90)));
        assertFalse(cold.transferReady(ticket));
        assertFalse(cold.requeueUnstarted(one));
        assertEquals(TO_SOURCE, cold.snapshot().stream().filter(row -> row.order().equals(a)).findFirst().orElseThrow().phase());
        assertEquals(b, cold.nextReviewCandidate().orElseThrow().order());
        assertTrue(cold.requeueUnstarted(ticket));
        assertFalse(cold.requeueUnstarted(ticket));
        assertFalse(cold.ownsWorker(id(90)));
        assertTrue(cold.ownsWorker(id(91)));
        assertEquals(QUEUED, cold.current(a.id()).orElseThrow().phase());
        assertTrue(cold.nextUnstartedCandidate().isEmpty());
    }

    @Test
    void recoveryAndCarryingIndexesRotateWithoutRevivingStaleTickets() {
        var orders = new CitizenTransportOrders();
        var a = order(1, 0, 1, NORMAL);
        var b = order(2, 2, 3, NORMAL);
        assertTrue(orders.submit(a));
        assertTrue(orders.submit(b));
        var one = orders.assign(a.id(), id(90), 3, 3, 3).orElseThrow();
        var two = orders.assign(b.id(), id(91), 3, 3, 3).orElseThrow();
        var publication = orders.holdPublication(one, CitizenTransportOrders.Transfer.PICKUP).orElseThrow();
        assertTrue(orders.abandonPublication(publication));
        assertTrue(orders.uncertain(two));
        var uncertain = orders.nextReviewCandidate().orElseThrow();
        assertEquals(a, uncertain.order());
        assertEquals(b, orders.nextReviewCandidate().orElseThrow().order());
        assertSame(uncertain, orders.nextReviewCandidate().orElseThrow());
        var selection = orders.recoverySelection(uncertain).orElseThrow();
        var carrying = orders.recoverConfirmedPickup(uncertain, selection).orElseThrow();
        assertEquals(b, orders.nextReviewCandidate().orElseThrow().order());
        assertTrue(orders.recoverConfirmedPickup(uncertain, selection).isEmpty());
        for (int i = 0; i < 4; i++) {
            var probe = orders.nextCarryingProbe(3).orElseThrow();
            assertSame(carrying, probe.ticket());
            assertEquals(i % 3, probe.variant());
        }
        assertTrue(orders.interrupt(carrying));
        assertTrue(orders.nextCarryingProbe(3).isEmpty());
    }

    @Test
    void queuedAdmissionSignalTracksAssignmentRequeueAndCancellation() {
        var orders = new CitizenTransportOrders();
        assertFalse(orders.hasQueued());
        var order = order(1, 0, 1, NORMAL);
        assertTrue(orders.submit(order));
        assertTrue(orders.hasQueued());
        var ticket = orders.assign(order.id(), id(90), 3, 3, 3).orElseThrow();
        assertFalse(orders.hasQueued());
        assertTrue(orders.interrupt(ticket));
        assertTrue(orders.hasQueued());
        assertTrue(orders.cancelQueued(orders.current(order.id()).orElseThrow()));
        assertFalse(orders.hasQueued());
    }

    @Test
    void dispatchProbesRotateEachOrderIndependentlyThroughEveryResidentAndVariant() {
        var orders = new CitizenTransportOrders();
        var a = order(1, 0, 1, NORMAL);
        var b = order(2, 2, 3, NORMAL);
        assertTrue(orders.submit(a));
        assertTrue(orders.submit(b));
        assertTrue(orders.nextDispatchProbe(0, 2).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> orders.nextDispatchProbe(3, 0));
        long revision = orders.checkpointAfter(-1).orElseThrow().revision();
        for (int i = 0; i < 7; i++) {
            for (var order : List.of(a, b)) {
                var probe = orders.nextDispatchProbe(3, 2).orElseThrow();
                assertEquals(order, probe.queued().order());
                assertEquals(i % 3, probe.residentIndex());
                assertEquals(i % 6 / 3, probe.variant());
            }
        }
        assertTrue(orders.checkpointAfter(revision).isEmpty());
    }

    @Test
    void dispatchProbeCursorResetsAfterAssignmentAndRequeueOrIdReuse() {
        var orders = new CitizenTransportOrders();
        var order = order(1, 0, 1, NORMAL);
        assertTrue(orders.submit(order));
        var first = orders.nextDispatchProbe(4, 3).orElseThrow();
        assertEquals(1, orders.nextDispatchProbe(4, 3).orElseThrow().residentIndex());
        var assigned = orders.assign(first.queued(), id(90), 3, 3, 3).orElseThrow();
        assertTrue(orders.interrupt(assigned));
        var retry = orders.nextDispatchProbe(4, 3).orElseThrow();
        assertNotSame(first.queued(), retry.queued());
        assertEquals(0, retry.residentIndex());
        assertEquals(0, retry.variant());
        assertTrue(orders.cancelQueued(retry.queued()));
        assertTrue(orders.submit(order));
        assertEquals(0, orders.nextDispatchProbe(4, 3).orElseThrow().residentIndex());
        var restored = CitizenTransportOrders.restore(orders.limits(), orders.snapshot()).orElseThrow();
        assertEquals(0, restored.nextDispatchProbe(4, 3).orElseThrow().residentIndex());
    }

    @Test
    void multiStackOrdersRequireActualCarrierCapacityAndCompleteConfirmation() {
        var orders = new CitizenTransportOrders();
        var order = new CitizenTransportOrders.Order(id(1), id(10), id(100), WORLD,
                point(0), point(1), WHEAT, 180, NORMAL);
        assertTrue(orders.submit(order));
        assertTrue(orders.assign(order.id(), id(90), 200, 200, 179).isEmpty());
        assertTrue(orders.assign(order.id(), id(90), 179, 200, 200).isEmpty());
        assertTrue(orders.assign(order.id(), id(90), 200, 179, 200).isEmpty());
        var ticket = orders.assign(order.id(), id(90), 200, 200, 192).orElseThrow();
        assertTrue(orders.pickedUp(ticket, 64).isEmpty());
        var carrying = orders.pickedUp(ticket, 180).orElseThrow();
        assertFalse(orders.deposited(carrying, 128));
        assertTrue(orders.deposited(carrying, 180));
    }

    @Test
    void localQueuesAndFourLevelQuotasAllowIndependentSettlements() {
        var limits = new ScopedWorkQuota.Limits(4, 2, 1, 1);
        var orders = new CitizenTransportOrders(limits);
        var a = order(1, 0, 1, NORMAL);
        var b = new CitizenTransportOrders.Order(id(2), id(10), id(101), WORLD,
                point(2), point(3), WHEAT, 3, URGENT);
        var c = new CitizenTransportOrders.Order(id(3), id(11), id(102), WORLD,
                point(4), point(5), WHEAT, 3, NORMAL);
        assertTrue(orders.submit(a));
        assertFalse(orders.submit(order(4, 6, 7, LOW)));
        assertTrue(orders.submit(b));
        assertFalse(orders.submit(new CitizenTransportOrders.Order(id(5), id(10), id(103), WORLD,
                point(8), point(9), WHEAT, 3, NORMAL)));
        assertTrue(orders.submit(c));
        var local = new ScopedWorkQuota.Scope(id(10), id(100));
        assertEquals(List.of(a), orders.pending(local));
        assertTrue(orders.pending(new ScopedWorkQuota.Scope(id(99), id(999))).isEmpty());
        var first = orders.assign(a.id(), id(90), 3, 3, 3).orElseThrow();
        assertTrue(orders.pending(local).isEmpty());
        assertTrue(orders.assign(b.id(), id(91), 3, 3, 3).isPresent());
        assertTrue(orders.assign(c.id(), id(92), 3, 3, 3).isPresent());
        assertTrue(orders.interrupt(first));
        assertEquals(List.of(a), orders.pending(local));
        assertTrue(orders.cancelQueued(orders.current(a.id()).orElseThrow()));
        assertTrue(orders.pending(local).isEmpty());
        assertTrue(orders.submit(order(4, 6, 7, LOW)));
        var independent = new CitizenTransportOrders(limits);
        assertTrue(independent.submit(a));
        assertTrue(independent.assign(a.id(), id(90), 3, 3, 3).isPresent());
    }

    @Test
    void reservesBothPhysicalEndpointsAcrossResourcesAndSettlements() {
        var orders = new CitizenTransportOrders();
        var a = order(1, 0, 1, NORMAL);
        var sourceConflict = order(2, 0, 2, NORMAL);
        var destinationConflict = new CitizenTransportOrders.Order(id(3), id(11), id(101), WORLD,
                point(3), point(1), STONE, 3, NORMAL);
        var reversed = order(4, 1, 0, NORMAL);
        var free = order(5, 5, 6, NORMAL);
        var differentDimension = new CitizenTransportOrders.Order(id(6), id(10), id(100), OTHER,
                point(0), point(1), WHEAT, 3, NORMAL);
        for (var order : List.of(a, sourceConflict, destinationConflict, reversed, free, differentDimension))
            assertTrue(orders.submit(order));
        assertTrue(orders.assign(id(99), id(20), 3, 3, 3).isEmpty());
        assertTrue(orders.assign(a.id(), id(20), 2, 3, 3).isEmpty());
        assertTrue(orders.assign(a.id(), id(20), 3, 2, 3).isEmpty());
        var ticket = orders.assign(a.id(), id(20), 3, 3, 3).orElseThrow();
        assertTrue(orders.assign(a.id(), id(21), 3, 3, 3).isEmpty());
        assertTrue(orders.assign(sourceConflict.id(), id(21), 3, 3, 3).isEmpty());
        assertTrue(orders.assign(destinationConflict.id(), id(21), 3, 3, 3).isEmpty());
        assertTrue(orders.assign(reversed.id(), id(21), 3, 3, 3).isEmpty());
        assertTrue(orders.assign(free.id(), id(20), 3, 3, 3).isEmpty());
        assertTrue(orders.assign(free.id(), id(22), 3, 3, 3).isPresent());
        assertTrue(orders.assign(differentDimension.id(), id(23), 3, 3, 3).isPresent());
        assertFalse(orders.cancelQueued(ticket));
        assertTrue(orders.interrupt(ticket));
        assertTrue(orders.assign(sourceConflict.id(), id(20), 3, 3, 3).isPresent());
    }

    @Test
    void exactPhaseTicketsPreventReplayAndRetainInterruptedCargo() {
        var orders = new CitizenTransportOrders();
        var order = order(1, 0, 1, NORMAL);
        assertTrue(orders.submit(order));
        var queued = orders.current(order.id()).orElseThrow();
        assertFalse(orders.interrupt(queued));
        assertFalse(orders.uncertain(queued));
        assertFalse(orders.deposited(queued, 3));
        var first = orders.assign(order.id(), id(20), 3, 3, 3).orElseThrow();
        assertEquals(TO_SOURCE, first.phase());
        assertTrue(orders.interrupt(first));
        var next = orders.assign(order.id(), id(20), 3, 3, 3).orElseThrow();
        assertNotSame(first, next);
        assertEquals(first, next);
        assertTrue(orders.pickedUp(first, 3).isEmpty());
        assertTrue(orders.pickedUp(next, 2).isEmpty());
        assertFalse(orders.deposited(next, 3));
        var carrying = orders.pickedUp(next, 3).orElseThrow();
        assertEquals(CARRYING, carrying.phase());
        assertTrue(orders.pickedUp(next, 3).isEmpty());
        assertFalse(orders.deposited(carrying, 2));
        assertTrue(orders.interrupt(carrying));
        var recovery = orders.current(order.id()).orElseThrow();
        assertEquals(RECOVERY, recovery.phase());
        assertEquals(id(20), recovery.worker());
        assertFalse(orders.interrupt(recovery));
        assertFalse(orders.deposited(carrying, 3));
        assertTrue(orders.submit(order(2, 0, 2, LOW)));
        assertTrue(orders.assign(id(2), id(21), 3, 3, 3).isEmpty());
        assertTrue(orders.deposited(recovery, 3));
        assertFalse(orders.deposited(recovery, 3));
        assertTrue(orders.current(order.id()).isEmpty());
        var another = orders.assign(id(2), id(20), 3, 3, 3).orElseThrow();
        assertTrue(orders.deposited(orders.pickedUp(another, 3).orElseThrow(), 3));
    }

    @Test
    void nativePublicationExcludesReplayButDoesNotHoldTheWorldMonitor() throws Exception {
        var orders = new CitizenTransportOrders();
        var a = order(1, 0, 1, NORMAL);
        var b = order(2, 2, 3, NORMAL);
        assertTrue(orders.submit(a));
        assertTrue(orders.submit(b));
        var first = orders.assign(a.id(), id(90), 3, 3, 3).orElseThrow();
        var second = orders.assign(b.id(), id(91), 3, 3, 3).orElseThrow();
        assertTrue(orders.execute(first, CitizenTransportOrders.Transfer.DEPOSIT,
                () -> fail("wrong phase")).isEmpty());
        try (var pool = java.util.concurrent.Executors.newFixedThreadPool(2)) {
            var entered = new java.util.concurrent.CountDownLatch(1);
            var resume = new java.util.concurrent.CountDownLatch(1);
            var future = pool.submit(() -> orders.execute(first, CitizenTransportOrders.Transfer.PICKUP, () -> {
                entered.countDown();
                try {
                    if (!resume.await(5, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("timeout");
                } catch (InterruptedException error) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(error);
                }
                return CitizenTransportOrders.NativeOutcome.APPLIED;
            }));
            try {
                assertTrue(entered.await(5, java.util.concurrent.TimeUnit.SECONDS));
                var independent = pool.submit(() -> {
                    assertFalse(orders.interrupt(first));
                    assertFalse(orders.uncertain(first));
                    assertTrue(orders.pickedUp(first, 3).isEmpty());
                    assertTrue(orders.execute(first, CitizenTransportOrders.Transfer.PICKUP,
                            () -> fail("replay")).isEmpty());
                    return orders.execute(second, CitizenTransportOrders.Transfer.PICKUP,
                            () -> CitizenTransportOrders.NativeOutcome.APPLIED);
                });
                assertEquals(CitizenTransportOrders.NativeOutcome.APPLIED,
                        independent.get(3, java.util.concurrent.TimeUnit.SECONDS).orElseThrow());
            } finally {
                resume.countDown();
            }
            assertEquals(CitizenTransportOrders.NativeOutcome.APPLIED,
                    future.get(5, java.util.concurrent.TimeUnit.SECONDS).orElseThrow());
        }
        var carrying = orders.current(a.id()).orElseThrow();
        assertEquals(CARRYING, carrying.phase());
        assertTrue(orders.execute(first, CitizenTransportOrders.Transfer.PICKUP,
                () -> fail("stale")).isEmpty());
        assertEquals(CitizenTransportOrders.NativeOutcome.NO_EFFECT,
                orders.execute(carrying, CitizenTransportOrders.Transfer.DEPOSIT,
                        () -> CitizenTransportOrders.NativeOutcome.NO_EFFECT).orElseThrow());
        assertSame(carrying, orders.current(a.id()).orElseThrow());
        assertEquals(CitizenTransportOrders.NativeOutcome.APPLIED,
                orders.execute(carrying, CitizenTransportOrders.Transfer.DEPOSIT,
                        () -> CitizenTransportOrders.NativeOutcome.APPLIED).orElseThrow());
        assertTrue(orders.current(a.id()).isEmpty());
    }

    @Test
    void ambiguousOrThrownNativePublicationKeepsClaimsAndRecoveryCanDeposit() {
        var orders = new CitizenTransportOrders();
        for (int i = 1; i <= 3; i++) assertTrue(orders.submit(order(i, i * 2, i * 2 + 1, NORMAL)));
        var first = orders.assign(id(1), id(90), 3, 3, 3).orElseThrow();
        assertEquals(CitizenTransportOrders.NativeOutcome.UNCERTAIN,
                orders.execute(first, CitizenTransportOrders.Transfer.PICKUP, () -> {
                    throw new IllegalStateException("native publication interrupted");
                }).orElseThrow());
        var quarantined = orders.current(id(1)).orElseThrow();
        assertEquals(UNCERTAIN, quarantined.phase());
        assertTrue(orders.execute(quarantined, CitizenTransportOrders.Transfer.PICKUP,
                () -> fail("quarantined")).isEmpty());
        assertTrue(orders.assign(id(2), id(90), 3, 3, 3).isEmpty());
        var second = orders.assign(id(2), id(91), 3, 3, 3).orElseThrow();
        assertEquals(CitizenTransportOrders.NativeOutcome.APPLIED,
                orders.execute(second, CitizenTransportOrders.Transfer.PICKUP,
                        () -> CitizenTransportOrders.NativeOutcome.APPLIED).orElseThrow());
        var carrying = orders.current(id(2)).orElseThrow();
        assertTrue(orders.interrupt(carrying));
        assertEquals(CitizenTransportOrders.NativeOutcome.APPLIED,
                orders.execute(orders.current(id(2)).orElseThrow(), CitizenTransportOrders.Transfer.DEPOSIT,
                        () -> CitizenTransportOrders.NativeOutcome.APPLIED).orElseThrow());
        var third = orders.assign(id(3), id(91), 3, 3, 3).orElseThrow();
        assertEquals(CitizenTransportOrders.NativeOutcome.UNCERTAIN,
                orders.execute(third, CitizenTransportOrders.Transfer.PICKUP,
                        () -> CitizenTransportOrders.NativeOutcome.UNCERTAIN).orElseThrow());
        assertEquals(UNCERTAIN, orders.current(id(3)).orElseThrow().phase());
    }

    @Test
    void coldRestoreRebuildsQuotasAndEndpointClaimsWithoutReplayingAssignedOrders() {
        var limits = new ScopedWorkQuota.Limits(8, 8, 8, 1);
        var orders = new CitizenTransportOrders(limits);
        for (int i = 1; i <= 5; i++) assertTrue(orders.submit(order(i, i * 2, i * 2 + 1, NORMAL)));
        var source = orders.assign(id(1), id(90), 3, 3, 3).orElseThrow();
        var carrying = orders.pickedUp(orders.assign(id(2), id(91), 3, 3, 3).orElseThrow(), 3).orElseThrow();
        var recovery = orders.pickedUp(orders.assign(id(3), id(92), 3, 3, 3).orElseThrow(), 3).orElseThrow();
        assertTrue(orders.interrupt(recovery));
        assertTrue(orders.uncertain(orders.assign(id(4), id(93), 3, 3, 3).orElseThrow()));
        var snapshot = orders.snapshot();
        assertEquals(List.of(TO_SOURCE, CARRYING, RECOVERY, UNCERTAIN, QUEUED),
                snapshot.stream().map(CitizenTransportOrders.SavedOrder::phase).toList());
        assertThrows(UnsupportedOperationException.class, snapshot::clear);
        var restored = CitizenTransportOrders.restore(limits, snapshot).orElseThrow();
        assertEquals(limits, restored.limits());
        for (int i = 1; i <= 4; i++) {
            var ticket = restored.current(id(i)).orElseThrow();
            assertEquals(UNCERTAIN, ticket.phase());
            assertEquals(id(89 + i), ticket.worker());
            assertFalse(restored.interrupt(ticket));
            assertTrue(restored.execute(ticket, CitizenTransportOrders.Transfer.PICKUP,
                    () -> fail("quarantined")).isEmpty());
        }
        assertFalse(restored.interrupt(source));
        assertFalse(restored.deposited(carrying, 3));
        assertEquals(List.of(order(5, 10, 11, NORMAL)), restored.pending());
        assertTrue(restored.assign(id(5), id(90), 3, 3, 3).isEmpty());
        assertTrue(restored.submit(order(6, 2, 20, LOW)));
        assertTrue(restored.assign(id(6), id(99), 3, 3, 3).isEmpty());
        assertTrue(restored.assign(id(5), id(99), 3, 3, 3).isPresent());
        assertEquals(5, snapshot.size());
    }

    @Test
    void changeOnlyCheckpointTracksPublicationAndRetirementWithoutScanningCleanQueues() {
        var orders = new CitizenTransportOrders();
        var initial = orders.checkpointAfter(-1).orElseThrow();
        assertTrue(initial.rows().isEmpty());
        assertTrue(orders.checkpointAfter(initial.revision()).isEmpty());
        assertFalse(orders.ownsWorker(id(90)));
        assertTrue(orders.submit(order(1, 0, 1, NORMAL)));
        var queued = orders.checkpointAfter(initial.revision()).orElseThrow();
        assertEquals(QUEUED, queued.rows().getFirst().phase());
        assertFalse(orders.submit(order(1, 0, 1, NORMAL)));
        assertTrue(orders.checkpointAfter(queued.revision()).isEmpty());
        var ticket = orders.assign(id(1), id(90), 3, 3, 3).orElseThrow();
        assertTrue(orders.ownsWorker(id(90)));
        var assigned = orders.checkpointAfter(queued.revision()).orElseThrow();
        var inFlight = new java.util.concurrent.atomic.AtomicReference<CitizenTransportOrders.Checkpoint>();
        assertEquals(CitizenTransportOrders.NativeOutcome.NO_EFFECT,
                orders.execute(ticket, CitizenTransportOrders.Transfer.PICKUP, () -> {
                    inFlight.set(orders.checkpointAfter(assigned.revision()).orElseThrow());
                    assertEquals(UNCERTAIN, inFlight.get().rows().getFirst().phase());
                    return CitizenTransportOrders.NativeOutcome.NO_EFFECT;
                }).orElseThrow());
        var returned = orders.checkpointAfter(inFlight.get().revision()).orElseThrow();
        assertEquals(TO_SOURCE, returned.rows().getFirst().phase());
        assertTrue(orders.interrupt(ticket));
        assertFalse(orders.ownsWorker(id(90)));
        assertTrue(orders.cancelQueued(orders.current(id(1)).orElseThrow()));
        var retired = orders.checkpointAfter(returned.revision()).orElseThrow();
        assertTrue(retired.rows().isEmpty());
        assertTrue(orders.checkpointAfter(retired.revision()).isEmpty());
        assertEquals(QUEUED, queued.rows().getFirst().phase());
    }

    @Test
    void ambiguousDirectionSurvivesColdRestoreWithoutAuthorizingReplay() {
        var orders = new CitizenTransportOrders();
        assertTrue(orders.submit(order(1, 0, 1, NORMAL)));
        var ticket = orders.assign(id(1), id(90), 3, 3, 3).orElseThrow();
        var pickup = CitizenTransportOrders.Transfer.PICKUP;
        var hold = orders.holdPublication(ticket, pickup).orElseThrow();
        var saved = orders.snapshot();
        assertEquals(java.util.Optional.of(pickup), saved.getFirst().uncertainTransfer());
        assertTrue(orders.recoverySelection(ticket).isEmpty());
        var restored = CitizenTransportOrders.restore(orders.limits(), saved).orElseThrow();
        var quarantined = restored.current(id(1)).orElseThrow();
        assertEquals(pickup, restored.recoverySelection(quarantined).orElseThrow().transfer());
        assertTrue(restored.holdPublication(quarantined, pickup).isEmpty());
        assertTrue(restored.recoverySelection(ticket).isEmpty());
        assertTrue(orders.refuseUnstarted(hold));
        assertTrue(orders.snapshot().getFirst().uncertainTransfer().isEmpty());
        assertTrue(orders.pickedUp(ticket, 3).isPresent());
        var carrying = orders.current(id(1)).orElseThrow();
        var deposit = CitizenTransportOrders.Transfer.DEPOSIT;
        assertEquals(CitizenTransportOrders.NativeOutcome.UNCERTAIN,
                orders.execute(carrying, deposit, () -> CitizenTransportOrders.NativeOutcome.UNCERTAIN).orElseThrow());
        assertEquals(deposit, orders.recoverySelection(orders.current(id(1)).orElseThrow()).orElseThrow().transfer());
        assertThrows(IllegalArgumentException.class, () -> new CitizenTransportOrders.SavedOrder(
                carrying.order(), carrying.worker(), CARRYING, java.util.Optional.of(deposit)));
    }

    @Test
    void confirmedPickupRecoveryResumesDeliveryWithoutReplayingOrReleasingClaims() {
        var orders = new CitizenTransportOrders();
        var a = order(1, 0, 1, NORMAL);
        var b = order(2, 0, 2, NORMAL);
        var independent = order(3, 3, 4, NORMAL);
        assertTrue(orders.submit(a));
        assertTrue(orders.submit(b));
        assertTrue(orders.submit(independent));
        var pickup = CitizenTransportOrders.Transfer.PICKUP;
        var deposit = CitizenTransportOrders.Transfer.DEPOSIT;
        var worker = id(90);
        var assigned = orders.assign(a.id(), worker, 3, 3, 3).orElseThrow();
        var selected = new CitizenTransportJournal.Selection(a, worker, pickup);
        assertTrue(orders.recoverConfirmedPickup(assigned, selected).isEmpty());
        assertTrue(orders.abandonPublication(orders.holdPublication(assigned, pickup).orElseThrow()));
        var saved = orders.snapshot();
        var restored = CitizenTransportOrders.restore(orders.limits(), saved).orElseThrow();
        var ticket = restored.current(a.id()).orElseThrow();
        assertTrue(restored.recoverConfirmedPickup(assigned, selected).isEmpty());
        assertTrue(restored.recoverConfirmedPickup(ticket,
                new CitizenTransportJournal.Selection(a, worker, deposit)).isEmpty());
        assertTrue(restored.recoverConfirmedPickup(ticket,
                new CitizenTransportJournal.Selection(a, id(91), pickup)).isEmpty());
        assertTrue(restored.recoverConfirmedPickup(ticket,
                new CitizenTransportJournal.Selection(b, worker, pickup)).isEmpty());
        var carrying = restored.recoverConfirmedPickup(ticket, selected).orElseThrow();
        assertEquals(CARRYING, carrying.phase());
        assertTrue(restored.ownsWorker(worker));
        assertTrue(restored.recoverConfirmedPickup(ticket, selected).isEmpty());
        assertTrue(restored.recoverySelection(carrying).isEmpty());
        assertTrue(restored.holdPublication(carrying, pickup).isEmpty());
        assertTrue(restored.assign(b.id(), id(91), 3, 3, 3).isEmpty());
        assertTrue(restored.assign(independent.id(), worker, 3, 3, 3).isEmpty());
        assertTrue(restored.assign(independent.id(), id(91), 3, 3, 3).isPresent());
        assertTrue(restored.holdPublication(carrying, deposit).isPresent());
        assertEquals(UNCERTAIN, restored.snapshot().getFirst().phase());
    }

    @Test
    void confirmedDepositHoldsCustodyUntilDurableRetirementAndRequiresReobservationOnRestart() {
        var orders = new CitizenTransportOrders();
        var a = order(1, 0, 1, NORMAL);
        var overlap = order(2, 1, 2, NORMAL);
        var independent = order(3, 3, 4, NORMAL);
        assertTrue(orders.submit(a));
        assertTrue(orders.submit(overlap));
        assertTrue(orders.submit(independent));
        var worker = id(90);
        var pickup = CitizenTransportOrders.Transfer.PICKUP;
        var deposit = CitizenTransportOrders.Transfer.DEPOSIT;
        var assigned = orders.assign(a.id(), worker, 3, 3, 3).orElseThrow();
        var carrying = orders.pickedUp(assigned, 3).orElseThrow();
        var selected = new CitizenTransportJournal.Selection(a, worker, deposit);
        assertTrue(orders.recoverConfirmedDeposit(carrying, selected).isEmpty());
        assertTrue(orders.abandonPublication(orders.holdPublication(carrying, deposit).orElseThrow()));
        var uncertain = orders.current(a.id()).orElseThrow();
        assertTrue(orders.recoverConfirmedDeposit(uncertain,
                new CitizenTransportJournal.Selection(a, worker, pickup)).isEmpty());
        assertTrue(orders.recoverConfirmedDeposit(uncertain,
                new CitizenTransportJournal.Selection(a, id(91), deposit)).isEmpty());
        var confirmed = orders.recoverConfirmedDeposit(uncertain, selected).orElseThrow();
        assertEquals(CitizenTransportOrders.Phase.DELIVERY_CONFIRMED, confirmed.phase());
        assertTrue(orders.recoverConfirmedDeposit(uncertain, selected).isEmpty());
        assertTrue(orders.ownsWorker(worker));
        assertFalse(orders.deposited(confirmed, 3));
        assertFalse(orders.interrupt(confirmed));
        assertFalse(orders.cancelQueued(confirmed));
        assertTrue(orders.holdPublication(confirmed, pickup).isEmpty());
        assertTrue(orders.holdPublication(confirmed, deposit).isEmpty());
        assertTrue(orders.assign(overlap.id(), id(91), 3, 3, 3).isEmpty());
        assertTrue(orders.assign(independent.id(), worker, 3, 3, 3).isEmpty());
        assertTrue(orders.assign(independent.id(), id(91), 3, 3, 3).isPresent());
        var restored = CitizenTransportOrders.restore(orders.limits(), orders.snapshot()).orElseThrow();
        var reopened = restored.current(a.id()).orElseThrow();
        assertEquals(UNCERTAIN, reopened.phase());
        assertEquals(selected, restored.recoverySelection(reopened).orElseThrow());
        assertTrue(restored.ownsWorker(worker));
        assertTrue(restored.recoverConfirmedDeposit(confirmed, selected).isEmpty());
        var reconfirmed = restored.recoverConfirmedDeposit(reopened, selected).orElseThrow();
        assertTrue(restored.confirmReleasedDeposit(confirmed, selected).isEmpty());
        assertTrue(restored.confirmReleasedDeposit(reconfirmed,
                new CitizenTransportJournal.Selection(a, worker, pickup)).isEmpty());
        assertTrue(restored.confirmReleasedDeposit(reconfirmed,
                new CitizenTransportJournal.Selection(a, id(91), deposit)).isEmpty());
        var released = restored.confirmReleasedDeposit(reconfirmed, selected).orElseThrow();
        assertEquals(CitizenTransportOrders.Phase.RELEASE_CONFIRMED, released.phase());
        assertTrue(restored.confirmReleasedDeposit(reconfirmed, selected).isEmpty());
        assertTrue(restored.ownsWorker(worker));
        assertTrue(restored.holdPublication(released, pickup).isEmpty());
        assertTrue(restored.holdPublication(released, deposit).isEmpty());
        assertFalse(restored.deposited(released, 3));
        assertFalse(restored.interrupt(released));
        var again = CitizenTransportOrders.restore(restored.limits(), restored.snapshot()).orElseThrow();
        assertEquals(CitizenTransportOrders.Phase.RELEASE_CONFIRMED, again.current(a.id()).orElseThrow().phase());
        assertTrue(again.ownsWorker(worker));
        assertTrue(again.assign(overlap.id(), id(92), 3, 3, 3).isEmpty());
    }

    @Test
    void releasedCandidateIndexRotatesWithoutVisitingOtherPhases() {
        var a = order(1, 0, 1, NORMAL);
        var b = order(2, 2, 3, NORMAL);
        var c = order(3, 4, 5, NORMAL);
        var phase = CitizenTransportOrders.Phase.RELEASE_CONFIRMED;
        var domain = CitizenTransportOrders.restore(CitizenTransportOrders.DEFAULT_LIMITS, List.of(
                new CitizenTransportOrders.SavedOrder(a, id(90), phase),
                new CitizenTransportOrders.SavedOrder(b, id(91), phase),
                new CitizenTransportOrders.SavedOrder(c, null, CitizenTransportOrders.Phase.QUEUED))).orElseThrow();
        assertEquals(a, domain.nextReleasedCandidate().orElseThrow().order());
        assertEquals(b, domain.nextReleasedCandidate().orElseThrow().order());
        assertEquals(a, domain.nextReleasedCandidate().orElseThrow().order());
        assertEquals(3, domain.snapshot().size());
        assertTrue(new CitizenTransportOrders().nextReleasedCandidate().isEmpty());
    }

    @Test
    void unknownOrDepositUncertaintyCannotBecomeRecoveredPickup() {
        var a = order(1, 0, 1, NORMAL);
        var worker = id(90);
        var selected = new CitizenTransportJournal.Selection(a, worker, CitizenTransportOrders.Transfer.PICKUP);
        for (var direction : List.of(java.util.Optional.<CitizenTransportOrders.Transfer>empty(),
                java.util.Optional.of(CitizenTransportOrders.Transfer.DEPOSIT))) {
            var restored = CitizenTransportOrders.restore(CitizenTransportOrders.DEFAULT_LIMITS, List.of(
                    new CitizenTransportOrders.SavedOrder(a, worker, UNCERTAIN, direction))).orElseThrow();
            var ticket = restored.current(a.id()).orElseThrow();
            var before = restored.snapshot();
            assertTrue(restored.recoverConfirmedPickup(ticket, selected).isEmpty());
            assertEquals(before, restored.snapshot());
            assertTrue(restored.ownsWorker(worker));
        }
    }

    @Test
    void detachedPublicationHoldsOnlyItsOrderUntilReceiptIsConsumed() {
        var orders = new CitizenTransportOrders();
        var other = new CitizenTransportOrders();
        assertTrue(orders.submit(order(1, 0, 1, NORMAL)));
        assertTrue(orders.submit(order(2, 2, 3, NORMAL)));
        var ticket = orders.assign(id(1), id(90), 3, 3, 3).orElseThrow();
        var pickup = CitizenTransportOrders.Transfer.PICKUP;
        var hold = orders.holdPublication(ticket, pickup).orElseThrow();
        assertTrue(orders.holdPublication(ticket, pickup).isEmpty());
        assertFalse(orders.interrupt(ticket));
        assertFalse(orders.uncertain(ticket));
        assertTrue(orders.pickedUp(ticket, 3).isEmpty());
        assertEquals(UNCERTAIN, orders.snapshot().getFirst().phase());
        assertTrue(other.execute(hold, () -> fail("foreign hold")).isEmpty());
        assertFalse(other.refuseUnstarted(hold));
        assertTrue(orders.assign(id(2), id(91), 3, 3, 3).isPresent());
        assertTrue(orders.refuseUnstarted(hold));
        assertFalse(orders.refuseUnstarted(hold));
        assertTrue(orders.execute(hold, () -> fail("consumed hold")).isEmpty());
        assertSame(ticket, orders.current(id(1)).orElseThrow());
        var next = orders.holdPublication(ticket, pickup).orElseThrow();
        assertEquals(CitizenTransportOrders.NativeOutcome.APPLIED,
                orders.execute(next, () -> CitizenTransportOrders.NativeOutcome.APPLIED).orElseThrow());
        assertTrue(orders.execute(next, () -> fail("replay")).isEmpty());
        assertEquals(CARRYING, orders.current(id(1)).orElseThrow().phase());
    }

    @Test
    void inFlightSnapshotIsQuarantinedAndInconsistentArchivesAreRejected() {
        var limits = new ScopedWorkQuota.Limits(4, 4, 4, 1);
        var orders = new CitizenTransportOrders(limits);
        var a = order(1, 0, 1, NORMAL);
        var b = order(2, 1, 2, LOW);
        var c = order(3, 3, 4, LOW);
        assertTrue(orders.submit(a));
        var ticket = orders.assign(a.id(), id(90), 3, 3, 3).orElseThrow();
        assertEquals(CitizenTransportOrders.NativeOutcome.NO_EFFECT,
                orders.execute(ticket, CitizenTransportOrders.Transfer.PICKUP, () -> {
                    assertEquals(UNCERTAIN, orders.snapshot().getFirst().phase());
                    return CitizenTransportOrders.NativeOutcome.NO_EFFECT;
                }).orElseThrow());
        assertEquals(TO_SOURCE, orders.snapshot().getFirst().phase());
        var saved = new CitizenTransportOrders.SavedOrder(a, id(90), TO_SOURCE);
        var queued = new CitizenTransportOrders.SavedOrder(c, null, QUEUED);
        assertThrows(IllegalArgumentException.class, () -> new CitizenTransportOrders.SavedOrder(a, id(90), QUEUED));
        assertThrows(IllegalArgumentException.class, () -> new CitizenTransportOrders.SavedOrder(a, null, CARRYING));
        assertTrue(CitizenTransportOrders.restore(limits, List.of(saved, saved)).isEmpty());
        assertTrue(CitizenTransportOrders.restore(limits, List.of(saved,
                new CitizenTransportOrders.SavedOrder(b, id(91), CARRYING))).isEmpty());
        assertTrue(CitizenTransportOrders.restore(limits, List.of(saved,
                new CitizenTransportOrders.SavedOrder(c, id(90), RECOVERY))).isEmpty());
        assertTrue(CitizenTransportOrders.restore(new ScopedWorkQuota.Limits(1, 1, 1, 1),
                List.of(saved, queued)).isEmpty());
        assertTrue(CitizenTransportOrders.restore(new ScopedWorkQuota.Limits(4, 1, 1, 1),
                List.of(saved, queued)).isEmpty());
        assertTrue(CitizenTransportOrders.restore(limits, List.of()).orElseThrow().snapshot().isEmpty());
    }

    @Test
    void uncertainEffectsQuarantineEveryActivePhaseWithoutReleasingClaims() {
        for (var phase : List.of(TO_SOURCE, CARRYING, RECOVERY)) {
            var orders = new CitizenTransportOrders();
            assertTrue(orders.submit(order(1, 0, 1, NORMAL)));
            var ticket = orders.assign(id(1), id(20), 3, 3, 3).orElseThrow();
            if (phase != TO_SOURCE) ticket = orders.pickedUp(ticket, 3).orElseThrow();
            if (phase == RECOVERY) {
                assertTrue(orders.interrupt(ticket));
                ticket = orders.current(id(1)).orElseThrow();
            }
            assertTrue(orders.uncertain(ticket));
            var held = orders.current(id(1)).orElseThrow();
            assertEquals(UNCERTAIN, held.phase());
            assertFalse(orders.uncertain(held));
            assertFalse(orders.interrupt(held));
            assertFalse(orders.cancelQueued(held));
            assertFalse(orders.deposited(held, 3));
            assertTrue(orders.pickedUp(held, 3).isEmpty());
            assertTrue(orders.submit(order(2, 0, 2, NORMAL)));
            assertTrue(orders.assign(id(2), id(21), 3, 3, 3).isEmpty());
        }
    }
}
