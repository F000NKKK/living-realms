package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Optional;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenTransportRoutesTest {
    private static UUID id(int n) { return new UUID(0, n); }
    private static BlockPoint at(int x) { return new BlockPoint(x, 64, 0); }
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");

    private static CitizenTransportOrders.Ticket assigned(CitizenTransportOrders orders, int n, int source) {
        var order = new CitizenTransportOrders.Order(id(n), id(100), id(200), WORLD, at(source), at(source + 4),
                new NamespacedId("minecraft", "wheat"), 1, CitizenTransportOrders.Priority.NORMAL);
        assertTrue(orders.submit(order));
        return orders.assign(order.id(), id(n + 50), 1, 1, 1).orElseThrow();
    }

    private static class Host implements CitizenTransportRoutes.Host {
        final CitizenTransportOrders.Ticket ticket;
        final CitizenMotionReservations shared;
        BlockPoint rest;
        boolean available = true;
        boolean blocked;
        boolean failCommit;
        int plans;
        int saves;
        int failures;

        Host(CitizenTransportOrders.Ticket ticket, CitizenMotionReservations shared, BlockPoint rest) {
            this.ticket = ticket;
            this.shared = shared;
            this.rest = rest;
        }

        @Override public Optional<BlockPoint> readyRest() {
            return available ? Optional.of(rest) : Optional.empty();
        }

        @Override public Optional<CitizenTransportMotion> startStep(BlockPoint from, BlockPoint goal) {
            plans++;
            assertEquals(rest, from);
            if (blocked) return Optional.empty();
            var next = at(from.x() + Integer.signum(goal.x() - from.x()));
            var motion = CitizenStepMotion.between(from, next).ok().toOptional().orElseThrow();
            return CitizenTransportMotion.begin(shared, ticket.worker(), WORLD, motion,
                    new CitizenTransportMotion.Driver() {
                        @Override public boolean valid(CitizenStepMotion expected, int tick) {
                            return !blocked && available;
                        }
                        @Override public boolean commit(CitizenStepMotion expected) {
                            rest = expected.end();
                            if (failCommit) throw new IllegalStateException("unknown result");
                            return true;
                        }
                        @Override public void publish(CitizenStepMotion.Sample sample) {}
                        @Override public void interrupted(CitizenStepMotion expected) {}
                        @Override public void arrived(CitizenStepMotion expected) {}
                    });
        }

        @Override public void requestSave() { saves++; }
        @Override public void failed(RuntimeException failure) { failures++; }
    }

    @Test
    void blockedRouteRetriesWhileIndependentResidentArrivesAndSaves() {
        var orders = new CitizenTransportOrders();
        var a = assigned(orders, 1, 0);
        var b = assigned(orders, 2, 10);
        var shared = new CitizenMotionReservations();
        var first = new Host(a, shared, at(-3));
        var second = new Host(b, shared, at(8));
        first.blocked = true;
        try (var routes = new CitizenTransportRoutes(orders)) {
            assertFalse(routes.admit(a, at(0), first));
            assertTrue(routes.admit(a, at(-1), first));
            assertFalse(routes.admit(a, at(-1), first));
            assertTrue(routes.admit(b, at(9), second));
            assertTrue(routes.tick(0, true));
            assertEquals(1, first.plans);
            assertEquals(0, second.plans);
            assertFalse(routes.moving(a.worker()));
            assertTrue(routes.tick(1, true));
            assertTrue(routes.moving(b.worker()));
            for (int tick = 2; tick <= 1 + CitizenStepMotion.TICKS; tick++) routes.tick(tick, true);
            assertFalse(routes.moving(b.worker()));
            assertEquals(at(9), second.rest);
            assertEquals(1, second.saves);
            assertTrue(routes.takeArrival(b));
            assertFalse(routes.takeArrival(b));
            assertEquals(at(-3), first.rest);
            assertTrue(orders.ownsWorker(a.worker()));
            first.blocked = false;
            for (int tick = 10; tick <= 35; tick++) routes.tick(tick, true);
            assertEquals(at(-1), first.rest);
            assertEquals(2, first.saves);
            assertTrue(routes.takeArrival(a));
        }
    }

    @Test
    void uncertainCommitReobservesRestAndNeverReplaysTheCommittedStep() {
        var orders = new CitizenTransportOrders();
        var a = assigned(orders, 1, 0);
        var shared = new CitizenMotionReservations();
        var host = new Host(a, shared, at(-2));
        host.failCommit = true;
        try (var routes = new CitizenTransportRoutes(orders)) {
            assertTrue(routes.admit(a, at(-1), host));
            assertFalse(routes.tick(0, false));
            assertEquals(0, host.plans);
            assertTrue(routes.tick(1, true));
            for (int tick = 2; tick <= 1 + CitizenStepMotion.TICKS; tick++) routes.tick(tick, true);
            assertEquals(1, host.failures);
            assertEquals(1, host.saves);
            assertEquals(at(-1), host.rest);
            assertFalse(shared.covers(WORLD, at(-2)));
            assertFalse(routes.takeArrival(a));
            host.failCommit = false;
            routes.tick(30, true);
            host.available = false;
            assertFalse(routes.takeArrival(a));
            host.available = true;
            routes.tick(31, true);
            assertTrue(routes.takeArrival(a));
            assertEquals(1, host.plans);
        }
    }

    @Test
    void refusedArrivalRetriesFairlyWithoutDroppingResidentOrRepeatingAcceptedHandoff() {
        var orders = new CitizenTransportOrders();
        var a = assigned(orders, 1, 0);
        var b = assigned(orders, 2, 10);
        var shared = new CitizenMotionReservations();
        var first = new Host(a, shared, at(-1));
        var second = new Host(b, shared, at(9));
        try (var routes = new CitizenTransportRoutes(orders)) {
            assertTrue(routes.admit(a, at(-1), first));
            assertTrue(routes.admit(b, at(9), second));
            routes.tick(0, true);
            routes.tick(1, true);
            assertEquals(0, routes.dispatchArrivals(0, ignored -> { throw new AssertionError(); }));
            assertEquals(0, routes.dispatchArrivals(1, ticket -> {
                assertSame(a, ticket);
                return false;
            }));
            assertTrue(routes.owns(a.worker()));
            assertEquals(1, routes.dispatchArrivals(1, ticket -> {
                assertSame(b, ticket);
                return true;
            }));
            assertFalse(routes.owns(b.worker()));
            assertEquals(1, routes.dispatchArrivals(1, ticket -> {
                assertSame(a, ticket);
                return true;
            }));
            assertEquals(0, routes.dispatchArrivals(10, ignored -> { throw new AssertionError(); }));
            assertEquals(0, first.plans + second.plans);
        }
    }

    @Test
    void failedHandoffWithPublicationHeldDoesNotRepeatAndOtherArrivalsProgress() {
        var orders = new CitizenTransportOrders();
        var a = assigned(orders, 1, 0);
        var b = assigned(orders, 2, 10);
        var shared = new CitizenMotionReservations();
        var first = new Host(a, shared, at(-1));
        var second = new Host(b, shared, at(9));
        try (var routes = new CitizenTransportRoutes(orders)) {
            assertTrue(routes.admit(a, at(-1), first));
            assertTrue(routes.admit(b, at(9), second));
            routes.tick(0, true);
            routes.tick(1, true);
            assertEquals(0, routes.dispatchArrivals(1, ticket -> {
                assertSame(a, ticket);
                assertTrue(orders.holdPublication(a, CitizenTransportOrders.Transfer.PICKUP).isPresent());
                throw new IllegalStateException("publication accepted before failure");
            }));
            assertEquals(1, first.failures);
            assertEquals(1, routes.dispatchArrivals(10, ticket -> {
                assertSame(b, ticket);
                return true;
            }));
            assertTrue(routes.owns(a.worker()));
            assertFalse(routes.takeArrival(a));
        }
    }

    @Test
    void arrivalRechecksLiveRestAndStaleTicketBeforeDispatch() {
        var orders = new CitizenTransportOrders();
        var a = assigned(orders, 1, 0);
        var shared = new CitizenMotionReservations();
        var host = new Host(a, shared, at(-1));
        try (var routes = new CitizenTransportRoutes(orders)) {
            assertTrue(routes.admit(a, at(-1), host));
            routes.tick(0, true);
            host.available = false;
            assertEquals(0, routes.dispatchArrivals(1, ignored -> { throw new AssertionError(); }));
            assertTrue(routes.owns(a.worker()));
            host.available = true;
            routes.tick(1, true);
            assertTrue(orders.interrupt(a));
            assertEquals(0, routes.dispatchArrivals(1, ignored -> { throw new AssertionError(); }));
            routes.tick(2, true);
            assertFalse(routes.owns(a.worker()));
        }
    }

    @Test
    void staleTicketAndShutdownReleaseSharedCorridorWithoutChangingCargo() {
        var orders = new CitizenTransportOrders();
        var a = assigned(orders, 1, 0);
        var shared = new CitizenMotionReservations();
        var host = new Host(a, shared, at(-2));
        try (var routes = new CitizenTransportRoutes(orders)) {
            assertTrue(routes.admit(a, at(-1), host));
            routes.tick(1, true);
            assertTrue(shared.covers(WORLD, at(-2)));
            assertTrue(orders.interrupt(a));
            routes.tick(2, true);
            assertFalse(shared.covers(WORLD, at(-2)));
            assertFalse(routes.owns(a.worker()));
            assertFalse(routes.takeArrival(a));
            var again = orders.assign(a.order().id(), a.worker(), 1, 1, 1).orElseThrow();
            var replacement = new Host(again, shared, at(-2));
            assertTrue(routes.admit(again, at(-1), replacement));
            routes.tick(3, true);
            assertTrue(shared.covers(WORLD, at(-2)));
            assertEquals(0, replacement.saves);
        }
        assertFalse(shared.covers(WORLD, at(-2)));
        assertTrue(orders.ownsWorker(a.worker()));
    }

    @Test
    void repeatedCommitAndSaveFailureCannotStopIndependentRoute() {
        for (boolean sameFailure : new boolean[]{true, false}) {
            var orders = new CitizenTransportOrders();
            var a = assigned(orders, 1, 0);
            var b = assigned(orders, 2, 10);
            var shared = new CitizenMotionReservations();
            var primary = new IllegalStateException("commit failed");
            var secondary = sameFailure ? primary : new IllegalStateException("checkpoint failed");
            var observed = new java.util.ArrayList<RuntimeException>();
            var first = new Host(a, shared, at(-2)) {
                @Override public Optional<CitizenTransportMotion> startStep(BlockPoint from, BlockPoint goal) {
                    var motion = CitizenStepMotion.between(from, goal).ok().toOptional().orElseThrow();
                    return CitizenTransportMotion.begin(shared, a.worker(), WORLD, motion,
                            new CitizenTransportMotion.Driver() {
                                @Override public boolean valid(CitizenStepMotion expected, int tick) { return true; }
                                @Override public boolean commit(CitizenStepMotion expected) {
                                    rest = expected.end();
                                    throw primary;
                                }
                                @Override public void publish(CitizenStepMotion.Sample sample) {}
                                @Override public void interrupted(CitizenStepMotion expected) {}
                                @Override public void arrived(CitizenStepMotion expected) {}
                            });
                }
                @Override public void requestSave() { throw secondary; }
                @Override public void failed(RuntimeException failure) { observed.add(failure); }
            };
            var second = new Host(b, shared, at(8));
            try (var routes = new CitizenTransportRoutes(orders)) {
                assertTrue(routes.admit(a, at(-1), first));
                assertTrue(routes.admit(b, at(9), second));
                routes.tick(0, true);
                routes.tick(1, true);
                for (int tick = 2; tick <= CitizenStepMotion.TICKS + 1; tick++) routes.tick(tick, true);
                assertEquals(java.util.List.of(primary), observed);
                assertArrayEquals(sameFailure ? new Throwable[0] : new Throwable[]{secondary},
                        primary.getSuppressed());
                assertFalse(shared.covers(WORLD, at(-2)));
                assertTrue(routes.takeArrival(b));
                assertEquals(at(9), second.rest);
                assertEquals(1, second.saves);
                assertTrue(orders.ownsWorker(a.worker()));
                routes.tick(30, true);
                assertTrue(routes.takeArrival(a));
                assertEquals(at(-1), first.rest);
            }
        }
    }

    @Test
    void shutdownDrainsAllCorridorsEvenWhenDriversShareAnException() {
        for (boolean sameFailure : new boolean[]{true, false}) {
            var orders = new CitizenTransportOrders();
            var shared = new CitizenMotionReservations();
            var primary = new IllegalStateException("interruption failed");
            var secondary = sameFailure ? primary : new IllegalStateException("second interruption failed");
            var routes = new CitizenTransportRoutes(orders);
            for (int n = 1; n <= 3; n++) {
                var ticket = assigned(orders, n, n * 10);
                var from = at(n * 10 - 2);
                var goal = at(n * 10 - 1);
                RuntimeException failure = n == 1 ? primary : n == 2 ? secondary : null;
                var host = new Host(ticket, shared, from) {
                    @Override public Optional<CitizenTransportMotion> startStep(BlockPoint start, BlockPoint target) {
                        var motion = CitizenStepMotion.between(start, target).ok().toOptional().orElseThrow();
                        return CitizenTransportMotion.begin(shared, ticket.worker(), WORLD, motion,
                                new CitizenTransportMotion.Driver() {
                                    @Override public boolean valid(CitizenStepMotion expected, int tick) { return true; }
                                    @Override public boolean commit(CitizenStepMotion expected) { return true; }
                                    @Override public void publish(CitizenStepMotion.Sample sample) {}
                                    @Override public void interrupted(CitizenStepMotion expected) {
                                        if (failure != null) throw failure;
                                    }
                                    @Override public void arrived(CitizenStepMotion expected) {}
                                });
                    }
                };
                assertTrue(routes.admit(ticket, goal, host));
            }
            for (int tick = 0; tick < 3; tick++) routes.tick(tick, true);
            for (int n = 1; n <= 3; n++) assertTrue(shared.covers(WORLD, at(n * 10 - 2)));
            assertSame(primary, assertThrows(IllegalStateException.class, routes::close));
            assertArrayEquals(sameFailure ? new Throwable[0] : new Throwable[]{secondary},
                    primary.getSuppressed());
            for (int n = 1; n <= 3; n++) {
                assertFalse(shared.covers(WORLD, at(n * 10 - 2)));
                assertFalse(routes.owns(id(n + 50)));
                assertTrue(orders.ownsWorker(id(n + 50)));
            }
            routes.close();
        }
    }

    @Test
    void nativeHandoffRefusalRetainsArrivalUntilHostAccepts() {
        var orders = new CitizenTransportOrders();
        var a = assigned(orders, 1, 0);
        var b = assigned(orders, 2, 10);
        var shared = new CitizenMotionReservations();
        var first = new Host(a, shared, at(-1));
        var accepted = new java.util.ArrayList<BlockPoint>();
        var second = new Host(b, shared, at(9)) {
            @Override public boolean handoff(CitizenTransportOrders.Ticket ticket, BlockPoint berth) {
                assertSame(b, ticket);
                accepted.add(berth);
                return true;
            }
        };
        try (var routes = new CitizenTransportRoutes(orders)) {
            assertTrue(routes.admit(a, at(-1), first));
            assertTrue(routes.admit(b, at(9), second));
            routes.tick(0, true);
            routes.tick(1, true);
            assertThrows(IllegalArgumentException.class, () -> routes.dispatchArrivals(-1));
            assertEquals(1, routes.dispatchArrivals(2));
            assertEquals(java.util.List.of(at(9)), accepted);
            assertTrue(routes.owns(a.worker()));
            assertFalse(routes.owns(b.worker()));
            assertEquals(0, routes.dispatchArrivals(2));
            assertTrue(routes.takeArrival(a));
        }
    }

    @Test
    void unavailableRestBacksOffAndInterruptedMotionRetriesWithoutSaving() {
        var orders = new CitizenTransportOrders();
        var a = assigned(orders, 1, 0);
        var shared = new CitizenMotionReservations();
        var host = new Host(a, shared, at(-2));
        host.available = false;
        try (var routes = new CitizenTransportRoutes(orders)) {
            assertTrue(routes.admit(a, at(-1), host));
            assertTrue(routes.tick(0, true));
            host.available = true;
            assertFalse(routes.tick(9, true));
            assertEquals(0, host.plans);
            assertTrue(routes.tick(10, true));
            assertTrue(routes.moving(a.worker()));
            host.blocked = true;
            assertFalse(routes.tick(11, true));
            assertFalse(routes.moving(a.worker()));
            assertFalse(shared.covers(WORLD, at(-2)));
            assertEquals(0, host.saves);
            assertEquals(at(-2), host.rest);
            host.blocked = false;
            assertFalse(routes.tick(20, true));
            assertTrue(routes.tick(21, true));
            for (int tick = 22; tick <= 21 + CitizenStepMotion.TICKS; tick++) routes.tick(tick, true);
            assertEquals(at(-1), host.rest);
            assertEquals(1, host.saves);
            assertTrue(routes.takeArrival(a));
        }
    }

    @Test
    void failingErrorReporterCannotPreventOtherResidentsFromArriving() {
        for (boolean same : new boolean[]{true, false}) {
            var orders = new CitizenTransportOrders();
            var a = assigned(orders, 1, 0);
            var b = assigned(orders, 2, 10);
            var shared = new CitizenMotionReservations();
            var primary = new IllegalStateException("rest unavailable");
            var reporting = same ? primary : new IllegalStateException("reporting unavailable");
            var first = new Host(a, shared, at(-1)) {
                @Override public Optional<BlockPoint> readyRest() { throw primary; }
                @Override public void failed(RuntimeException failure) {
                    assertSame(primary, failure);
                    throw reporting;
                }
            };
            var second = new Host(b, shared, at(9));
            try (var routes = new CitizenTransportRoutes(orders)) {
                assertTrue(routes.admit(a, at(-1), first));
                assertTrue(routes.admit(b, at(9), second));
                assertTrue(routes.tick(0, true));
                assertArrayEquals(same ? new Throwable[0] : new Throwable[]{reporting}, primary.getSuppressed());
                assertTrue(routes.tick(1, true));
                assertTrue(routes.takeArrival(b));
                assertTrue(routes.owns(a.worker()));
                assertFalse(routes.tick(9, true));
            }
        }
    }

    @Test
    void routeAdmissionRejectsForgedTicketsAndInvalidBerthsAndClosedCoordinator() {
        var orders = new CitizenTransportOrders();
        var a = assigned(orders, 1, 0);
        var host = new Host(a, new CitizenMotionReservations(), at(-1));
        try (var routes = new CitizenTransportRoutes(orders)) {
            assertTrue(routes.hasRoom(a.worker()));
            assertFalse(routes.admit(null, at(-1), host));
            assertFalse(routes.admit(new CitizenTransportOrders.Ticket(a.order(), null, a.phase()), at(-1), host));
            assertFalse(routes.admit(new CitizenTransportOrders.Ticket(a.order(), a.worker(),
                    CitizenTransportOrders.Phase.QUEUED), at(-1), host));
            assertFalse(routes.admit(new CitizenTransportOrders.Ticket(a.order(), a.worker(), a.phase()), at(-1), host));
            assertFalse(routes.admit(a, new BlockPoint(-1, 66, 0), host));
            assertFalse(routes.moving(a.worker()));
            assertTrue(routes.admit(a, at(-1), host));
            assertFalse(routes.hasRoom(a.worker()));
            routes.close();
            assertFalse(routes.hasRoom(a.worker()));
            assertFalse(routes.tick(0, true));
            assertEquals(0, routes.dispatchArrivals(1));
        }
    }

    @Test
    void nonOwnerCannotOperateRouteCoordinator() throws Exception {
        var orders = new CitizenTransportOrders();
        var a = assigned(orders, 1, 0);
        var host = new Host(a, new CitizenMotionReservations(), at(-1));
        try (var routes = new CitizenTransportRoutes(orders)) {
            assertTrue(routes.admit(a, at(-1), host));
            var task = new java.util.concurrent.FutureTask<Void>(() -> {
                assertThrows(IllegalStateException.class, () -> routes.tick(0, true));
                assertThrows(IllegalStateException.class, () -> routes.dispatchArrivals(1));
                assertThrows(IllegalStateException.class, routes::close);
                return null;
            });
            var thread = new Thread(task, "foreign-route-test");
            thread.setDaemon(true);
            thread.start();
            task.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertTrue(routes.owns(a.worker()));
            assertTrue(routes.tick(0, true));
            assertTrue(routes.takeArrival(a));
        }
    }
}
