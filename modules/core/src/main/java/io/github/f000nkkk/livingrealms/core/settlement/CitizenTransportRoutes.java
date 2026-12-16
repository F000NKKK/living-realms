package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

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
        /** Accept only after the owner has retained the detached transfer handle. */
        default boolean handoff(CitizenTransportOrders.Ticket ticket, BlockPoint berth) { return false; }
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
    private final LinkedHashSet<UUID> arrivals = new LinkedHashSet<>();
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

    /** A native intermediate sample must not be reconciled as an idle projection. */
    public boolean moving(UUID worker) {
        checkOwner();
        var route = routes.get(worker);
        return route != null && route.step != null;
    }

    /** True if the planning slot was spent, even when no path was available. */
    public boolean tick(long tick, boolean searchAllowed) {
        checkOwner();
        if (closed) return false;
        for (var route : List.copyOf(routes.values())) {
            try {
                if (!current(route.ticket)) {
                    remove(route);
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
            if (route.step != null || route.arrived || tick < route.retryAt
                    || !orders.transferReady(route.ticket)) continue;
            try {
                var rest = route.host.readyRest().orElse(null);
                if (rest == null) {
                    route.retryAt = tick + RETRY_TICKS;
                } else if (rest.equals(route.goal)) {
                    route.arrived = true;
                    arrivals.add(route.ticket.worker());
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

    /**
     * Fair bounded arrival handoff. A false result must mean no native transfer
     * was accepted; keep the route for another owner tick. An accepted detached
     * publication must return true. A thrown callback is reobserved on a later
     * turn, never redispatched while a publication is held or the ticket stale.
     * The callback must not reenter this route coordinator and must use the
     * domain's publication hold before any detached or native transfer effect.
     * Returns the number of accepted handoffs, not the number of checks.
     */
    public int dispatchArrivals(int limit) {
        return dispatchArrivals(limit, ticket -> {
            var route = routes.get(ticket.worker());
            return route != null && route.host.handoff(ticket, route.goal);
        });
    }

    public int dispatchArrivals(int limit, Predicate<CitizenTransportOrders.Ticket> dispatch) {
        checkOwner();
        requireNonNull(dispatch);
        if (limit < 0) throw new IllegalArgumentException("Negative arrival budget");
        int remaining = Math.min(limit, arrivals.size());
        int accepted = 0;
        while (!closed && remaining-- > 0) {
            var cursor = arrivals.iterator();
            if (!cursor.hasNext()) break;
            var worker = cursor.next();
            cursor.remove();
            var route = routes.get(worker);
            if (route == null) continue;
            if (!current(route.ticket)) {
                route.arrived = false;
                continue;
            }
            arrivals.add(worker);
            if (attemptArrival(route, dispatch)) accepted++;
        }
        return accepted;
    }

    /** Observation-only compatibility helper; native dispatch should use dispatchArrivals. */
    public boolean takeArrival(CitizenTransportOrders.Ticket ticket) {
        checkOwner();
        if (!current(ticket)) return false;
        var route = routes.get(ticket.worker());
        return route != null && route.ticket == ticket && attemptArrival(route, ignored -> true);
    }

    private boolean attemptArrival(Active route, Predicate<CitizenTransportOrders.Ticket> dispatch) {
        if (!route.arrived || !orders.transferReady(route.ticket)) return false;
        try {
            if (!route.host.readyRest().filter(route.goal::equals).isPresent()) {
                route.arrived = false;
                arrivals.remove(route.ticket.worker());
                return false;
            }
            if (!orders.transferReady(route.ticket) || !dispatch.test(route.ticket)) return false;
            remove(route);
            return true;
        } catch (RuntimeException failure) {
            reportFailure(route, failure);
            return false;
        }
    }

    private void remove(Active route) {
        routes.remove(route.ticket.worker());
        arrivals.remove(route.ticket.worker());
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
            if (failure != secondary) failure.addSuppressed(secondary);
        }
        route.retryAt = tick + RETRY_TICKS;
        reportFailure(route, failure);
    }

    private static void reportFailure(Active route, RuntimeException failure) {
        // Reporting must not prevent unrelated routes from progressing.
        try {
            route.host.failed(failure);
        } catch (RuntimeException reportingFailure) {
            if (failure != reportingFailure) failure.addSuppressed(reportingFailure);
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
                else if (failure != problem) failure.addSuppressed(problem);
            }
        }
        routes.clear();
        arrivals.clear();
        if (failure != null) throw failure;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Transport routes belong to another thread");
    }
}
