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
}
