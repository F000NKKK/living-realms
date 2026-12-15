package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Player-independent transport preflight. One candidate and at most two bounded
 * local path searches per call. No inventory changes, route publication, or
 * worker reservation. Host owns the observation and eventual owner-turn admission.
 */
public final class CitizenTransportDispatch {
    private CitizenTransportDispatch() {}

    public enum Failure {
        STALE_ORDER, INVALID_BERTH, UNAVAILABLE_WORKER, INSUFFICIENT_CAPACITY,
        SOURCE_ROUTE, DESTINATION_ROUTE
    }

    /** Physical counts from the exact selected resource and ordinary stock endpoints. */
    public record Capacity(int available, int destinationRoom, int carrierRoom) {
        public Capacity {
            if (available < 0 || destinationRoom < 0 || carrierRoom < 0) {
                throw new IllegalArgumentException("Negative transport capacity");
            }
        }

        boolean fits(int units) {
            return available >= units && destinationRoom >= units && carrierRoom >= units;
        }
    }

    /** Detached proposal; routes are not permission to move. */
    public record Proposal(CitizenTransportOrders.Ticket queued, UUID worker,
            CitizenRouteTask sourceRoute, CitizenRouteTask destinationRoute, Capacity capacity) {}

    /**
     * The host authenticates settlement scope, both loaded designated barrels,
     * actual resident projection, both berths including standing support and
     * all occupancy, and supplies non-loading route readers. No ServerPlayer
     * is required. Recheck position, capacity and authorization before assignment.
     */
    public static Result<Proposal, Failure> inspect(CitizenTransportOrders orders,
            CitizenTransportOrders.Ticket queued, Cuboid territory, CitizenPosition.State worker,
            long day, boolean busy, BlockPoint sourceBerth, BlockPoint destinationBerth,
            Capacity capacity, MemoryBudget memory,
            CitizenPathSearch.Reader toSource, CitizenPathSearch.Reader toDestination) {
        requireNonNull(orders);
        requireNonNull(territory);
        requireNonNull(worker);
        requireNonNull(capacity);
        requireNonNull(memory);
        requireNonNull(toSource);
        requireNonNull(toDestination);
        if (day < 0) throw new IllegalArgumentException("Negative simulation day");
        if (queued == null || queued.phase() != CitizenTransportOrders.Phase.QUEUED
                || orders.current(queued.order().id()).orElse(null) != queued) return err(Failure.STALE_ORDER);
        var order = queued.order();
        if (!territory.contains(order.source()) || !territory.contains(order.destination())
                || !validBerth(territory, order.source(), sourceBerth)
                || !validBerth(territory, order.destination(), destinationBerth)
                || sourceBerth.equals(order.destination()) || destinationBerth.equals(order.source())) {
            return err(Failure.INVALID_BERTH);
        }
        var resident = worker.identity().citizen();
        if (busy || orders.ownsWorker(resident) || !worker.identity().settlement().equals(order.settlement())
                || !(worker.position() instanceof Some<BlockPoint>(var start))
                || !territory.contains(start) || worker.restOffset() != 0
                || !worker.life().isSomeAnd(life -> life.isAdultAt(day))) {
            return err(Failure.UNAVAILABLE_WORKER);
        }
        if (!capacity.fits(order.units())) return err(Failure.INSUFFICIENT_CAPACITY);
        var sourceTask = CitizenRouteTask.start(start, sourceBerth);
        if (!reachable(territory, sourceTask, memory, toSource)) return err(Failure.SOURCE_ROUTE);
        var destinationTask = CitizenRouteTask.start(sourceBerth, destinationBerth);
        if (!reachable(territory, destinationTask, memory, toDestination)) return err(Failure.DESTINATION_ROUTE);
        return ok(new Proposal(queued, resident, sourceTask, destinationTask, capacity));
    }

    private static boolean reachable(Cuboid territory, CitizenRouteTask task, MemoryBudget memory,
            CitizenPathSearch.Reader reader) {
        if (task.arrived()) return true; // Host independently authenticates the standing berth.
        return CitizenPathSearch.findConstructionWalk(territory, task.expected(), task.goal(), memory, reader)
                .ok().isSomeAnd(task::fits);
    }

    private static boolean validBerth(Cuboid territory, BlockPoint barrel, BlockPoint berth) {
        if (berth == null || !territory.contains(berth)
                || berth.y() <= territory.min().y() || berth.y() >= territory.max().y()) return false;
        long horizontal = Math.abs((long) barrel.x() - berth.x()) + Math.abs((long) barrel.z() - berth.z());
        return horizontal == 1 && Math.abs((long) barrel.y() - berth.y()) <= 1;
    }
}
