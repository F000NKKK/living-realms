package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterConstructionOrder;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.ScaffoldingBlock;
import net.minecraft.world.level.block.state.BlockState;

/** A single exterior tower proposal, with dry shaft, route and ordered roof visibility checks. */
final class MinecraftVanillaHomeScaffolds {
    private static final int MAX_HEIGHT = 7;
    private static final int MAX_CANDIDATES = 6;
    private static final int MAX_FOOTPRINT_SIDE = 7;
    private static final int MAX_LIFT_GROUPS = 151;

    record Proposal(BlockPoint deck, List<BlockPoint> install, List<BlockPoint> cleanup,
            int groundApproach, int groundRetreat, int covered, int elevatedGroups) {
        Proposal {
            install = List.copyOf(install);
            cleanup = List.copyOf(cleanup);
        }
    }

    private record Candidate(BlockPoint deck, int potential, long distance) {}

    private MinecraftVanillaHomeScaffolds() {}

    static java.util.Optional<Proposal> inspect(MinecraftVanillaHomeWorkPlan work, Cuboid footprint,
            Cuboid territory, BlockPoint landing, MemoryBudget budget, CitizenPathSearch.Reader ground,
            MinecraftScaffoldSupport.LoadedState nativeState, Predicate<BlockPoint> canOccupy,
            ScaffoldingBlock scaffold, MinecraftVanillaHomeFirstPlacement.StanceSight sight) {
        var elevated = work.placements().stream().filter(step -> elevated(step, landing.y())).toList();
        if (elevated.isEmpty() || elevated.size() > MAX_LIFT_GROUPS) return java.util.Optional.empty();
        var reserved = budget.reserve(VanillaHomeTerrainCache.SCRATCH_BYTES).ok().toOptional();
        if (reserved.isEmpty()) return java.util.Optional.empty();
        var lease = reserved.orElseThrow();
        try {
            var walk = new VanillaHomeTerrainCache(landing, ground);
            return find(work, footprint, territory, landing, budget, walk,
                    nativeState, canOccupy, scaffold, sight, elevated);
        } finally {
            lease.close();
        }
    }

    private static java.util.Optional<Proposal> find(MinecraftVanillaHomeWorkPlan work, Cuboid footprint,
            Cuboid territory, BlockPoint landing, MemoryBudget budget, CitizenPathSearch.Reader walk,
            MinecraftScaffoldSupport.LoadedState nativeState, Predicate<BlockPoint> canOccupy,
            ScaffoldingBlock scaffold, MinecraftVanillaHomeFirstPlacement.StanceSight sight,
            List<MinecraftVanillaHomeWorkPlan.Placement> elevated) {
        Proposal best = null;
        for (var candidate : candidates(footprint, territory, landing, elevated)) {
            if (best != null && candidate.potential() <= best.covered()) break;
            var deck = candidate.deck();
            var tower = dryTower(new BlockPoint(deck.x(), landing.y(), deck.z()), deck, territory,
                    nativeState, canOccupy, scaffold);
            if (tower.isEmpty()) continue;
            var route = MinecraftVanillaHomeAccess.inspect(territory, footprint, landing, tower.getFirst(),
                    budget, walk).ok().toOptional();
            if (route.isEmpty()) continue;
            int covered = visibleGroups(work, deck, landing.y(), sight);
            if (covered > 0 && (best == null || covered > best.covered())) {
                var legs = route.orElseThrow();
                best = new Proposal(deck, tower, tower.reversed(), legs.approachSteps(), legs.retreatSteps(),
                        covered, elevated.size());
            }
        }
        return java.util.Optional.ofNullable(best);
    }

    private static List<Candidate> candidates(Cuboid footprint, Cuboid territory, BlockPoint landing,
            List<MinecraftVanillaHomeWorkPlan.Placement> elevated) {
        // Only the four exterior sides are considered; no scaffold blocks inside the plan.
        if ((long) footprint.max().x() - footprint.min().x() >= MAX_FOOTPRINT_SIDE
                || (long) footprint.max().z() - footprint.min().z() >= MAX_FOOTPRINT_SIDE) return List.of();
        var candidates = new ArrayList<Candidate>();
        for (long x = (long) footprint.min().x() - 1; x <= (long) footprint.max().x() + 1; x++) {
            for (long z = (long) footprint.min().z() - 1; z <= (long) footprint.max().z() + 1; z++) {
                boolean outsideX = x < footprint.min().x() || x > footprint.max().x();
                boolean outsideZ = z < footprint.min().z() || z > footprint.max().z();
                if (outsideX == outsideZ || x < territory.min().x() || x > territory.max().x()
                        || z < territory.min().z() || z > territory.max().z()
                        || x == landing.x() && z == landing.z()) continue;
                long distance = Math.abs(x - landing.x()) + Math.abs(z - landing.z());
                for (int h = 1; h <= MAX_HEIGHT; h++) {
                    if ((long) landing.y() + h + 1 > territory.max().y()) break;
                    var deck = new BlockPoint((int) x, landing.y() + h, (int) z);
                    int potential = (int) elevated.stream().filter(step -> reachable(deck, step)).count();
                    if (potential != 0) candidates.add(new Candidate(deck, potential, distance));
                }
            }
        }
        return candidates.stream().sorted(Comparator.comparingInt(Candidate::potential).reversed()
                .thenComparingInt(candidate -> candidate.deck().y()).thenComparingLong(Candidate::distance)
                .thenComparingInt(candidate -> candidate.deck().x()).thenComparingInt(candidate -> candidate.deck().z()))
                .limit(MAX_CANDIDATES).toList();
    }

    /** The supported dry stack can be traversed in either direction by a fitting resident. */
    static List<BlockPoint> dryTower(BlockPoint base, BlockPoint deck, Cuboid territory,
            MinecraftScaffoldSupport.LoadedState nativeState, Predicate<BlockPoint> canOccupy, ScaffoldingBlock scaffold) {
        long height = (long) deck.y() - base.y();
        if (base.x() != deck.x() || base.z() != deck.z() || height < 1 || height > MAX_HEIGHT
                || !territory.contains(base) || !territory.contains(deck)
                || base.y() <= territory.min().y() || deck.y() >= territory.max().y()) return List.of();
        var staged = new ArrayList<BlockState>((int) height);
        var cells = new ArrayList<BlockPoint>((int) height);
        var support = new MinecraftScaffoldSupport(at -> {
            long advance = (long) at.getY() - base.y();
            return at.getX() == base.x() && at.getZ() == base.z() && advance >= 0 && advance < staged.size()
                    ? staged.get((int) advance) : nativeState.read(at);
        });
        for (int offset = 0; offset <= height + 1; offset++) {
            int y = base.y() + offset;
            var point = new BlockPoint(base.x(), y, base.z());
            var state = nativeState.read(new BlockPos(point.x(), point.y(), point.z()));
            if (!canOccupy.test(point) || state == null || !state.getFluidState().isEmpty()
                    || !MinecraftCitizenSpawnProbe.isClear(state.getBlock())) return List.of();
            if (y >= deck.y()) continue;
            var next = support.dryPlacement(point.x(), point.y(), point.z(), scaffold);
            if (next == null || next.getValue(ScaffoldingBlock.DISTANCE) != 0) return List.of();
            staged.add(next);
            cells.add(point);
        }
        return List.copyOf(cells);
    }

    private static boolean elevated(MinecraftVanillaHomeWorkPlan.Placement step, int y) {
        return step.cells().stream().anyMatch(cell -> (long) cell.point().y() - y > ShelterConstructionOrder.MAX_REACH);
    }

    private static boolean reachable(BlockPoint deck, MinecraftVanillaHomeWorkPlan.Placement step) {
        // A ray to a target below the deck could hit the proposed platform itself.
        return step.cells().stream().allMatch(cell -> {
            var at = cell.point();
            long dy = (long) at.y() - deck.y();
            return dy >= 0 && Math.abs((long) at.x() - deck.x()) + Math.abs((long) at.z() - deck.z()) + dy
                    <= ShelterConstructionOrder.MAX_REACH;
        });
    }

    private static int visibleGroups(MinecraftVanillaHomeWorkPlan work, BlockPoint deck, int groundY,
            MinecraftVanillaHomeFirstPlacement.StanceSight sight) {
        var prior = new HashSet<BlockPoint>();
        int covered = 0;
        for (var placement : work.placements()) {
            var cells = placement.cells().stream().map(MinecraftVanillaHomeWorkPlan.Cell::point).toList();
            if (elevated(placement, groundY) && reachable(deck, placement) && sight.visible(deck, cells, prior)) covered++;
            prior.addAll(cells);
        }
        return covered;
    }
}
