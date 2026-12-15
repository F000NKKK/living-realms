package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenMotionReservations;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportAdmission;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportRoutes;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportSealing;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportTransfers;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenArrivalFacing;
import io.github.f000nkkk.livingrealms.platform.spatial.WorldSpatialCitizenSession;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import static java.util.Objects.requireNonNull;

/** One owner-turn probe, at most two local path searches; no player dependency.
 * Missing authority, missing projection order or blocked berths defer the order.
 * Never equate territory membership or an ordinary barrel with inventory rights. */
final class MinecraftTransportScheduler {
    static final int BERTHS = 12;
    static final int VARIANTS = BERTHS * BERTHS;

    private MinecraftTransportScheduler() {}

    /**
     * Provider independently authenticates the exact order, founder/polity, both
     * designated stock endpoints and native protection policy. It must not infer
     * permission from the order or the resident. Current must remain valid across
     * assignment and carrying phases, and recheck designation and authorization.
     * Cell policy covers the entire requested standing/path column and endpoints.
     * All callbacks are owner-side and must be nonmutating, except save/failure.
     */
    record Scope(ServerLevel level, Cuboid territory, ItemStack sample,
            BooleanSupplier current, Predicate<BlockPoint> cellAllowed,
            Function<UUID, Set<BlockPoint>> occupied) {
        Scope {
            requireNonNull(level);
            requireNonNull(territory);
            sample = requireNonNull(sample).copy();
            requireNonNull(current);
            requireNonNull(cellAllowed);
            requireNonNull(occupied);
        }
    }

    static Optional<CitizenTransportAdmission.Outcome> probe(
            WorldSpatialCitizenSession citizens, CitizenTransportOrders orders,
            CitizenTransportRoutes routes, CitizenTransportTransfers transfers,
            CitizenTransportSealing sealing, CitizenMotionReservations shared, CitizenArrivalFacing arrivals,
            Function<CitizenTransportOrders.Order, Optional<Scope>> authorize, Predicate<UUID> busy,
            MemoryBudget memory, Runnable save, Consumer<RuntimeException> failures) {
        int count = citizens.count();
        var selected = orders.nextDispatchProbe(count, VARIANTS).orElse(null);
        if (selected == null) return Optional.empty();
        var ticket = selected.queued();
        var order = ticket.order();
        var scope = authorize.apply(order).orElse(null);
        if (scope == null || !scope.level().getServer().isSameThread() || !scope.current().getAsBoolean()
                || !scope.territory().contains(order.source()) || !scope.territory().contains(order.destination())
                || !order.dimension().toString().equals(scope.level().dimension().identifier().toString())) {
            return Optional.empty();
        }
        var candidate = citizens.transportCandidate(selected.residentIndex(), count).orElse(null);
        if (candidate == null || !candidate.settlement().id().equals(order.settlement())
                || !candidate.settlement().dimension().equals(order.dimension())
                || !citizens.projectionLocationCurrent(candidate)) return Optional.empty();
        var worker = candidate.state();
        var resident = worker.identity().citizen();
        if (busy.test(resident) || !routes.hasRoom(resident) || !citizens.canWork(order.settlement(), resident)) {
            return Optional.empty();
        }
        var from = berth(order.source(), selected.variant() / BERTHS).orElse(null);
        var to = berth(order.destination(), selected.variant() % BERTHS).orElse(null);
        if (from == null || to == null || !scope.territory().contains(from) || !scope.territory().contains(to)
                || from.equals(order.destination()) || to.equals(order.source())) return Optional.empty();
        return MinecraftTransportAdmission.tryAdmit(scope.level(), scope.territory(), citizens, orders,
                routes, transfers, sealing, ticket, worker, citizens.day(), scope.sample(), from, to,
                shared, arrivals, scope.current(), point -> scope.cellAllowed().test(point)
                        && citizens.transportCellFree(order.settlement(), resident, point), busy,
                () -> scope.occupied().apply(resident), memory, save, failures);
    }

    /** Four adjacent columns, each at the endpoint height, then one below and above. */
    static Optional<BlockPoint> berth(BlockPoint endpoint, int index) {
        if (index < 0 || index >= BERTHS) throw new IllegalArgumentException("Invalid berth index");
        int dx = switch (index % 4) { case 0 -> 1; case 1 -> -1; default -> 0; };
        int dz = switch (index % 4) { case 2 -> 1; case 3 -> -1; default -> 0; };
        int dy = switch (index / 4) { case 1 -> -1; case 2 -> 1; default -> 0; };
        try {
            return Optional.of(new BlockPoint(Math.addExact(endpoint.x(), dx),
                    Math.addExact(endpoint.y(), dy), Math.addExact(endpoint.z(), dz)));
        } catch (ArithmeticException outsideCoordinateRange) {
            return Optional.empty();
        }
    }
}
