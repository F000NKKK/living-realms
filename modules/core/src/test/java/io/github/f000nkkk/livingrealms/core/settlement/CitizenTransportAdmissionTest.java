package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenTransportAdmissionTest {
    private static UUID id(int n) { return new UUID(0, n); }
    private static BlockPoint at(int x) { return new BlockPoint(x, 64, 0); }

    private static final class Fixture implements CitizenTransportAdmission.Host {
        final CitizenTransportOrders orders = new CitizenTransportOrders();
        final CitizenTransportOrders.Order order = new CitizenTransportOrders.Order(id(1), id(2), id(3),
                new NamespacedId("minecraft", "overworld"), at(0), at(4),
                new NamespacedId("minecraft", "wheat"), 65, CitizenTransportOrders.Priority.NORMAL);
        final CitizenTransportDispatch.Proposal proposal;
        boolean ready = true;
        boolean claimed;
        boolean refuseReserve;
        boolean refuseRoute;
        boolean refuseRelease;
        boolean throwAfterReserve;
        boolean otherClaimAppears;
        boolean quarantineOnRouteRefusal;
        int reserves;
        int routes;
        int releases;

        Fixture() {
            assertTrue(orders.submit(order));
            proposal = new CitizenTransportDispatch.Proposal(orders.current(order.id()).orElseThrow(), id(4),
                    CitizenRouteTask.start(at(-2), at(-1)), CitizenRouteTask.start(at(-1), at(3)),
                    new CitizenTransportDispatch.Capacity(128, 128, 128));
        }

        CitizenTransportAdmission.Outcome run() {
            return CitizenTransportAdmission.admit(orders, proposal, this);
        }

        @Override public boolean ready() { return ready; }
        @Override public boolean unclaimed() { return !claimed && !otherClaimAppears; }

        @Override public boolean reserve(CitizenTransportOrders.Ticket ticket) {
            assertTrue(orders.unstartedSource(ticket));
            reserves++;
            if (refuseReserve) return false;
            claimed = true;
            if (throwAfterReserve) throw new IllegalStateException("unknown native result");
            return true;
        }

        @Override public boolean admitRoute(CitizenTransportOrders.Ticket ticket) {
            assertTrue(orders.unstartedSource(ticket));
            assertTrue(claimed);
            routes++;
            if (quarantineOnRouteRefusal) {
                assertTrue(orders.uncertain(ticket));
                return false;
            }
            return !refuseRoute;
        }

        @Override public boolean releaseUnpublished(CitizenTransportOrders.Ticket ticket) {
            assertTrue(orders.unstartedSource(ticket));
            releases++;
            if (refuseRelease) return false;
            claimed = false;
            return true;
        }
    }

    @Test
    void reservesBeforeRegisteringRouteAndRejectsReusedProposal() {
        var f = new Fixture();
        var result = f.run();
        assertEquals(CitizenTransportAdmission.Status.ADMITTED, result.status());
        assertSame(f.orders.current(f.order.id()).orElseThrow(), result.ticket().orElseThrow());
        assertTrue(f.orders.ownsWorker(id(4)));
        assertTrue(f.claimed);
        assertEquals(1, f.reserves);
        assertEquals(1, f.routes);
        assertEquals(0, f.releases);
        assertEquals(CitizenTransportAdmission.Status.DEFERRED, f.run().status());
        assertEquals(1, f.reserves);
    }

    @Test
    void unavailableHostAndExistingClaimsDeferWithoutChangingOrder() {
        var f = new Fixture();
        f.ready = false;
        assertEquals(CitizenTransportAdmission.Status.DEFERRED, f.run().status());
        f.ready = true;
        f.claimed = true;
        assertEquals(CitizenTransportAdmission.Status.DEFERRED, f.run().status());
        assertSame(f.proposal.queued(), f.orders.current(f.order.id()).orElseThrow());
        assertFalse(f.orders.ownsWorker(id(4)));
        assertEquals(0, f.reserves);
    }

    @Test
    void refusedReserveAndRouteRequeueOnlyAfterEmptyCustody() {
        for (boolean refuseReserve : new boolean[]{true, false}) {
            var f = new Fixture();
            f.refuseReserve = refuseReserve;
            f.refuseRoute = !refuseReserve;
            var result = f.run();
            assertEquals(CitizenTransportAdmission.Status.REQUEUED, result.status());
            assertEquals(CitizenTransportOrders.Phase.QUEUED, result.ticket().orElseThrow().phase());
            assertFalse(f.claimed);
            assertFalse(f.orders.ownsWorker(id(4)));
            assertEquals(refuseReserve ? 0 : 1, f.releases);
            assertEquals(CitizenTransportAdmission.Status.DEFERRED, f.run().status());
        }
    }

    @Test
    void failedReleaseOrAmbiguousNativeExceptionPreservesLogicalCustody() {
        var refused = new Fixture();
        refused.refuseRoute = true;
        refused.refuseRelease = true;
        assertEquals(CitizenTransportAdmission.Status.CUSTODY_HELD, refused.run().status());
        assertEquals(CitizenTransportOrders.Phase.UNCERTAIN,
                refused.orders.current(refused.order.id()).orElseThrow().phase());
        assertTrue(refused.orders.ownsWorker(id(4)));
        assertTrue(refused.claimed);

        var failed = new Fixture();
        failed.throwAfterReserve = true;
        assertThrows(IllegalStateException.class, failed::run);
        assertEquals(CitizenTransportOrders.Phase.UNCERTAIN,
                failed.orders.current(failed.order.id()).orElseThrow().phase());
        assertTrue(failed.orders.ownsWorker(id(4)));
        assertTrue(failed.claimed);
        assertEquals(0, failed.routes);
        assertEquals(0, failed.releases);
    }

    @Test
    void nullAssignedAndInsufficientProposalsDeferWithoutNativeReservation() {
        var f = new Fixture();
        var original = f.proposal;
        var absent = new CitizenTransportDispatch.Proposal(null, original.worker(), original.sourceRoute(),
                original.destinationRoute(), original.capacity());
        assertEquals(CitizenTransportAdmission.Status.DEFERRED,
                CitizenTransportAdmission.admit(f.orders, absent, f).status());
        var insufficient = new CitizenTransportDispatch.Proposal(original.queued(), original.worker(),
                original.sourceRoute(), original.destinationRoute(), new CitizenTransportDispatch.Capacity(64, 128, 128));
        assertEquals(CitizenTransportAdmission.Status.DEFERRED,
                CitizenTransportAdmission.admit(f.orders, insufficient, f).status());
        assertSame(original.queued(), f.orders.current(f.order.id()).orElseThrow());
        assertFalse(f.orders.ownsWorker(original.worker()));
        var assigned = f.orders.assign(original.queued(), original.worker(), 128, 128, 128).orElseThrow();
        var stale = new CitizenTransportDispatch.Proposal(assigned, original.worker(),
                original.sourceRoute(), original.destinationRoute(), original.capacity());
        assertEquals(CitizenTransportAdmission.Status.DEFERRED,
                CitizenTransportAdmission.admit(f.orders, stale, f).status());
        assertEquals(0, f.reserves);
        assertEquals(0, f.routes);
        assertTrue(f.orders.ownsWorker(original.worker()));
    }

    @Test
    void releaseOfLocalReservationDoesNotAuthorizeRequeueWhileAnotherClaimExists() {
        var f = new Fixture();
        f.refuseRoute = true;
        // A separate physical claim becomes visible during the release observation.
        var host = new CitizenTransportAdmission.Host() {
            @Override public boolean ready() { return f.ready(); }
            @Override public boolean reserve(CitizenTransportOrders.Ticket ticket) { return f.reserve(ticket); }
            @Override public boolean admitRoute(CitizenTransportOrders.Ticket ticket) { return f.admitRoute(ticket); }
            @Override public boolean releaseUnpublished(CitizenTransportOrders.Ticket ticket) {
                boolean released = f.releaseUnpublished(ticket);
                f.otherClaimAppears = true;
                return released;
            }
            @Override public boolean unclaimed() { return f.unclaimed(); }
        };
        var result = CitizenTransportAdmission.admit(f.orders, f.proposal, host);
        assertEquals(CitizenTransportAdmission.Status.CUSTODY_HELD, result.status());
        assertEquals(CitizenTransportOrders.Phase.UNCERTAIN, result.ticket().orElseThrow().phase());
        assertFalse(f.claimed);
        assertTrue(f.otherClaimAppears);
        assertTrue(f.orders.ownsWorker(f.proposal.worker()));
        assertEquals(1, f.releases);
        assertTrue(f.orders.pending().isEmpty());
    }

    @Test
    void alreadyQuarantinedRouteRefusalCannotReleaseNativeClaims() {
        var f = new Fixture();
        f.quarantineOnRouteRefusal = true;
        var result = f.run();
        assertEquals(CitizenTransportAdmission.Status.CUSTODY_HELD, result.status());
        assertEquals(CitizenTransportOrders.Phase.UNCERTAIN, result.ticket().orElseThrow().phase());
        assertTrue(f.claimed);
        assertTrue(f.orders.ownsWorker(f.proposal.worker()));
        assertEquals(0, f.releases);
        assertTrue(f.orders.pending().isEmpty());
    }

    @Test
    void staleAssignmentDuringFinalEmptyCustodyCheckCannotRequeue() {
        var f = new Fixture();
        f.refuseRoute = true;
        var host = new CitizenTransportAdmission.Host() {
            @Override public boolean ready() { return f.ready(); }
            @Override public boolean reserve(CitizenTransportOrders.Ticket ticket) { return f.reserve(ticket); }
            @Override public boolean admitRoute(CitizenTransportOrders.Ticket ticket) { return f.admitRoute(ticket); }
            @Override public boolean releaseUnpublished(CitizenTransportOrders.Ticket ticket) {
                return f.releaseUnpublished(ticket);
            }
            @Override public boolean unclaimed() {
                if (f.releases != 0) {
                    var current = f.orders.current(f.order.id()).orElseThrow();
                    assertTrue(f.orders.uncertain(current));
                }
                return f.unclaimed();
            }
        };
        var result = CitizenTransportAdmission.admit(f.orders, f.proposal, host);
        assertEquals(CitizenTransportAdmission.Status.CUSTODY_HELD, result.status());
        assertEquals(CitizenTransportOrders.Phase.UNCERTAIN, result.ticket().orElseThrow().phase());
        assertFalse(f.claimed);
        assertTrue(f.orders.ownsWorker(f.proposal.worker()));
        assertEquals(1, f.releases);
        assertTrue(f.orders.pending().isEmpty());
    }
}
