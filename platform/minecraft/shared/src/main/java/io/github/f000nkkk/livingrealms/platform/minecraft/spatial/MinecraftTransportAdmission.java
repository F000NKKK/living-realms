package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenMotionReservations;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPosition;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportAdmission;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportRoutes;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.MinecraftSavedTransportCargo;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenArrivalFacing;
import io.github.f000nkkk.livingrealms.platform.spatial.WorldSpatialCitizenSession;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import static java.util.Objects.requireNonNull;

/**
 * One owner-turn admission of one resident candidate. Caller supplies authenticated
 * scope, exact designated barrels, protection policy and independent busy checks.
 * No route search is retained across ticks and no journal/native transfer is started.
 * The caller must budget the two local searches and later process route arrival.
 */
final class MinecraftTransportAdmission {
    private MinecraftTransportAdmission() {}

    static Optional<CitizenTransportAdmission.Outcome> tryAdmit(ServerLevel level, Cuboid territory,
            WorldSpatialCitizenSession citizens, CitizenTransportOrders orders, CitizenTransportRoutes routes,
            CitizenTransportOrders.Ticket queued, CitizenPosition.State worker, long day,
            ItemStack sample, BlockPoint sourceBerth, BlockPoint destinationBerth,
            CitizenMotionReservations shared, CitizenArrivalFacing arrivals,
            BooleanSupplier current, Predicate<BlockPoint> cellAllowed,
            Predicate<UUID> busy, Supplier<Set<BlockPoint>> occupied, MemoryBudget memory,
            Runnable save, Consumer<RuntimeException> failures) {
        requireNonNull(save);
        requireNonNull(failures);
        if (!level.getServer().isSameThread() || queued == null || !current.getAsBoolean()) {
            return Optional.empty();
        }
        var resident = worker.identity().citizen();
        var settlement = queued.order().settlement();
        var rest = worker.rest().toOptional().orElse(null);
        if (rest == null || !routes.hasRoom(resident) || busy.test(resident)
                || !citizens.canWork(settlement, resident) || !citizens.matchesRest(settlement, resident, rest)
                || !(level.getEntityInAnyDimension(resident) instanceof CitizenEntity projection)) {
            return Optional.empty();
        }
        var resource = sample.copy();
        var proposal = MinecraftTransportPreflight.inspect(level, orders, queued, territory, worker, day,
                false, resource, sourceBerth, destinationBerth, occupied.get(), current, cellAllowed, memory)
                .orElse(null);
        if (proposal == null) return Optional.empty();

        // The entire bridge is synchronous on the owner. The protection/busy
        // predicates must be pure observations; they must never publish native effects.
        var host = new CitizenTransportAdmission.Host() {
            @Override public boolean ready() {
                return current.getAsBoolean() && !busy.test(resident) && routes.hasRoom(resident)
                        && citizens.canWork(settlement, resident) && citizens.matchesRest(settlement, resident, rest)
                        && level.getEntityInAnyDimension(resident) == projection
                        && projection.level() == level && projection.isAlive() && !projection.isRemoved()
                        && projection.belongsToProjection(settlement)
                        && MinecraftCitizenProjection.atFeet(projection, rest.feet());
            }

            @Override public boolean reserve(CitizenTransportOrders.Ticket ticket) {
                return projection.reserveTransport(orders, ticket, resource);
            }

            @Override public boolean admitRoute(CitizenTransportOrders.Ticket ticket) {
                if (!current.getAsBoolean()) return false;
                var routeHost = new MinecraftTransportRouteHost(level, territory, citizens, orders, ticket,
                        shared, arrivals, current, cellAllowed, occupied, memory, save, failures);
                return routes.admit(ticket, sourceBerth, routeHost);
            }

            @Override public boolean releaseUnpublished(CitizenTransportOrders.Ticket ticket) {
                return projection.releaseUnpublishedTransport(orders, ticket, resource);
            }

            @Override public boolean unclaimed() {
                return MinecraftSavedTransportCargo.liveUnclaimed(level.getServer(), queued.order().id());
            }
        };
        try {
            var result = CitizenTransportAdmission.admit(orders, proposal, host);
            if (result.status() != CitizenTransportAdmission.Status.DEFERRED) save.run();
            return Optional.of(result);
        } catch (RuntimeException | Error failure) {
            // Preserve a possibly changed reservation/checkpoint even when admission
            // throws. Do not mask the original exception if checkpoint request fails.
            if (orders.current(queued.order().id()).orElse(null) != queued) {
                try {
                    save.run();
                } catch (RuntimeException | Error saveFailure) {
                    if (saveFailure != failure) failure.addSuppressed(saveFailure);
                }
            }
            throw failure;
        }
    }
}
