package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.knowledge.MaterializedShelter;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildPlan;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.config.ExperimentalFeatures;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite.Sample.*;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static java.util.Objects.requireNonNull;

/** Read-only diagnostic adapter. It neither places blocks nor creates an order or loads a chunk. */
final class MinecraftShelterBuildSnapshot {
    private MinecraftShelterBuildSnapshot() {}

    static Result<List<ShelterBuildPlan.Placement>, ShelterBuildPlan.Failure> inspect(
            ServerLevel level, ServerPlayer player, Cuboid ownedTerritory, Cuboid site,
            BlockPoint refuge, MaterializedShelter blueprint, int attempts, MemoryBudget budget,
            Predicate<BlockPoint> authorized, Set<BlockPoint> occupied) {
        return inspectSchedule(level, player, ownedTerritory, site, refuge, blueprint, attempts, budget,
                authorized, occupied, List.of(), 0).map(ShelterBuildSite.Schedule::permanent);
    }

    /**
     * The owner supplies authorized candidate cells and a separate allowance
     * for the verified full support material. This is still only a diagnostic:
     * it does not reserve stock, select an order, create blocks or permit cleanup.
     */
    static Result<ShelterBuildSite.Schedule, ShelterBuildPlan.Failure> inspectWithSupports(
            ServerLevel level, ServerPlayer player, Cuboid ownedTerritory, Cuboid site,
            BlockPoint refuge, MaterializedShelter blueprint, int attempts, MemoryBudget budget,
            Predicate<BlockPoint> authorized, Set<BlockPoint> occupied, NamespacedId temporaryMaterial,
            List<BlockPoint> supportCandidates, int availableSupports) {
        requireNonNull(temporaryMaterial);
        if (!level.getServer().isSameThread() || !ordinarySupport(temporaryMaterial)) {
            return err(ShelterBuildPlan.Failure.INVALID_INPUT);
        }
        if (supportCandidates.size() > ShelterBuildSite.MAX_TEMPORARY_SUPPORTS) {
            return err(ShelterBuildPlan.Failure.INVALID_INPUT);
        }
        return inspectSchedule(level, player, ownedTerritory, site, refuge, blueprint, attempts, budget,
                authorized, occupied, List.copyOf(supportCandidates), availableSupports);
    }

    /** Bounded read-only route proposal, including access and reverse scaffold cleanup. */
    static Result<ShelterBuildSite.Schedule, ShelterBuildPlan.Failure> inspectAutomaticAccess(
            ServerLevel level, ServerPlayer player, Cuboid ownedTerritory, Cuboid site,
            BlockPoint refuge, MaterializedShelter blueprint, int attempts, MemoryBudget budget,
            Set<BlockPoint> occupied, int possibleSupports) {
        if (!canInspect(level, player, ownedTerritory, site)) return err(ShelterBuildPlan.Failure.INVALID_INPUT);
        return ShelterBuildSite.planAutomatically(blueprint, site, refuge, attempts, budget,
                MinecraftShelterBuildSnapshot::ordinarySupport,
                terrainReader(level, player, point -> true, occupied), possibleSupports, true);
    }

    private static Result<ShelterBuildSite.Schedule, ShelterBuildPlan.Failure> inspectSchedule(
            ServerLevel level, ServerPlayer player, Cuboid ownedTerritory, Cuboid site,
            BlockPoint refuge, MaterializedShelter blueprint, int attempts, MemoryBudget budget,
            Predicate<BlockPoint> authorized, Set<BlockPoint> occupied,
            List<BlockPoint> supportCandidates, int availableSupports) {
        requireNonNull(authorized);
        requireNonNull(occupied);
        if (!canInspect(level, player, ownedTerritory, site)) {
            return err(ShelterBuildPlan.Failure.INVALID_INPUT);
        }
        // The trusted host supplies occupancy and its protection policy. This
        // does not grant authorization or replace live revalidation.
        return ShelterBuildSite.planWithSupports(blueprint, site, refuge, attempts, budget,
                MinecraftShelterBuildSnapshot::ordinarySupport,
                terrainReader(level, player, authorized, occupied), supportCandidates, availableSupports);
    }

    private static boolean canInspect(ServerLevel level, ServerPlayer player, Cuboid ownedTerritory, Cuboid site) {
        return ExperimentalFeatures.enabled() && level.getServer().isSameThread()
                && player.level() == level && !player.isSpectator() && player.mayBuild()
                && ownedTerritory.contains(site.min()) && ownedTerritory.contains(site.max());
    }

    private static ShelterBuildSite.Reader terrainReader(ServerLevel level, ServerPlayer player,
            Predicate<BlockPoint> authorized, Set<BlockPoint> occupied) {
        return point -> {
            var pos = new BlockPos(point.x(), point.y(), point.z());
            if (point.y() < level.getMinY() || (long) point.y() >= (long) level.getMinY() + level.getHeight()
                    || !level.getWorldBorder().isWithinBounds(pos) || !level.mayInteract(player, pos)
                    || !authorized.test(point)) return UNKNOWN;
            var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(point.x(), 16),
                    Math.floorDiv(point.z(), 16));
            if (chunk == null) return UNKNOWN;
            if (occupied.contains(point)) return OBSTRUCTION;
            var state = chunk.getBlockState(pos);
            if (!state.getFluidState().isEmpty()) return OBSTRUCTION;
            var block = state.getBlock();
            if (MinecraftCitizenSpawnProbe.isClear(block)) return OPEN;
            return MinecraftCitizenSpawnProbe.isSupport(block) ? SOLID_SUPPORT : OBSTRUCTION;
        };
    }

    private static boolean ordinarySupport(NamespacedId id) {
        var key = Identifier.fromNamespaceAndPath(id.namespace(), id.path());
        var block = BuiltInRegistries.BLOCK.getValue(key);
        return block != null && key.equals(BuiltInRegistries.BLOCK.getKey(block))
                && MinecraftCitizenSpawnProbe.isSupport(block);
    }
}
