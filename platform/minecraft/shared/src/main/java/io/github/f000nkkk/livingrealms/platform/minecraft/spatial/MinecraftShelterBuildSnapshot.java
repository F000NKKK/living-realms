package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.knowledge.MaterializedShelter;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildPlan;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite;
import io.github.f000nkkk.livingrealms.core.knowledge.ShelterSitePlanning;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.config.ExperimentalFeatures;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.platform.minecraft.item.RealmScaffolding;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.entity.EntityTypeTest;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

import static io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite.Sample.*;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Read-only diagnostic adapter. It neither places blocks nor creates an order or loads a chunk. */
final class MinecraftShelterBuildSnapshot {
    private static final int MAX_OCCUPANTS = 64;
    private static final int MAX_EXISTING_DECK_PROBES = 64;
    private static final int CHUNK_BLOCKS = 16;

    private MinecraftShelterBuildSnapshot() {}

    static Result<List<ShelterBuildPlan.Placement>, ShelterBuildPlan.Failure> inspect(
            ServerLevel level, ServerPlayer player, Cuboid ownedTerritory, Cuboid site,
            BlockPoint refuge, MaterializedShelter blueprint, int attempts, MemoryBudget budget,
            Predicate<BlockPoint> authorized, Set<BlockPoint> occupied) {
        return inspectSchedule(level, player, ownedTerritory, site, refuge, blueprint, attempts, budget,
                authorized, occupied, List.of(), 0, player).map(ShelterBuildSite.Schedule::permanent);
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
                authorized, occupied, List.copyOf(supportCandidates), availableSupports, player);
    }

    /** During staging the verified worker is the moving body, not an obstacle to its own route. */
    static Result<ShelterBuildSite.Schedule, ShelterBuildPlan.Failure> inspectAutomaticAccess(
            ServerLevel level, ServerPlayer player, Cuboid ownedTerritory, Cuboid site,
            BlockPoint refuge, MaterializedShelter blueprint, int attempts, MemoryBudget budget,
            Set<BlockPoint> occupied, int possibleSupports, Entity routeActor) {
        if (!canInspect(level, player, ownedTerritory, site)) return err(ShelterBuildPlan.Failure.INVALID_INPUT);
        // Prefer a complete route that the live level-walking builder can use.
        // Fall back to the existing stepped/scaffold preview on difficult terrain.
        var flat = inspectSchedule(level, player, ownedTerritory, site, refuge, blueprint, attempts, budget,
                point -> true, occupied, List.of(), 0, routeActor);
        if (flat.isOk()) return flat;
        return ShelterBuildSite.planWithScaffolding(blueprint, site, refuge, attempts, budget,
                MinecraftShelterBuildSnapshot::ordinarySupport,
                terrainReader(level, player, site, point -> true, occupied, routeActor), possibleSupports)
                .andThen(schedule -> prepareScaffolds(level, player, ownedTerritory, site, schedule)
                        .map(ignored -> schedule));
    }

    /** The only native registry checks occur on the server owner before worker admission. */
    static ShelterSitePlanning.Admission beginAutomaticAccess(ShelterSitePlanning planning,
            ServerLevel level, ServerPlayer player, Cuboid ownedTerritory, MaterializedShelter blueprint,
            ShelterSitePlanning.Scope scope, int attempts, MemoryBudget budget, int possibleSupports) {
        if (!canInspect(level, player, ownedTerritory, scope.site())) return ShelterSitePlanning.Admission.INVALID;
        return planning.begin(blueprint, scope, attempts, budget, MinecraftShelterBuildSnapshot::ordinarySupport,
                possibleSupports);
    }

    /** Create afresh for an owner pulse; never hand a mutable occupancy capture to the planner worker. */
    static ShelterBuildSite.Reader automaticOwnerReader(ServerLevel level, ServerPlayer player,
            Cuboid ownedTerritory, Cuboid site, Set<BlockPoint> occupied, Entity routeActor) {
        if (!canInspect(level, player, ownedTerritory, site)) return point -> UNKNOWN;
        var reader = terrainReader(level, player, site, site::contains, occupied, routeActor);
        return point -> level.getServer().isSameThread() ? reader.read(point) : UNKNOWN;
    }

    record PreparedScaffold(ShelterBuildSite.SupportAction action, BlockState state) {}

    /** Read-only native replay before showing the complete plan, with exact
     * custom block states available for a later authorized placement step.
     * The overlay is local, so a failed predecessor cannot enable its successor. */
    static Result<List<PreparedScaffold>, ShelterBuildPlan.Failure> prepareScaffolds(
            ServerLevel level, ServerPlayer player, Cuboid ownedTerritory, Cuboid site,
            ShelterBuildSite.Schedule schedule) {
        if (!canInspect(level, player, ownedTerritory, site)
                || schedule.install().size() > ShelterBuildSite.MAX_TEMPORARY_SUPPORTS) {
            return err(ShelterBuildPlan.Failure.INVALID_INPUT);
        }
        if (schedule.install().isEmpty()) return ok(List.of());
        if (!(BuiltInRegistries.BLOCK.getValue(RealmScaffolding.BLOCK_KEY.identifier()) instanceof RealmScaffolding scaffold)) {
            return err(ShelterBuildPlan.Failure.INVALID_INPUT);
        }
        var overlay = new HashMap<BlockPoint, BlockState>();
        var support = new MinecraftScaffoldSupport(position -> {
            var point = new BlockPoint(position.getX(), position.getY(), position.getZ());
            if (!site.contains(point)) return null;
            var staged = overlay.get(point);
            return staged != null ? staged : loadedState(level, player, site::contains, position, point);
        });
        var placements = new ArrayList<PreparedScaffold>(schedule.install().size());
        for (var action : schedule.install()) {
            var point = action.point();
            var state = support.dryPlacement(point.x(), point.y(), point.z(), scaffold);
            if (state == null) return err(ShelterBuildPlan.Failure.NO_SCHEDULE);
            // Future worker writes use the managed variant. The state alone
            // cannot authorize removal: a separate order receipt and native
            // claim must identify this exact installation.
            var managed = state.setValue(RealmScaffolding.MANAGED, true);
            overlay.put(point, managed);
            placements.add(new PreparedScaffold(action, managed));
        }
        return ok(List.copyOf(placements));
    }

    private static Result<ShelterBuildSite.Schedule, ShelterBuildPlan.Failure> inspectSchedule(
            ServerLevel level, ServerPlayer player, Cuboid ownedTerritory, Cuboid site,
            BlockPoint refuge, MaterializedShelter blueprint, int attempts, MemoryBudget budget,
            Predicate<BlockPoint> authorized, Set<BlockPoint> occupied,
            List<BlockPoint> supportCandidates, int availableSupports, Entity routeActor) {
        requireNonNull(authorized);
        requireNonNull(occupied);
        if (!canInspect(level, player, ownedTerritory, site)) {
            return err(ShelterBuildPlan.Failure.INVALID_INPUT);
        }
        // The trusted host supplies occupancy and its protection policy. This
        // does not grant authorization or replace live revalidation.
        return ShelterBuildSite.planWithSupports(blueprint, site, refuge, attempts, budget,
                MinecraftShelterBuildSnapshot::ordinarySupport,
                terrainReader(level, player, site, authorized, occupied, routeActor), supportCandidates, availableSupports);
    }

    private static boolean canInspect(ServerLevel level, ServerPlayer player, Cuboid ownedTerritory, Cuboid site) {
        return ExperimentalFeatures.enabled() && level.getServer().isSameThread()
                && player.level() == level && !player.isSpectator() && player.mayBuild()
                && ownedTerritory.contains(site.min()) && ownedTerritory.contains(site.max());
    }

    private static ShelterBuildSite.Reader terrainReader(ServerLevel level, ServerPlayer player, Cuboid site,
            Predicate<BlockPoint> authorized, Set<BlockPoint> occupied, Entity routeActor) {
        var nativeOccupancy = new NativeOccupancy();
        var decks = new ExistingDecks(level, player, site, authorized);
        return point -> {
            var pos = new BlockPos(point.x(), point.y(), point.z());
            var state = loadedState(level, player, authorized, pos, point);
            if (state == null || !nativeOccupancy.capture(level, routeActor, site)) return UNKNOWN;
            if (occupied.contains(point) || nativeOccupancy.intersects(pos)) return OBSTRUCTION;
            if (!state.getFluidState().isEmpty()) return OBSTRUCTION;
            var block = state.getBlock();
            if (MinecraftCitizenSpawnProbe.isClear(block)) return OPEN;
            if (MinecraftCitizenSpawnProbe.isSupport(block)) return SOLID_SUPPORT;
            return decks.confirm(point, state) ? EXISTING_DECK : OBSTRUCTION;
        };
    }

    static BlockState loadedState(ServerLevel level, ServerPlayer player, Predicate<BlockPoint> authorized,
            BlockPos pos, BlockPoint point) {
        if (point.y() < level.getMinY() || (long) point.y() >= (long) level.getMinY() + level.getHeight()
                || !level.getWorldBorder().isWithinBounds(pos) || !level.mayInteract(player, pos)
                || !authorized.test(point)) return null;
        var chunk = level.getChunkSource().getChunkNow(Math.floorDiv(point.x(), CHUNK_BLOCKS),
                Math.floorDiv(point.z(), CHUNK_BLOCKS));
        return chunk == null ? null : chunk.getBlockState(pos);
    }

    /** Bounded support reads, never treat a cached distance as a verified deck. */
    private static final class ExistingDecks {
        private final MinecraftScaffoldSupport support;
        private int remaining = MAX_EXISTING_DECK_PROBES;

        ExistingDecks(ServerLevel level, ServerPlayer player, Cuboid site, Predicate<BlockPoint> authorized) {
            support = new MinecraftScaffoldSupport(pos -> {
                var point = new BlockPoint(pos.getX(), pos.getY(), pos.getZ());
                return site.contains(point) ? loadedState(level, player, authorized, pos, point) : null;
            });
        }

        boolean confirm(BlockPoint point, BlockState state) {
            if (remaining == 0 || !MinecraftCitizenSpawnProbe.isUsableScaffolding(state)) return false;
            remaining--;
            return support.confirmed(point.x(), point.y(), point.z(), state);
        }
    }

    /**
     * Capture loaded native bodies once, after the planner validates the bounds.
     * The owner stands at the diagnostic refuge and is excluded from that forecast,
     * not from placement's independent live obstruction check.
     */
    static final class NativeOccupancy {
        private boolean sampled;
        private List<AABB> bodies = List.of();

        boolean capture(ServerLevel level, Entity ignored, Cuboid site) {
            if (sampled) return bodies != null;
            sampled = true;
            var min = site.min();
            var max = site.max();
            var area = new AABB(min.x(), min.y(), min.z(), max.x() + 1.0, max.y() + 1.0, max.z() + 1.0);
            var occupants = new ArrayList<Entity>();
            level.getEntities(EntityTypeTest.forClass(Entity.class), area,
                    entity -> entity != ignored && !entity.isRemoved(), occupants, MAX_OCCUPANTS + 1);
            if (occupants.size() > MAX_OCCUPANTS) {
                bodies = null;
                return false;
            }
            bodies = occupants.stream().map(Entity::getBoundingBox).toList();
            return true;
        }

        boolean intersects(BlockPos pos) {
            if (bodies.isEmpty()) return false;
            var cell = new AABB(pos);
            for (AABB body : bodies) {
                if (body.intersects(cell)) return true;
            }
            return false;
        }
    }

    private static boolean ordinarySupport(NamespacedId id) {
        var key = Identifier.fromNamespaceAndPath(id.namespace(), id.path());
        var block = BuiltInRegistries.BLOCK.getValue(key);
        return block != null && key.equals(BuiltInRegistries.BLOCK.getKey(block))
                && MinecraftCitizenSpawnProbe.isSupport(block);
    }
}
