package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;

import static java.util.Objects.requireNonNull;

/**
 * Bounded owner-side transport route coordinator. Existing steps advance
 * independently; at most one route may request a new search per tick.
 * No cargo transfer or assignment authority. The host authenticates the
 * resident, standing position, terrain and all native movement.
 */
public final class CitizenTransportRoutes implements AutoCloseable {
    private static final int CAPACITY = CitizenMotionReservations.CAPACITY;
    private static final int RETRY_TICKS = 10;

    public interface Host {
        /** Current authoritative rest with matching live projection, not a guessed position. */
        Optional<BlockPoint> readyRest();
        /** One bounded local search and shared-corridor admission. */
        Optional<CitizenTransportMotion> startStep(BlockPoint from, BlockPoint goal);
        void requestSave();
        void failed(RuntimeException failure);
    }

    private static final class Active {
        final CitizenTransportOrders.Ticket ticket;
        final BlockPoint goal;
        final Host host;
        CitizenTransportMotion step;
        long retryAt;
        boolean arrived;

        Active(CitizenTransportOrders.Ticket ticket, BlockPoint goal, Host host) {
            this.ticket = ticket;
            this.goal = goal;
            this.host = host;
        }
    }

    private final Thread owner = Thread.currentThread();
    private final CitizenTransportOrders orders;
    private final LinkedHashMap<UUID, Active> routes = new LinkedHashMap<>();
    private boolean closed;

    public CitizenTransportRoutes(CitizenTransportOrders orders) {
        this.orders = requireNonNull(orders);
    }

    /** Cheap admission check; the exact ticket and berth are checked again by admit. */
    public boolean hasRoom(UUID worker) {
        checkOwner();
        return !closed && routes.size() < CAPACITY && !routes.containsKey(requireNonNull(worker));
    }

    public boolean admit(CitizenTransportOrders.Ticket ticket, BlockPoint goal, Host host) {
        checkOwner();
        requireNonNull(goal);
        requireNonNull(host);
        if (!current(ticket) || !hasRoom(ticket.worker())) {
            return false;
        }
        var barrel = ticket.phase() == CitizenTransportOrders.Phase.TO_SOURCE
                ? ticket.order().source() : ticket.order().destination();
        var other = ticket.phase() == CitizenTransportOrders.Phase.TO_SOURCE
                ? ticket.order().destination() : ticket.order().source();
        long distance = Math.abs((long) goal.x() - barrel.x()) + Math.abs((long) goal.z() - barrel.z());
        if (distance != 1 || Math.abs((long) goal.y() - barrel.y()) > 1 || goal.equals(other)) return false;
        routes.put(ticket.worker(), new Active(ticket, goal, host));
        return true;
    }

    public boolean owns(UUID worker) {
        checkOwner();
        return routes.containsKey(worker);
    }

    /** True if the planning slot was spent, even when no path was available. */
    public boolean tick(long tick, boolean searchAllowed) {
        checkOwner();
        if (closed) return false;
        for (var route : List.copyOf(routes.values())) {
            try {
                if (!current(route.ticket)) {
                    routes.remove(route.ticket.worker());
                    closeStep(route);
                    continue;
                }
                if (route.step != null) {
                    var status = route.step.advance();
                    if (status != CitizenTransportMotion.Status.MOVING) finishStep(route, tick, status);
                }
            } catch (RuntimeException failure) {
                recoverFailure(route, tick, failure);
            }
        }
        if (!searchAllowed) return false;
        int remaining = routes.size();
        while (remaining-- > 0) {
            var entry = routes.pollFirstEntry();
            if (entry == null) return false;
            var route = entry.getValue();
            routes.put(entry.getKey(), route);
            if (route.step != null || route.arrived || tick < route.retryAt) continue;
            try {
                var rest = route.host.readyRest().orElse(null);
                if (rest == null) {
                    route.retryAt = tick + RETRY_TICKS;
                } else if (rest.equals(route.goal)) {
                    route.arrived = true;
                } else {
                    route.step = route.host.startStep(rest, route.goal).orElse(null);
                    if (route.step == null) route.retryAt = tick + RETRY_TICKS;
                }
            } catch (RuntimeException failure) {
                recoverFailure(route, tick, failure);
            }
            return true;
        }
        return false;
    }

    /** Arrival is only a fresh observation; native pickup/deposit must revalidate it. */
    public boolean takeArrival(CitizenTransportOrders.Ticket ticket) {
        checkOwner();
        if (!current(ticket)) return false;
        var route = routes.get(ticket.worker());
        if (route == null || route.ticket != ticket || !route.arrived) return false;
        if (!route.host.readyRest().filter(route.goal::equals).isPresent()) {
            route.arrived = false;
            return false;
        }
        routes.remove(ticket.worker());
        return true;
    }

    private boolean current(CitizenTransportOrders.Ticket ticket) {
        return ticket != null && ticket.worker() != null
                && (ticket.phase() == CitizenTransportOrders.Phase.TO_SOURCE
                    || ticket.phase() == CitizenTransportOrders.Phase.CARRYING)
                && orders.current(ticket.order().id()).orElse(null) == ticket;
    }

    private void finishStep(Active route, long tick, CitizenTransportMotion.Status status) {
        closeStep(route);
        if (status == CitizenTransportMotion.Status.ARRIVED
                || status == CitizenTransportMotion.Status.COMMIT_UNCERTAIN
                || status == CitizenTransportMotion.Status.COMMITTED_NEEDS_PROJECTION) {
            route.host.requestSave();
        }
        route.retryAt = status == CitizenTransportMotion.Status.ARRIVED ? tick : tick + RETRY_TICKS;
    }

    private void recoverFailure(Active route, long tick, RuntimeException failure) {
        try {
            if (route.step != null) finishStep(route, tick, route.step.status());
        } catch (RuntimeException secondary) {
            failure.addSuppressed(secondary);
        }
        route.retryAt = tick + RETRY_TICKS;
        // Reporting must not prevent unrelated routes from progressing.
        try {
            route.host.failed(failure);
        } catch (RuntimeException reportingFailure) {
            failure.addSuppressed(reportingFailure);
        }
    }

    private static void closeStep(Active route) {
        var step = route.step;
        route.step = null;
        if (step != null) step.close();
    }

    @Override public void close() {
        checkOwner();
        closed = true;
        RuntimeException failure = null;
        for (var route : routes.values()) {
            try {
                closeStep(route);
            } catch (RuntimeException problem) {
                if (failure == null) failure = problem;
                else failure.addSuppressed(problem);
            }
        }
        routes.clear();
        if (failure != null) throw failure;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Transport routes belong to another thread");
    }
}
