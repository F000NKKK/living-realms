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

    private static class Host implements CitizenTransportTransfers.Host {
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

    @Test void preparationFailureAfterAdmissionRequestsCheckpointAndPreservesCustody() {
        var orders = new CitizenTransportOrders();
        var ticket = assigned(orders, 1);
        var failure = new IllegalStateException("preparation interrupted");
        var failures = new java.util.ArrayList<RuntimeException>();
        var host = new Host(orders, ticket) {
            @Override public boolean prepare() {
                super.prepare();
                throw failure;
            }
            @Override public void failed(RuntimeException error) { failures.add(error); }
        };
        var independent = new Host(orders, assigned(orders, 2));
        independent.ready = true;
        independent.resume = true;
        try (var lane = new CitizenTransportTransfers(orders)) {
            assertFalse(lane.begin(ticket, host));
            assertFalse(lane.owns(ticket.worker()));
            assertEquals(1, host.saves);
            assertEquals(java.util.List.of(failure), failures);
            assertEquals(CitizenTransportOrders.Phase.UNCERTAIN,
                    orders.current(ticket.order().id()).orElseThrow().phase());
            assertTrue(orders.ownsWorker(ticket.worker()));
            assertTrue(lane.begin(independent.ticket, independent));
            lane.tick(1);
            lane.tick(1);
            assertFalse(lane.owns(independent.ticket.worker()));
            assertEquals(CitizenTransportOrders.Phase.CARRYING,
                    orders.current(independent.ticket.order().id()).orElseThrow().phase());
        }
    }

    @Test void invalidPreparationAndVanishedPublicationNeverReplay() {
        var orders = new CitizenTransportOrders();
        var first = assigned(orders, 1);
        var invalid = new Host(orders, first) {
            @Override public boolean prepare() { return true; }
        };
        var second = new Host(orders, assigned(orders, 2));
        try (var lane = new CitizenTransportTransfers(orders)) {
            assertFalse(lane.begin(first, invalid));
            assertEquals(1, invalid.saves);
            assertTrue(orders.transferReady(first));
            assertTrue(lane.begin(second.ticket, second));
            assertTrue(orders.refuseUnstarted(second.publication));
            lane.tick(1);
            assertFalse(lane.owns(second.ticket.worker()));
            assertEquals(0, second.finishes);
            assertEquals(2, second.saves);
            assertEquals(CitizenTransportOrders.Phase.UNCERTAIN,
                    orders.current(second.ticket.order().id()).orElseThrow().phase());
            assertTrue(orders.ownsWorker(second.ticket.worker()));
        }
    }

    @Test void failedFinishQuarantinesWithoutBlockingIndependentWork() {
        var orders = new CitizenTransportOrders();
        var first = assigned(orders, 1);
        var failures = new java.util.ArrayList<RuntimeException>();
        var failure = new IllegalStateException("finish interrupted");
        var host = new Host(orders, first) {
            @Override public Optional<CitizenTransportOrders.NativeOutcome> finish() { throw failure; }
            @Override public void failed(RuntimeException error) { failures.add(error); }
        };
        var independent = new Host(orders, assigned(orders, 2));
        independent.ready = true;
        independent.resume = true;
        try (var lane = new CitizenTransportTransfers(orders)) {
            assertTrue(lane.begin(first, host));
            assertTrue(lane.begin(independent.ticket, independent));
            lane.tick(2);
            assertEquals(java.util.List.of(failure), failures);
            assertEquals(2, host.saves);
            assertFalse(lane.owns(first.worker()));
            assertEquals(CitizenTransportOrders.Phase.UNCERTAIN,
                    orders.current(first.order().id()).orElseThrow().phase());
            assertTrue(orders.ownsWorker(first.worker()));
            lane.tick(1);
            assertEquals(1, independent.resumes);
            assertFalse(lane.owns(independent.ticket.worker()));
        }
    }

    @Test void continuationRetriesAfterExceptionWithoutAnotherPickup() {
        var orders = new CitizenTransportOrders();
        var ticket = assigned(orders, 1);
        var failures = new java.util.ArrayList<RuntimeException>();
        var failure = new IllegalStateException("route unavailable");
        var host = new Host(orders, ticket) {
            @Override public boolean resume(CitizenTransportOrders.Ticket carrying) {
                if (resumes++ == 0) throw failure;
                assertSame(carrying, orders.current(ticket.order().id()).orElseThrow());
                return true;
            }
            @Override public void failed(RuntimeException error) { failures.add(error); }
        };
        host.ready = true;
        try (var lane = new CitizenTransportTransfers(orders)) {
            assertTrue(lane.begin(ticket, host));
            lane.tick(1);
            lane.tick(1);
            assertTrue(lane.owns(ticket.worker()));
            assertEquals(java.util.List.of(failure), failures);
            lane.tick(1);
            assertFalse(lane.owns(ticket.worker()));
            assertEquals(1, host.prepares);
            assertEquals(1, host.finishes);
            assertEquals(2, host.resumes);
            assertTrue(orders.ownsWorker(ticket.worker()));
        }
    }

    @Test void replacedTicketAndClosedLaneRejectStaleWork() {
        var orders = new CitizenTransportOrders();
        var host = new Host(orders, assigned(orders, 1));
        try (var lane = new CitizenTransportTransfers(orders)) {
            assertThrows(IllegalArgumentException.class, () -> lane.tick(-1));
            assertTrue(lane.begin(host.ticket, host));
            assertTrue(orders.abandonPublication(host.publication));
            lane.tick(1);
            assertFalse(lane.owns(host.ticket.worker()));
            assertEquals(0, host.finishes);
            assertEquals(2, host.saves);
            var fresh = new Host(orders, assigned(orders, 2));
            lane.close();
            assertFalse(lane.begin(fresh.ticket, fresh));
            assertEquals(0, fresh.prepares);
            lane.tick(1);
            assertTrue(orders.transferReady(fresh.ticket));
        }
    }

    @Test void falsePreparationWithHeldPublicationIsAbandonedAndRecoverableAfterRestore() {
        var orders = new CitizenTransportOrders();
        var ticket = assigned(orders, 1);
        var host = new Host(orders, ticket) {
            @Override public boolean prepare() {
                super.prepare();
                return false;
            }
        };
        try (var lane = new CitizenTransportTransfers(orders)) {
            assertFalse(lane.begin(ticket, host));
            assertFalse(lane.owns(ticket.worker()));
            assertEquals(1, host.saves);
            assertEquals(0, host.finishes);
            assertFalse(orders.isPublicationCurrent(host.publication,
                    new CitizenTransportJournal.Selection(ticket.order(), ticket.worker(),
                            CitizenTransportOrders.Transfer.PICKUP)));
            var restored = CitizenTransportOrders.restore(orders.limits(), orders.snapshot()).orElseThrow();
            var recovered = restored.current(ticket.order().id()).orElseThrow();
            assertEquals(CitizenTransportOrders.Phase.UNCERTAIN, recovered.phase());
            assertEquals(CitizenTransportOrders.Transfer.PICKUP,
                    restored.recoverySelection(recovered).orElseThrow().transfer());
            assertTrue(restored.ownsWorker(ticket.worker()));
            assertTrue(restored.holdPublication(recovered, CitizenTransportOrders.Transfer.PICKUP).isEmpty());
        }
    }

    @Test void falsePreparationAfterTicketReplacementRequestsCheckpoint() {
        var orders = new CitizenTransportOrders();
        var ticket = assigned(orders, 1);
        var host = new Host(orders, ticket) {
            @Override public boolean prepare() {
                super.prepare();
                assertTrue(orders.abandonPublication(publication));
                return false;
            }
        };
        try (var lane = new CitizenTransportTransfers(orders)) {
            assertFalse(lane.begin(ticket, host));
            assertFalse(lane.owns(ticket.worker()));
            assertEquals(1, host.saves);
            assertEquals(CitizenTransportOrders.Phase.UNCERTAIN,
                    orders.current(ticket.order().id()).orElseThrow().phase());
            assertTrue(orders.ownsWorker(ticket.worker()));
        }
    }

    @Test void waitingWithLostPublicationIsDrainedOnTheSameTick() {
        for (boolean replaced : new boolean[]{true, false}) {
            var orders = new CitizenTransportOrders();
            var ticket = assigned(orders, 1);
            var host = new Host(orders, ticket) {
                @Override public Optional<CitizenTransportOrders.NativeOutcome> finish() {
                    finishes++;
                    if (replaced) {
                        assertTrue(orders.abandonPublication(publication));
                    } else {
                        assertTrue(orders.refuseUnstarted(publication));
                    }
                    return Optional.empty();
                }
            };
            var independent = new Host(orders, assigned(orders, 2));
            independent.ready = true;
            independent.resume = true;
            try (var lane = new CitizenTransportTransfers(orders)) {
                assertTrue(lane.begin(ticket, host));
                assertTrue(lane.begin(independent.ticket, independent));
                lane.tick(2);
                assertFalse(lane.owns(ticket.worker()));
                assertEquals(2, host.saves);
                assertEquals(CitizenTransportOrders.Phase.UNCERTAIN,
                        orders.current(ticket.order().id()).orElseThrow().phase());
                assertTrue(orders.ownsWorker(ticket.worker()));
                lane.tick(2);
                assertEquals(1, host.finishes);
                assertEquals(1, independent.resumes);
                assertFalse(lane.owns(independent.ticket.worker()));
            }
        }
    }
}
