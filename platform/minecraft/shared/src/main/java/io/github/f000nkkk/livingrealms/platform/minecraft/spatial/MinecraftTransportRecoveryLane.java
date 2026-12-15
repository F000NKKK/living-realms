package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenMotionReservations;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportRoutes;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportTransfers;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenArrivalFacing;
import io.github.f000nkkk.livingrealms.platform.spatial.WorldSpatialCitizenSession;

/** Bounded owner-side readback of independently selected sealed transport evidence.
 * Only exact AFTER changes domain metadata. No item mutation or journal replay. */
final class MinecraftTransportRecoveryLane implements AutoCloseable {
    private static final int CAPACITY = 16;
    private final CitizenTransportOrders orders;
    private final LinkedHashMap<UUID, Pending> active = new LinkedHashMap<>();
    private boolean closed;

    private record Pending(CitizenTransportOrders.Ticket ticket, CitizenEntity worker,
            CitizenEntity.TransportReview review, CitizenTransportOrders.Transfer transfer) {}

    MinecraftTransportRecoveryLane(CitizenTransportOrders orders) { this.orders = orders; }

    void begin(CitizenTransportSealing sealing,
            Function<CitizenTransportOrders.Order, Optional<MinecraftTransportScheduler.Scope>> authorize,
            Consumer<RuntimeException> failures) {
        if (closed || active.size() >= CAPACITY) return;
        var ticket = orders.nextReviewCandidate().orElse(null);
        if (ticket == null || active.containsKey(ticket.order().id())) return;
        var selection = orders.recoverySelection(ticket).orElse(null);
        if (selection == null) return;
        try {
            var scope = authorize.apply(ticket.order()).orElse(null);
            if (scope == null || !scope.current().getAsBoolean()) return;
            var worker = worker(scope, ticket);
            if (worker == null) return;
            var review = worker.beginTransportReview(orders, ticket, sealing).orElse(null);
            if (review != null) active.put(ticket.order().id(), new Pending(ticket, worker, review, selection.transfer()));
        } catch (RuntimeException failure) {
            failures.accept(failure);
        }
    }

    void poll(int budget, Function<CitizenTransportOrders.Order, Optional<MinecraftTransportScheduler.Scope>> authorize,
            Runnable save, Consumer<RuntimeException> failures) {
        int remaining = Math.min(budget, active.size());
        while (!closed && remaining-- > 0) {
            var entry = active.pollFirstEntry();
            if (entry == null) break;
            var pending = entry.getValue();
            try {
                var ticket = pending.ticket();
                var scope = authorize.apply(ticket.order()).orElse(null);
                if (scope == null || !scope.current().getAsBoolean()
                        || orders.current(ticket.order().id()).orElse(null) != ticket
                        || worker(scope, ticket) != pending.worker()) {
                    abandon(pending);
                    continue;
                }
                var endpoint = pending.transfer() == CitizenTransportOrders.Transfer.PICKUP
                        ? ticket.order().source() : ticket.order().destination();
                var barrel = MinecraftTransportPreflight.barrel(scope.level(), scope.territory(), endpoint, scope.cellAllowed());
                if (barrel == null) {
                    abandon(pending);
                    continue;
                }
                var state = pending.transfer() == CitizenTransportOrders.Transfer.PICKUP
                        ? pending.worker().recoverTransportPickup(orders, pending.review(), barrel, true)
                        : pending.worker().recoverTransportDeposit(orders, pending.review(), barrel, true);
                if (state == CitizenEntity.TransportReviewState.WAITING) {
                    active.put(entry.getKey(), pending);
                } else if (state == CitizenEntity.TransportReviewState.AFTER) {
                    save.run();
                } else {
                    abandon(pending);
                }
            } catch (RuntimeException failure) {
                abandon(pending);
                failures.accept(failure);
            }
        }
    }

    /** At most one local search; a recovered carrying ticket never enters pickup admission. */
    boolean resume(WorldSpatialCitizenSession citizens, CitizenTransportRoutes routes, CitizenTransportTransfers transfers,
            CitizenTransportSealing sealing, CitizenMotionReservations shared, CitizenArrivalFacing arrivals,
            Function<CitizenTransportOrders.Order, Optional<MinecraftTransportScheduler.Scope>> authorize,
            MemoryBudget memory, Runnable save, Consumer<RuntimeException> failures) {
        if (closed) return false;
        var probe = orders.nextCarryingProbe(MinecraftTransportScheduler.BERTHS).orElse(null);
        if (probe == null) return false;
        var ticket = probe.ticket();
        if (!orders.transferReady(ticket) || !routes.hasRoom(ticket.worker()) || transfers.owns(ticket.worker())) return false;
        var scope = authorize.apply(ticket.order()).orElse(null);
        if (scope == null || !scope.current().getAsBoolean() || worker(scope, ticket) == null
                || !citizens.canWork(ticket.order().settlement(), ticket.worker())
                || !citizens.prepareTransportOccupancy()) return false;
        var goal = MinecraftTransportScheduler.berth(ticket.order().destination(), probe.variant()).orElse(null);
        if (goal == null || goal.equals(ticket.order().source())) return false;
        Predicate<BlockPoint> allowed = point -> scope.cellAllowed().test(point)
                && citizens.transportCellFree(ticket.order().settlement(), ticket.worker(), point);
        var host = MinecraftTransportAdmission.routeHost(scope.level(), scope.territory(), citizens, orders,
                routes, transfers, sealing, ticket, scope.sample(), goal, shared, arrivals, scope.current(), allowed,
                () -> scope.occupied().apply(ticket.worker()), memory, save, failures);
        var rest = host.readyRest().orElse(null);
        if (rest == null) return false;
        var reader = MinecraftCitizenPathProbe.forTransport(scope.level(), scope.territory(),
                scope.current(), allowed, scope.occupied().apply(ticket.worker()));
        if (reader.standing(goal) != CitizenPathSearch.Edge.PASSABLE) return false;
        if (rest.equals(goal) || CitizenPathSearch.findConstructionWalk(scope.territory(), rest, goal, memory, reader).isOk()) {
            routes.admit(ticket, goal, host);
        }
        return true;
    }

    private static CitizenEntity worker(MinecraftTransportScheduler.Scope scope, CitizenTransportOrders.Ticket ticket) {
        var entity = scope.level().getEntityInAnyDimension(ticket.worker());
        return entity instanceof CitizenEntity resident && resident.level() == scope.level()
                && resident.isAlive() && !resident.isRemoved() && resident.belongsToProjection(ticket.order().settlement())
                ? resident : null;
    }

    private static void abandon(Pending pending) {
        pending.worker().abandonTransportReview(pending.review());
    }

    @Override public void close() {
        closed = true;
        for (var pending : active.values()) abandon(pending);
        active.clear();
    }
}
