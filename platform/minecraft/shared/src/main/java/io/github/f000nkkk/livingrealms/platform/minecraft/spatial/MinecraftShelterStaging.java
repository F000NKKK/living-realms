package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterPlan;
import io.github.f000nkkk.livingrealms.core.settlement.SettlementRegistry.Settlement;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

import static java.util.Objects.requireNonNull;

/** Detached staging intent. Never a material hold, a placement permit or a persistent order. */
record MinecraftShelterStaging(UUID token, UUID worker, Settlement settlement, BlockPoint marker, boolean capital,
        BlockPoint stock, ShelterPlan plan, Cuboid search, BlockPoint refuge,
        ShelterBuildSite.Schedule schedule, long expires, Phase phase) {
    enum Phase { WALKING, WAITING }

    /** Terminal results keep the saved order inspectable but do not reserve the worker. */
    enum BuilderPhase {
        UNAPPROVED, SAVED, APPROACHING, AT_SCAFFOLD, SAVING_INTENT, INTENT_SAVED, APPLYING_SCAFFOLD, BUILDING_HOME,
        VERIFYING_SCAFFOLD, INTENT_FAILED, SCAFFOLDS_CONFIRMED, MUTATION_STOPPED, SCAFFOLD_UNAVAILABLE, HOME_COMPLETE, HOME_STOPPED;

        boolean holdsWorker() {
            return switch (this) {
                case UNAPPROVED, SAVED, APPROACHING, AT_SCAFFOLD, SAVING_INTENT, INTENT_SAVED,
                        APPLYING_SCAFFOLD, VERIFYING_SCAFFOLD, SCAFFOLDS_CONFIRMED, BUILDING_HOME -> true;
                case INTENT_FAILED, MUTATION_STOPPED, SCAFFOLD_UNAVAILABLE,
                        HOME_COMPLETE, HOME_STOPPED -> false;
            };
        }
    }

    MinecraftShelterStaging {
        requireNonNull(token);
        requireNonNull(worker);
        requireNonNull(settlement);
        requireNonNull(marker);
        requireNonNull(stock);
        requireNonNull(plan);
        requireNonNull(search);
        requireNonNull(refuge);
        requireNonNull(schedule);
        requireNonNull(phase);
    }

    java.util.Optional<BlockPoint> firstScaffoldStance() {
        return schedule.install().isEmpty() ? java.util.Optional.empty()
                : java.util.Optional.of(schedule.install().getFirst().stance());
    }

    long retainedBytes() {
        // Detached spine, bounded placement references, block coordinates and lease metadata.
        return 768L + 80L * (schedule.install().size() + schedule.permanent().size() + schedule.remove().size())
                + 2_048L; // Maximum retained 33-cell live retreat witness and list overhead.
    }

    boolean matches(Settlement current, BlockPoint source, long tick) {
        return tick < expires && matchesSite(current, source);
    }

    boolean matchesSite(Settlement current, BlockPoint source) {
        return settlement.equals(current) && stock.equals(source);
    }

    /** A verified arrival can attempt the exact request until the host admits publication.
     * Pre-admission refusals do not spend the request; live scope and stock checks belong to the host. */
    boolean automaticApprovalDue(java.util.Set<UUID> requests, long tick, long retryAt) {
        return phase == Phase.WAITING && tick < expires && tick >= retryAt && requests.contains(token);
    }

    MinecraftShelterStaging arrived(BlockPoint point, long now, long holdUntil) {
        if (phase != Phase.WALKING || !refuge.equals(point) || now >= expires || holdUntil <= now) {
            throw new IllegalArgumentException("Invalid or expired builder arrival");
        }
        return new MinecraftShelterStaging(token, worker, settlement, marker, capital, stock, plan, search,
                refuge, schedule, holdUntil, Phase.WAITING);
    }
}
