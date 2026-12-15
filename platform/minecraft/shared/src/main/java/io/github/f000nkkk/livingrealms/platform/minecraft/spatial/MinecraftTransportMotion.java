package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenMotionReservations;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenStepMotion;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportMotion;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenTransportOrders;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.platform.minecraft.entity.CitizenEntity;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenArrivalFacing;
import io.github.f000nkkk.livingrealms.platform.spatial.CitizenStepFacing;
import io.github.f000nkkk.livingrealms.platform.spatial.WorldSpatialCitizenSession;
import net.minecraft.server.level.ServerLevel;

/**
 * Native motion-only bridge for a held transport ticket. It never spawns a
 * resident, requests a chunk, or changes stock. Owner must tick the returned
 * step, exclude competing jobs, validate the route and persist committed rests.
 */
final class MinecraftTransportMotion {
    private MinecraftTransportMotion() {}

    static Optional<CitizenTransportMotion> begin(ServerLevel level, Cuboid territory,
            WorldSpatialCitizenSession citizens, CitizenTransportOrders orders,
            CitizenTransportOrders.Ticket ticket, CitizenStepMotion motion,
            CitizenMotionReservations shared, CitizenArrivalFacing arrivals,
            BooleanSupplier current, Predicate<BlockPoint> cellAllowed) {
        if (!level.getServer().isSameThread() || ticket == null || ticket.worker() == null
                || !ticket.order().dimension().toString().equals(level.dimension().identifier().toString())
                || motion.scaffold() || motion.terrain()) return Optional.empty();
        var resident = ticket.worker();
        var settlement = ticket.order().settlement();
        BooleanSupplier authorized = () -> level.getServer().isSameThread() && current.getAsBoolean()
                && orders.current(ticket.order().id()).orElse(null) == ticket
                && (ticket.phase() == CitizenTransportOrders.Phase.TO_SOURCE
                    || ticket.phase() == CitizenTransportOrders.Phase.CARRYING)
                && citizens.canWork(settlement, resident);
        if (!authorized.getAsBoolean()
                || !(level.getEntityInAnyDimension(resident) instanceof CitizenEntity projection)) {
            return Optional.empty();
        }
        var adapter = MinecraftCitizenProjection.forTransportMovement(level, territory,
                (id, rest) -> id.equals(resident) && citizens.matchesRest(settlement, id, rest),
                authorized, cellAllowed, arrivals);
        var step = CitizenTransportMotion.begin(shared, resident, ticket.order().dimension(), motion,
                new CitizenTransportMotion.Driver() {
                    @Override public boolean valid(CitizenStepMotion expected, int tick) {
                        return adapter.movable(resident, settlement, expected, tick) == projection;
                    }

                    @Override public boolean commit(CitizenStepMotion expected) {
                        return citizens.stepRest(resident, ticket.order().dimension(), expected.startRest(),
                                expected.endRest(), WorldSpatialCitizenSession.MIGRATION_CHUNK_CAPACITY).isOk();
                    }

                    @Override public void publish(CitizenStepMotion.Sample sample) {
                        float previous = projection.getYRot();
                        float yaw = CitizenStepFacing.yaw(previous, sample.x() - projection.getX(),
                                sample.z() - projection.getZ());
                        projection.snapTo(sample.x(), sample.y(), sample.z(), yaw, projection.getXRot());
                        if (yaw != previous) {
                            projection.setYBodyRot(yaw);
                            projection.setYHeadRot(yaw);
                        }
                    }

                    @Override public void interrupted(CitizenStepMotion expected) {
                        if (level.getEntityInAnyDimension(resident) != projection
                                || projection.level() != level || !projection.isAlive()
                                || !projection.belongsToProjection(settlement)) return;
                        projection.stopStepVisual();
                        if (adapter.canSettleInPlace(projection, settlement, expected.startRest(), expected.startRest())) {
                            MinecraftCitizenProjection.settleInPlace(projection, expected.startRest());
                        }
                        // A blocked return corridor is left for normal safe projection reconciliation.
                    }

                    @Override public void arrived(CitizenStepMotion expected) {
                        arrivals.remember(resident, settlement, expected.end(), projection.getYRot());
                        projection.stopStepVisual();
                    }
                });
        if (step.isEmpty()) return step;
        try {
            projection.beginStepVisual(motion);
            return step;
        } catch (RuntimeException | Error failure) {
            try {
                step.orElseThrow().close();
            } catch (RuntimeException | Error recoveryFailure) {
                failure.addSuppressed(recoveryFailure);
            }
            throw failure;
        }
    }
}
