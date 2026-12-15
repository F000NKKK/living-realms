package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenTransportCapabilityBoundaryTest {
    private static UUID id(int n) { return new UUID(0, n); }
    private static CitizenTransportOrders.Order order(int n) {
        return new CitizenTransportOrders.Order(id(n), id(100), id(200),
                new NamespacedId("minecraft", "overworld"), new BlockPoint(0, 64, 0),
                new BlockPoint(4, 64, 0), new NamespacedId("minecraft", "wheat"), 1,
                CitizenTransportOrders.Priority.NORMAL);
    }

    @Test
    void invalidAndEmptyProbeDimensionsDoNotCreateWork() {
        var orders = new CitizenTransportOrders();
        assertThrows(IllegalArgumentException.class, () -> orders.nextDispatchProbe(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> orders.nextDispatchProbe(1, 0));
        assertThrows(IllegalArgumentException.class, () -> orders.nextCarryingProbe(0));
        assertTrue(orders.nextDispatchProbe(1, 1).isEmpty());
        assertTrue(orders.nextReviewCandidate().isEmpty());
        assertTrue(orders.nextCarryingProbe(1).isEmpty());
        assertFalse(orders.unstartedRecoveryReady(null));
        assertFalse(orders.unstartedSource(null));
        assertFalse(orders.transferReady(null));
        assertTrue(orders.assign((CitizenTransportOrders.Ticket) null, id(3), 1, 1, 1).isEmpty());
    }

    @Test
    void publicationRejectsMismatchedDomainOrderWorkerDirectionAndConsumedCapability() {
        var orders = new CitizenTransportOrders();
        var other = new CitizenTransportOrders();
        var order = order(1);
        assertTrue(orders.submit(order));
        var ticket = orders.assign(order.id(), id(3), 1, 1, 1).orElseThrow();
        var pickup = CitizenTransportOrders.Transfer.PICKUP;
        var deposit = CitizenTransportOrders.Transfer.DEPOSIT;
        var selection = new CitizenTransportJournal.Selection(order, ticket.worker(), pickup);
        var publication = orders.holdPublication(ticket, pickup).orElseThrow();
        assertTrue(orders.isPublicationCurrent(publication, selection));
        assertFalse(orders.isPublicationCurrent(null, selection));
        assertFalse(orders.isPublicationCurrent(publication, null));
        assertFalse(other.isPublicationCurrent(publication, selection));
        assertFalse(orders.isPublicationCurrent(publication, new CitizenTransportJournal.Selection(order(2), id(3), pickup)));
        assertFalse(orders.isPublicationCurrent(publication, new CitizenTransportJournal.Selection(order, id(4), pickup)));
        assertFalse(orders.isPublicationCurrent(publication, new CitizenTransportJournal.Selection(order, id(3), deposit)));
        assertFalse(other.abandonPublication(publication));
        assertTrue(orders.ownsWorker(ticket.worker()));
        assertTrue(orders.holdPublication(ticket, pickup).isEmpty());
        assertTrue(orders.abandonPublication(publication));
        assertFalse(orders.abandonPublication(publication));
        assertFalse(orders.isPublicationCurrent(publication, selection));
        var held = orders.current(order.id()).orElseThrow();
        assertEquals(CitizenTransportOrders.Phase.UNCERTAIN, held.phase());
        assertTrue(orders.ownsWorker(ticket.worker()));
        assertFalse(orders.unstartedRecoveryReady(held));
        assertFalse(orders.transferReady(held));
        assertTrue(orders.recoverConfirmedPickup(held, null).isEmpty());
        assertTrue(orders.recoverConfirmedDeposit(held, null).isEmpty());
        assertTrue(orders.recoverConfirmedPickup(held, new CitizenTransportJournal.Selection(order, id(3), deposit)).isEmpty());
        assertTrue(orders.recoverConfirmedDeposit(held, selection).isEmpty());
        assertTrue(orders.confirmReleasedDeposit(null, selection).isEmpty());
        assertTrue(orders.confirmReleasedDeposit(held, null).isEmpty());
        assertFalse(orders.retireReleased(null, null));
        assertFalse(orders.retireReleased(held, null));
        assertSame(held, orders.current(order.id()).orElseThrow());
        assertTrue(orders.pending().isEmpty());
        assertTrue(orders.recoverConfirmedPickup(held, selection).isPresent());
        assertEquals(CitizenTransportOrders.Phase.CARRYING, orders.current(order.id()).orElseThrow().phase());
    }

    @Test
    void exactReleaseAndDurableCleanupRejectForeignIdentityAndReceipt(
            @org.junit.jupiter.api.io.TempDir java.nio.file.Path root) throws java.io.IOException {
        var orders = new CitizenTransportOrders();
        var order = order(1);
        var worker = id(3);
        assertTrue(orders.submit(order));
        var source = orders.assign(order.id(), worker, 1, 1, 1).orElseThrow();
        assertEquals(CitizenTransportOrders.NativeOutcome.APPLIED,
                orders.execute(source, CitizenTransportOrders.Transfer.PICKUP,
                        () -> CitizenTransportOrders.NativeOutcome.APPLIED).orElseThrow());
        var carrying = orders.current(order.id()).orElseThrow();
        var publication = orders.holdPublication(carrying, CitizenTransportOrders.Transfer.DEPOSIT).orElseThrow();
        assertEquals(CitizenTransportOrders.NativeOutcome.APPLIED,
                orders.executeRetainingDelivery(publication,
                        () -> CitizenTransportOrders.NativeOutcome.APPLIED).orElseThrow());
        var delivered = orders.current(order.id()).orElseThrow();
        var selected = new CitizenTransportJournal.Selection(order, worker, CitizenTransportOrders.Transfer.DEPOSIT);
        assertTrue(orders.confirmReleasedDeposit(delivered, new CitizenTransportJournal.Selection(
                order(2), worker, CitizenTransportOrders.Transfer.DEPOSIT)).isEmpty());
        assertTrue(orders.confirmReleasedDeposit(delivered, new CitizenTransportJournal.Selection(
                order, id(4), CitizenTransportOrders.Transfer.DEPOSIT)).isEmpty());
        var released = orders.confirmReleasedDeposit(delivered, selected).orElseThrow();
        var foreign = CitizenTransportJournal.cleanReleased(root,
                new CitizenTransportOrders.SavedOrder(order(2), worker, CitizenTransportOrders.Phase.RELEASE_CONFIRMED),
                ignored -> io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync.Outcome.FORCED);
        assertFalse(orders.retireReleased(released, foreign));
        assertTrue(orders.ownsWorker(worker));
        assertSame(released, orders.nextReleasedCandidate().orElseThrow());
        var receipt = CitizenTransportJournal.cleanReleased(root,
                new CitizenTransportOrders.SavedOrder(order, worker, CitizenTransportOrders.Phase.RELEASE_CONFIRMED),
                ignored -> io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync.Outcome.FORCED);
        assertFalse(orders.retireReleased(delivered, receipt));
        assertTrue(orders.retireReleased(released, receipt));
        assertFalse(orders.ownsWorker(worker));
        assertTrue(orders.current(order.id()).isEmpty());
        assertTrue(orders.nextReleasedCandidate().isEmpty());
        assertFalse(orders.retireReleased(released, receipt));
    }

    @Test
    void coldUnstartedRequeueRetainsExactIdentityAndRequiresFreshAdmission() {
        var order = order(1);
        var saved = new CitizenTransportOrders.SavedOrder(order, id(3), CitizenTransportOrders.Phase.TO_SOURCE);
        var restored = CitizenTransportOrders.restoreReconciled(CitizenTransportOrders.DEFAULT_LIMITS,
                java.util.List.of(saved)).orElseThrow();
        var cold = restored.nextUnstartedCandidate().orElseThrow();
        assertTrue(restored.unstartedRecoveryReady(cold));
        assertTrue(restored.ownsWorker(id(3)));
        assertTrue(restored.requeueUnstarted(cold));
        assertFalse(restored.ownsWorker(id(3)));
        assertFalse(restored.requeueUnstarted(cold));
        assertFalse(restored.unstartedRecoveryReady(cold));
        assertTrue(restored.nextUnstartedCandidate().isEmpty());
        var queued = restored.current(order.id()).orElseThrow();
        assertEquals(CitizenTransportOrders.Phase.QUEUED, queued.phase());
        assertFalse(restored.unstartedRecoveryReady(queued));
        assertTrue(restored.assign(queued, id(4), 1, 1, 1).isPresent());
        assertTrue(restored.ownsWorker(id(4)));
    }
}
