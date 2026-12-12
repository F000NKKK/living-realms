package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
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

/** Bounded set of exterior towers with dry shafts, ground routes and shared visibility checks. */
final class MinecraftVanillaHomeScaffolds {
    private static final int MAX_HEIGHT = 7;
    private static final int MAX_CANDIDATES_PER_TOWER = 6;
    private static final int MAX_TOWERS = 4;
    private static final int MAX_EXTENSION = 2;
    private static final int MAX_SECTIONS = io.github.f000nkkk.livingrealms.core.knowledge.ShelterBuildSite.MAX_TEMPORARY_SUPPORTS;
    private static final int MAX_FOOTPRINT_SIDE = 7;
    private static final int MAX_LIFT_GROUPS = 151;

    record Tower(BlockPoint deck, List<BlockPoint> stances, List<BlockPoint> install, int groundApproach, int groundRetreat) {
        Tower {
            stances = List.copyOf(stances);
            install = List.copyOf(install);
        }
    }

    record Proposal(List<Tower> towers, int covered, int elevatedGroups) {
        Proposal {
            towers = List.copyOf(towers);
        }

        List<BlockPoint> install() {
            return towers.stream().flatMap(tower -> tower.install().stream()).toList();
        }

        List<BlockPoint> cleanup() {
            return install().reversed();
        }

        long extendedTowers() {
            return towers.stream().filter(tower -> tower.stances().size() > 1).count();
        }

        int groundApproach() {
            return towers.stream().mapToInt(Tower::groundApproach).sum();
        }

        int groundRetreat() {
            return towers.stream().mapToInt(Tower::groundRetreat).sum();
        }
    }

    private record Candidate(BlockPoint deck, List<BlockPoint> stances, int potential, long distance) {}

    private record Addition(Tower tower, Set<MinecraftVanillaHomeWorkPlan.Placement> coverage) {}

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
            // Keep the all-tower plan as a baseline. Added sections may reach
            // farther from one tower but leave too little budget for another.
            var baseline = find(work, footprint, territory, landing, budget, walk,
                    nativeState, canOccupy, scaffold, sight, elevated, false);
            var extension = find(work, footprint, territory, landing, budget, walk,
                    nativeState, canOccupy, scaffold, sight, elevated, true);
            return extension.filter(plan -> baseline.isEmpty() || better(plan, baseline.orElseThrow()))
                    .or(() -> baseline);
        } finally {
            lease.close();
        }
    }

    private static java.util.Optional<Proposal> find(MinecraftVanillaHomeWorkPlan work, Cuboid footprint,
            Cuboid territory, BlockPoint landing, MemoryBudget budget, CitizenPathSearch.Reader walk,
            MinecraftScaffoldSupport.LoadedState nativeState, Predicate<BlockPoint> canOccupy,
            ScaffoldingBlock scaffold, MinecraftVanillaHomeFirstPlacement.StanceSight sight,
            List<MinecraftVanillaHomeWorkPlan.Placement> elevated, boolean extensions) {
        var permanent = new HashSet<BlockPoint>();
        for (var placement : work.placements()) for (var cell : placement.cells()) permanent.add(cell.point());
        var towers = new ArrayList<Tower>();
        var staged = new HashSet<BlockPoint>();
        Set<MinecraftVanillaHomeWorkPlan.Placement> covered = Set.of();
        while (towers.size() < MAX_TOWERS && staged.size() < MAX_SECTIONS && covered.size() < elevated.size()) {
            var next = bestAddition(work, footprint, territory, landing, budget, walk,
                    nativeState, canOccupy, scaffold, sight, elevated, towers, staged, covered, permanent, extensions);
            if (next == null) break;
            towers.add(next.tower());
            staged.addAll(next.tower().install());
            covered = next.coverage();
        }
        return towers.isEmpty() ? java.util.Optional.empty()
                : java.util.Optional.of(new Proposal(towers, covered.size(), elevated.size()));
    }

    private static boolean better(Proposal candidate, Proposal baseline) {
        return candidate.covered() > baseline.covered() || candidate.covered() == baseline.covered()
                && candidate.install().size() < baseline.install().size();
    }

    private static Addition bestAddition(MinecraftVanillaHomeWorkPlan work, Cuboid footprint,
            Cuboid territory, BlockPoint landing, MemoryBudget budget, CitizenPathSearch.Reader walk,
            MinecraftScaffoldSupport.LoadedState nativeState, Predicate<BlockPoint> canOccupy,
            ScaffoldingBlock scaffold, MinecraftVanillaHomeFirstPlacement.StanceSight sight,
            List<MinecraftVanillaHomeWorkPlan.Placement> elevated, List<Tower> towers,
            Set<BlockPoint> staged, Set<MinecraftVanillaHomeWorkPlan.Placement> covered, Set<BlockPoint> permanent,
            boolean extensions) {
        var uncovered = elevated.stream().filter(step -> !covered.contains(step)).toList();
        var occupiedDeckAir = new HashSet<BlockPoint>();
        for (var tower : towers) {
            for (var feet : tower.stances()) {
                occupiedDeckAir.add(feet);
                occupiedDeckAir.add(new BlockPoint(feet.x(), feet.y() + 1, feet.z()));
            }
        }
        Addition best = null;
        for (var candidate : candidates(footprint, territory, landing, uncovered, staged, permanent, extensions)) {
            if (best != null && candidate.potential() <= best.coverage().size() - covered.size()) break;
            var deck = candidate.deck();
            var install = dryDeck(new BlockPoint(deck.x(), landing.y(), deck.z()), candidate.stances(), territory,
                    nativeState, point -> !staged.contains(point) && canOccupy.test(point), scaffold, permanent);
            if (install.stream().anyMatch(occupiedDeckAir::contains)) continue;
            if (install.isEmpty() || install.size() > MAX_SECTIONS - staged.size()) continue;
            var route = MinecraftVanillaHomeAccess.inspect(territory, footprint, landing, install.getFirst(),
                    budget, walk).ok().toOptional();
            if (route.isEmpty()) continue;
            var obstructions = new HashSet<>(staged);
            obstructions.addAll(install);
            var revised = visibleGroups(work, candidate.stances(), landing.y(), obstructions, sight);
            if (revised.stream().allMatch(covered::contains)) continue;
            for (var earlier : towers) {
                revised.addAll(visibleGroups(work, earlier.stances(), landing.y(), obstructions, sight));
            }
            if (!revised.containsAll(covered)
                    || (best != null && revised.size() <= best.coverage().size())) continue;
            var legs = route.orElseThrow();
            best = new Addition(new Tower(deck, candidate.stances(), install, legs.approachSteps(), legs.retreatSteps()), revised);
        }
        return best;
    }

    private static List<Candidate> candidates(Cuboid footprint, Cuboid territory, BlockPoint landing,
            List<MinecraftVanillaHomeWorkPlan.Placement> uncovered, Set<BlockPoint> staged, Set<BlockPoint> permanent,
            boolean extensions) {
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
                        || x == landing.x() && z == landing.z()
                        || staged.contains(new BlockPoint((int) x, landing.y(), (int) z))) continue;
                long distance = Math.abs(x - landing.x()) + Math.abs(z - landing.z());
                for (int h = 1; h <= Math.min(MAX_HEIGHT, MAX_SECTIONS - staged.size()); h++) {
                    if ((long) landing.y() + h + 1 > territory.max().y()) break;
                    var deck = new BlockPoint((int) x, landing.y() + h, (int) z);
                    var stances = new ArrayList<BlockPoint>(MAX_EXTENSION + 1);
                    stances.add(deck);
                    addCandidate(candidates, uncovered, deck, stances, distance);
                    if (!extensions) continue;
                    int dx = x < footprint.min().x() ? 1 : x > footprint.max().x() ? -1 : 0;
                    int dz = z < footprint.min().z() ? 1 : z > footprint.max().z() ? -1 : 0;
                    for (int step = 1; step <= MAX_EXTENSION && h + step <= MAX_SECTIONS - staged.size(); step++) {
                        long ax = x + dx * step, az = z + dz * step;
                        if (ax < territory.min().x() || ax > territory.max().x()
                                || az < territory.min().z() || az > territory.max().z()) break;
                        var inward = new BlockPoint((int) ax, deck.y(), (int) az);
                        if (!clearPlannedDeck(inward, territory, permanent) || staged.contains(below(inward))) break;
                        stances.add(inward);
                        addCandidate(candidates, uncovered, deck, stances, distance);
                    }
                }
            }
        }
        var rank = Comparator.comparingInt(Candidate::potential).reversed()
                .thenComparingLong(candidate -> (long) candidate.deck().y() + candidate.stances().size())
                .thenComparingLong(Candidate::distance)
                .thenComparingInt(candidate -> candidate.deck().x()).thenComparingInt(candidate -> candidate.deck().z());
        var ranked = candidates.stream().sorted(rank).toList();
        if (!extensions) return ranked.stream().limit(MAX_CANDIDATES_PER_TOWER).toList();
        var shortlist = new ArrayList<Candidate>(MAX_CANDIDATES_PER_TOWER);
        ranked.stream().filter(candidate -> candidate.stances().size() == 1).limit(2).forEach(shortlist::add);
        for (var candidate : ranked) {
            if (shortlist.size() == MAX_CANDIDATES_PER_TOWER) break;
            if (!shortlist.contains(candidate)) shortlist.add(candidate);
        }
        shortlist.sort(rank);
        return shortlist;
    }

    private static void addCandidate(List<Candidate> candidates, List<MinecraftVanillaHomeWorkPlan.Placement> groups,
            BlockPoint deck, List<BlockPoint> stances, long distance) {
        int potential = (int) groups.stream().filter(step -> stances.stream().anyMatch(stance -> reachable(stance, step, stances.size() > 1))).count();
        if (potential > 0) candidates.add(new Candidate(deck, List.copyOf(stances), potential, distance));
    }

    /** The supported dry stack can be traversed in either direction by a fitting resident. */
    static List<BlockPoint> dryTower(BlockPoint base, BlockPoint deck, Cuboid territory,
            MinecraftScaffoldSupport.LoadedState nativeState, Predicate<BlockPoint> canOccupy, ScaffoldingBlock scaffold) {
        return dryTower(base, deck, territory, nativeState, canOccupy, scaffold, new HashMap<>());
    }

    private static List<BlockPoint> dryTower(BlockPoint base, BlockPoint deck, Cuboid territory,
            MinecraftScaffoldSupport.LoadedState nativeState, Predicate<BlockPoint> canOccupy, ScaffoldingBlock scaffold,
            Map<BlockPoint, BlockState> staged) {
        long height = (long) deck.y() - base.y();
        if (base.x() != deck.x() || base.z() != deck.z() || height < 1 || height > MAX_HEIGHT
                || !territory.contains(base) || !territory.contains(deck)
                || base.y() <= territory.min().y() || deck.y() >= territory.max().y()) return List.of();
        var cells = new ArrayList<BlockPoint>((int) height);
        var support = supportReader(nativeState, staged);
        for (int offset = 0; offset <= height + 1; offset++) {
            int y = base.y() + offset;
            var point = new BlockPoint(base.x(), y, base.z());
            var state = nativeState.read(new BlockPos(point.x(), point.y(), point.z()));
            if (!canOccupy.test(point) || state == null || !state.getFluidState().isEmpty()
                    || !MinecraftCitizenSpawnProbe.isClear(state.getBlock())) return List.of();
            if (y >= deck.y()) continue;
            var next = support.dryPlacement(point.x(), point.y(), point.z(), scaffold);
            if (next == null || next.getValue(ScaffoldingBlock.DISTANCE) != 0) return List.of();
            staged.put(point, next);
            cells.add(point);
        }
        return List.copyOf(cells);
    }

    /** Replays all scaffold supports before offering a walk across a dry, level deck. */
    static List<BlockPoint> dryDeck(BlockPoint base, List<BlockPoint> stances, Cuboid territory,
            MinecraftScaffoldSupport.LoadedState nativeState, Predicate<BlockPoint> canOccupy, ScaffoldingBlock scaffold,
            Set<BlockPoint> permanent) {
        if (stances.isEmpty() || stances.size() > MAX_EXTENSION + 1) return List.of();
        var staged = new HashMap<BlockPoint, BlockState>();
        var tower = dryTower(base, stances.getFirst(), territory, nativeState, canOccupy, scaffold, staged);
        if (tower.isEmpty()) return List.of();
        var install = new ArrayList<>(tower);
        var support = supportReader(nativeState, staged);
        var previous = stances.getFirst();
        for (int i = 1; i < stances.size(); i++) {
            var next = stances.get(i);
            if (previous.y() != next.y() || Math.abs((long) previous.x() - next.x()) + Math.abs((long) previous.z() - next.z()) != 1
                    || !clearPlannedDeck(next, territory, permanent)) return List.of();
            var floor = below(next);
            var head = new BlockPoint(next.x(), next.y() + 1, next.z());
            if (!canOccupy.test(floor) || !open(nativeState, canOccupy, next) || !open(nativeState, canOccupy, head)) {
                return List.of();
            }
            var block = support.dryPlacement(floor.x(), floor.y(), floor.z(), scaffold);
            // Require the documented route back to THIS tower, not a coincidental unrelated anchor.
            if (block == null || block.getValue(ScaffoldingBlock.DISTANCE) != i) return List.of();
            staged.put(floor, block);
            install.add(floor);
            previous = next;
        }
        return List.copyOf(install);
    }

    private static MinecraftScaffoldSupport supportReader(MinecraftScaffoldSupport.LoadedState nativeState,
            Map<BlockPoint, BlockState> staged) {
        return new MinecraftScaffoldSupport(at -> {
            var state = staged.get(new BlockPoint(at.getX(), at.getY(), at.getZ()));
            return state == null ? nativeState.read(at) : state;
        });
    }

    private static boolean open(MinecraftScaffoldSupport.LoadedState nativeState, Predicate<BlockPoint> canOccupy,
            BlockPoint point) {
        var state = nativeState.read(new BlockPos(point.x(), point.y(), point.z()));
        return canOccupy.test(point) && state != null && state.getFluidState().isEmpty()
                && MinecraftCitizenSpawnProbe.isClear(state.getBlock());
    }

    private static boolean clearPlannedDeck(BlockPoint feet, Cuboid territory, Set<BlockPoint> permanent) {
        return territory.contains(feet) && feet.y() > territory.min().y() && feet.y() < territory.max().y()
                && !permanent.contains(below(feet)) && !permanent.contains(feet)
                && !permanent.contains(new BlockPoint(feet.x(), feet.y() + 1, feet.z()));
    }

    private static BlockPoint below(BlockPoint point) {
        return new BlockPoint(point.x(), point.y() - 1, point.z());
    }

    private static boolean elevated(MinecraftVanillaHomeWorkPlan.Placement step, int y) {
        return step.cells().stream().anyMatch(cell -> (long) cell.point().y() - y > ShelterConstructionOrder.MAX_REACH);
    }

    private static boolean reachable(BlockPoint deck, MinecraftVanillaHomeWorkPlan.Placement step, boolean canLookDown) {
        return step.cells().stream().allMatch(cell -> {
            var at = cell.point();
            long dy = (long) at.y() - deck.y();
            return (canLookDown || dy >= 0)
                    && Math.abs((long) at.x() - deck.x()) + Math.abs((long) at.z() - deck.z()) + Math.abs(dy)
                    <= ShelterConstructionOrder.MAX_REACH;
        });
    }

    private static Set<MinecraftVanillaHomeWorkPlan.Placement> visibleGroups(MinecraftVanillaHomeWorkPlan work,
            List<BlockPoint> stances, int groundY, Set<BlockPoint> obstructions,
            MinecraftVanillaHomeFirstPlacement.StanceSight sight) {
        var prior = new HashSet<>(obstructions);
        var visible = new HashSet<MinecraftVanillaHomeWorkPlan.Placement>();
        for (var placement : work.placements()) {
            var cells = placement.cells().stream().map(MinecraftVanillaHomeWorkPlan.Cell::point).toList();
            if (elevated(placement, groundY) && stances.stream().anyMatch(stance ->
                    reachable(stance, placement, stances.size() > 1) && sight.visible(stance, cells, prior))) visible.add(placement);
            prior.addAll(cells);
        }
        return visible;
    }
}
