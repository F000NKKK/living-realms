package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Optional;

import static java.util.Objects.requireNonNull;

/**
 * Same-owner-turn bridge from an authenticated proposal to an assigned route.
 * No disk I/O, native transfer, or host callback under the domain lock.
 * A failed attempt can return to the queue only after proving no order claims
 * remain anywhere. Ambiguous effects retain logical custody for recovery.
 */
public final class CitizenTransportAdmission {
    private CitizenTransportAdmission() {}

    public enum Status { DEFERRED, ADMITTED, REQUEUED, CUSTODY_HELD }

    public record Outcome(Status status, Optional<CitizenTransportOrders.Ticket> ticket) {}

    public interface Host {
        /** Fresh authorization, route slot, physical counts and absence of old claims. */
        boolean ready();
        /** False means the reservation refused without mutating cells. */
        boolean reserve(CitizenTransportOrders.Ticket ticket);
        /** Only registers a route; no motion or transfer may execute during admission. */
        boolean admitRoute(CitizenTransportOrders.Ticket ticket);
        /** Release only this just-created empty unpublished reservation. */
        boolean releaseUnpublished(CitizenTransportOrders.Ticket ticket);
        /** Check all residents, not just the proposed carrier. */
        boolean unclaimed();
    }

    public static Outcome admit(CitizenTransportOrders orders, CitizenTransportDispatch.Proposal proposal, Host host) {
        requireNonNull(orders);
        requireNonNull(proposal);
        requireNonNull(host);
        var queued = proposal.queued();
        if (queued == null || queued.phase() != CitizenTransportOrders.Phase.QUEUED
                || orders.current(queued.order().id()).orElse(null) != queued || !host.ready() || !host.unclaimed()) {
            return outcome(Status.DEFERRED, null);
        }
        var counts = proposal.capacity();
        var ticket = orders.assign(queued, proposal.worker(), counts.available(), counts.destinationRoom(),
                counts.carrierRoom()).orElse(null);
        if (ticket == null) return outcome(Status.DEFERRED, null);
        try {
            if (!host.reserve(ticket)) {
                return unwind(orders, ticket, host, false);
            }
            if (!host.admitRoute(ticket)) {
                return unwind(orders, ticket, host, true);
            }
            return outcome(Status.ADMITTED, ticket);
        } catch (RuntimeException | Error failure) {
            // A callback may have changed native state before throwing. Never
            // guess that reservation or registration did not happen.
            orders.uncertain(ticket);
            throw failure;
        }
    }

    private static Outcome unwind(CitizenTransportOrders orders, CitizenTransportOrders.Ticket ticket,
            Host host, boolean reserved) {
        if (orders.unstartedSource(ticket) && (!reserved || host.releaseUnpublished(ticket))
                && host.unclaimed() && orders.interrupt(ticket)) {
            return outcome(Status.REQUEUED, orders.current(ticket.order().id()).orElseThrow());
        }
        orders.uncertain(ticket);
        return new Outcome(Status.CUSTODY_HELD, orders.current(ticket.order().id()));
    }

    private static Outcome outcome(Status status, CitizenTransportOrders.Ticket ticket) {
        return new Outcome(status, Optional.ofNullable(ticket));
    }
}
