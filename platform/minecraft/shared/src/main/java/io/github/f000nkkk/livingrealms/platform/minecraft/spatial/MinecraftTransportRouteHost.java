package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenMotionReservations;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenRouteTask;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenStepMotion;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportMotion;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportRoutes;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenArrivalFacing;
import io.github.f000nkkk.livingrealms.platform.spatial.WorldSpatialCitizenSession;
import net.minecraft.server.level.ServerLevel;

import static java.util.Objects.requireNonNull;

/** Loaded-only route host for one exact ticket. All callbacks run on the world owner. */
final class MinecraftTransportRouteHost implements CitizenTransportRoutes.Host {
    private final ServerLevel level;
    private final Cuboid territory;
    private final WorldSpatialCitizenSession citizens;
    private final CitizenTransportOrders orders;
    private final CitizenTransportOrders.Ticket ticket;
    private final CitizenMotionReservations shared;
    private final CitizenArrivalFacing arrivals;
    private final BooleanSupplier authorized;
    private final Predicate<BlockPoint> cellAllowed;
    private final Supplier<Set<BlockPoint>> occupied;
    private final MemoryBudget memory;
    private final Runnable save;
    private final Consumer<RuntimeException> failures;
    private final BiPredicate<MinecraftTransportRouteHost, BlockPoint> handoff;

    MinecraftTransportRouteHost(ServerLevel level, Cuboid territory, WorldSpatialCitizenSession citizens,
            CitizenTransportOrders orders, CitizenTransportOrders.Ticket ticket,
            CitizenMotionReservations shared, CitizenArrivalFacing arrivals, BooleanSupplier current,
            Predicate<BlockPoint> cellAllowed, Supplier<Set<BlockPoint>> occupied, MemoryBudget memory,
            Runnable save, Consumer<RuntimeException> failures,
            BiPredicate<MinecraftTransportRouteHost, BlockPoint> handoff) {
        this.level = requireNonNull(level);
        this.territory = requireNonNull(territory);
        this.citizens = requireNonNull(citizens);
        this.orders = requireNonNull(orders);
        this.ticket = requireNonNull(ticket);
        this.shared = requireNonNull(shared);
        this.arrivals = requireNonNull(arrivals);
        requireNonNull(current);
        this.authorized = () -> level.getServer().isSameThread() && current.getAsBoolean()
                && orders.current(ticket.order().id()).orElse(null) == ticket
                && ticket.worker() != null
                && (ticket.phase() == CitizenTransportOrders.Phase.TO_SOURCE
                    || ticket.phase() == CitizenTransportOrders.Phase.CARRYING)
                && ticket.order().dimension().toString().equals(level.dimension().identifier().toString())
                && citizens.canWork(ticket.order().settlement(), ticket.worker());
        this.cellAllowed = requireNonNull(cellAllowed);
        this.occupied = requireNonNull(occupied);
        this.memory = requireNonNull(memory);
        this.save = requireNonNull(save);
        this.failures = requireNonNull(failures);
        this.handoff = requireNonNull(handoff);
    }

    @Override public Optional<BlockPoint> readyRest() {
        if (!authorized.getAsBoolean()) return Optional.empty();
        var resident = ticket.worker();
        var settlement = ticket.order().settlement();
        var rest = citizens.rest(resident).toOptional().orElse(null);
        if (rest == null || rest.offset() != 0
                || !(level.getEntityInAnyDimension(resident) instanceof CitizenEntity projection)
                || projection.level() != level || !projection.isAlive() || projection.isRemoved()
                || !projection.belongsToProjection(settlement)) return Optional.empty();
        var adapter = MinecraftCitizenProjection.forTransportMovement(level, territory,
                (id, expected) -> id.equals(resident) && citizens.matchesRest(settlement, id, expected),
                authorized, cellAllowed, arrivals);
        // Only reconcile within a single horizontal step of the actual saved rest.
        // Never teleport a distant or wrong-height projection back into the route.
        var feet = rest.feet();
        double distance = Math.abs(projection.getX() - feet.x()) + Math.abs(projection.getZ() - feet.z());
        if (distance > 1.0 || projection.getY() != feet.y()
                || !adapter.canSettleInPlace(projection, settlement, rest, rest)) return Optional.empty();
        if (!MinecraftCitizenProjection.atFeet(projection, feet)) {
            MinecraftCitizenProjection.settleInPlace(projection, rest);
        }
        projection.stopStepVisual();
        return MinecraftCitizenProjection.atFeet(projection, feet) ? Optional.of(rest.point()) : Optional.empty();
    }

    @Override public Optional<CitizenTransportMotion> startStep(BlockPoint from, BlockPoint goal) {
        if (!authorized.getAsBoolean() || !citizens.matchesRest(ticket.order().settlement(), ticket.worker(),
                new io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition.Rest(from, 0))) {
            return Optional.empty();
        }
        var probe = MinecraftCitizenPathProbe.forTransport(level, territory, authorized, cellAllowed, occupied.get());
        var route = CitizenPathSearch.findConstructionWalk(territory, from, goal, memory, probe)
                .ok().toOptional().orElse(null);
        if (route == null || route.distance() <= 0 || route.distance() > CitizenRouteTask.MAX_STEPS) {
            return Optional.empty();
        }
        return CitizenStepMotion.between(from, route.next()).ok().toOptional()
                .flatMap(motion -> MinecraftTransportMotion.begin(level, territory, citizens, orders,
                        ticket, motion, shared, arrivals, authorized, cellAllowed));
    }

    @Override public boolean handoff(CitizenTransportOrders.Ticket expected, BlockPoint berth) {
        return expected == ticket && handoff.test(this, berth);
    }

    @Override public void requestSave() { save.run(); }
    @Override public void failed(RuntimeException failure) { failures.accept(failure); }
}
