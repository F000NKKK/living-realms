package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Optional;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenTransportTransfersTest {
    private static UUID id(int n) { return new UUID(0, n); }
    private static CitizenTransportOrders.Ticket assigned(CitizenTransportOrders orders, int n) {
        var order = new CitizenTransportOrders.Order(id(n), id(100), id(200),
                new NamespacedId("minecraft", "overworld"), new BlockPoint(n * 10, 64, 0),
                new BlockPoint(n * 10 + 4, 64, 0), new NamespacedId("minecraft", "wheat"), 1,
                CitizenTransportOrders.Priority.NORMAL);
        assertTrue(orders.submit(order));
        return orders.assign(order.id(), id(n + 50), 1, 1, 1).orElseThrow();
    }

    private static final class Host implements CitizenTransportTransfers.Host {
        final CitizenTransportOrders orders;
        final CitizenTransportOrders.Ticket ticket;
        CitizenTransportOrders.Publication publication;
        boolean ready, resume, refuse;
        int prepares, finishes, resumes, saves;
        Host(CitizenTransportOrders orders, CitizenTransportOrders.Ticket ticket) {
            this.orders = orders;
            this.ticket = ticket;
        }
        @Override public boolean prepare() {
            prepares++;
            if (refuse) return false;
            publication = orders.holdPublication(ticket, ticket.phase() == CitizenTransportOrders.Phase.TO_SOURCE
                    ? CitizenTransportOrders.Transfer.PICKUP : CitizenTransportOrders.Transfer.DEPOSIT).orElseThrow();
            return true;
        }
        @Override public Optional<CitizenTransportOrders.NativeOutcome> finish() {
            finishes++;
            return ready ? orders.executeRetainingDelivery(publication,
                    () -> CitizenTransportOrders.NativeOutcome.APPLIED) : Optional.empty();
        }
        @Override public boolean resume(CitizenTransportOrders.Ticket carrying) {
            resumes++;
            assertSame(carrying, orders.current(ticket.order().id()).orElseThrow());
            return resume;
        }
        @Override public void abandon() {
            if (publication != null) orders.abandonPublication(publication);
        }
        @Override public void requestSave() { saves++; }
        @Override public void failed(RuntimeException failure) { throw new AssertionError(failure); }
    }

    @Test void waitingAndBlockedContinuationDoNotReplayOrStarveOtherResidents() {
        var orders = new CitizenTransportOrders();
        var first = new Host(orders, assigned(orders, 1));
        var second = new Host(orders, assigned(orders, 2));
        second.ready = true;
        second.resume = true;
        try (var lane = new CitizenTransportTransfers(orders)) {
            assertTrue(lane.begin(first.ticket, first));
            assertTrue(lane.begin(second.ticket, second));
            assertFalse(lane.begin(first.ticket, first));
            lane.tick(1);
            assertEquals(1, first.finishes);
            assertEquals(0, second.finishes);
            lane.tick(1);
            lane.tick(2);
            assertEquals(1, second.resumes);
            first.ready = true;
            lane.tick(1);
            lane.tick(1);
            lane.tick(1);
            assertEquals(2, first.resumes);
            assertEquals(1, first.prepares);
            int polls = first.finishes;
            first.resume = true;
            lane.tick(1);
            lane.tick(10);
            assertEquals(3, first.resumes);
            assertEquals(polls, first.finishes);
        }
    }

    @Test void refusalAndShutdownDoNotReleaseCustody() {
        var orders = new CitizenTransportOrders();
        var first = new Host(orders, assigned(orders, 1));
        try (var lane = new CitizenTransportTransfers(orders)) {
            first.refuse = true;
            assertFalse(lane.begin(first.ticket, first));
            assertTrue(orders.transferReady(first.ticket));
            first.refuse = false;
            assertTrue(lane.begin(first.ticket, first));
            lane.tick(0);
            assertEquals(0, first.finishes);
        }
        assertEquals(CitizenTransportOrders.Phase.UNCERTAIN,
                orders.current(first.ticket.order().id()).orElseThrow().phase());
        assertTrue(orders.ownsWorker(first.ticket.worker()));
    }

    @Test void depositFinishesWithoutStartingAnotherRouteOrRetiringClaims() {
        var orders = new CitizenTransportOrders();
        var source = assigned(orders, 1);
        var carrying = orders.pickedUp(source, 1).orElseThrow();
        var host = new Host(orders, carrying);
        host.ready = true;
        try (var lane = new CitizenTransportTransfers(orders)) {
            assertTrue(lane.begin(carrying, host));
            lane.tick(1);
            lane.tick(1);
            assertEquals(1, host.finishes);
            assertEquals(0, host.resumes);
            assertEquals(CitizenTransportOrders.Phase.DELIVERY_CONFIRMED,
                    orders.current(carrying.order().id()).orElseThrow().phase());
            assertTrue(orders.ownsWorker(carrying.worker()));
        }
    }
}
