package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterConstructionOrder;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Bounded validation of an initial construction prefix, never a placement permit. */
final class MinecraftVanillaHomeFirstPlacement {
    private static final int MAX_STANCE_TRIES = 8;
    static final int MAX_GROUPS = 24;

    record Rehearsal(BlockPoint stance, int approachSteps, int retreatSteps) {}
    record Prefix(int verified, int planned) {}

    @FunctionalInterface
    interface StanceSight {
        boolean visible(BlockPoint stance, List<BlockPoint> targets, Set<BlockPoint> previous);
    }

    private MinecraftVanillaHomeFirstPlacement() {}

    static List<List<BlockPoint>> groups(MinecraftVanillaHomeWorkPlan plan) {
        return plan.placements().stream().limit(MAX_GROUPS).map(placement -> placement.cells().stream()
                .map(MinecraftVanillaHomeWorkPlan.Cell::point).toList()).toList();
    }

    /** Retain previous groups as solid obstructions; a failed step cannot publish a later one. */
    static Prefix inspectPrefix(Cuboid territory, BlockPoint refuge, List<List<BlockPoint>> groups,
            MemoryBudget budget, CitizenPathSearch.Reader walk, Predicate<BlockPoint> targetFree,
            StanceSight sight) {
        if (groups.isEmpty() || groups.size() > MAX_GROUPS) return new Prefix(0, groups.size());
        var admitted = budget.reserve(VanillaHomeTerrainCache.SCRATCH_BYTES).ok().toOptional();
        if (admitted.isEmpty()) return new Prefix(0, groups.size());
        try (var scratch = admitted.orElseThrow()) {
            var cachedTerrain = new VanillaHomeTerrainCache(refuge, walk);
            return rehearse(territory, refuge, groups, budget, cachedTerrain, targetFree, sight);
        }
    }

    private static Prefix rehearse(Cuboid territory, BlockPoint refuge, List<List<BlockPoint>> groups,
            MemoryBudget budget, CitizenPathSearch.Reader terrain, Predicate<BlockPoint> targetFree,
            StanceSight sight) {
        var previous = new HashSet<BlockPoint>();
        var before = overlay(terrain, previous);
        int verified = 0;
        for (var group : groups) {
            var prior = Set.copyOf(previous);
            if (group.stream().anyMatch(point -> prior.contains(point) || !targetFree.test(point))
                    || inspect(territory, refuge, group, budget, before,
                            stance -> sight.visible(stance, group, prior)).isErr()) break;
            previous.addAll(group);
            verified++;
        }
        return new Prefix(verified, groups.size());
    }

    static CitizenPathSearch.Reader overlay(CitizenPathSearch.Reader walk, Set<BlockPoint> placed) {
        return (from, to) -> clearBody(from, placed) && clearBody(to, placed)
                ? walk.read(from, to) : CitizenPathSearch.Edge.BLOCKED;
    }

    static Result<Rehearsal, CitizenPathSearch.Failure> inspect(Cuboid territory, BlockPoint refuge,
            List<BlockPoint> targets, MemoryBudget budget, CitizenPathSearch.Reader walk,
            Predicate<BlockPoint> visible) {
        if (targets.isEmpty() || targets.size() > 2 || !territory.contains(refuge)
                || (long) refuge.y() + 1 > territory.max().y() || refuge.y() <= territory.min().y()
                || targets.stream().anyMatch(point -> !territory.contains(point))) {
            return err(CitizenPathSearch.Failure.NO_PATH);
        }
        var placed = Set.copyOf(targets);
        if (!clearBody(refuge, placed)) return err(CitizenPathSearch.Failure.NO_PATH);

        // Only level stances and exact integer reach, with no inferred scaffold or new footing.
        int reach = ShelterConstructionOrder.MAX_REACH;
        var candidates = new HashSet<BlockPoint>();
        var first = targets.getFirst();
        for (int dz = -reach; dz <= reach; dz++) {
            for (int dx = -reach; dx <= reach; dx++) {
                long x = (long) first.x() + dx;
                long z = (long) first.z() + dz;
                if (x < territory.min().x() || x > territory.max().x()
                        || z < territory.min().z() || z > territory.max().z()) continue;
                var point = new BlockPoint((int) x, refuge.y(), (int) z);
                if (clearBody(point, placed) && targets.stream().allMatch(target -> closeEnough(target, point))) {
                    candidates.add(point);
                }
            }
        }
        if (candidates.remove(refuge) && visible.test(refuge)) return ok(new Rehearsal(refuge, 0, 0));
        CitizenPathSearch.Reader after = (from, to) ->
                clearBody(from, placed) && clearBody(to, placed) ? walk.read(from, to) : CitizenPathSearch.Edge.BLOCKED;
        boolean incomplete = false;
        for (int i = 0; i < MAX_STANCE_TRIES && !candidates.isEmpty(); i++) {
            var approach = CitizenPathSearch.findAnyConstructionWalk(territory, refuge, candidates, budget, walk);
            if (approach.isErr()) {
                var cause = approach.err().toOptional().orElseThrow();
                return err(incomplete && cause == CitizenPathSearch.Failure.NO_PATH
                        ? CitizenPathSearch.Failure.INCOMPLETE : cause);
            }
            var reached = approach.ok().toOptional().orElseThrow();
            var stance = reached.goal();
            candidates.remove(stance);
            if (!visible.test(stance)) continue;
            var retreat = CitizenPathSearch.findConstructionWalk(territory, stance, refuge, budget, after);
            if (retreat.isOk()) {
                return ok(new Rehearsal(stance, reached.route().distance(),
                        retreat.ok().toOptional().orElseThrow().distance()));
            }
            var reason = retreat.err().toOptional().orElseThrow();
            if (reason == CitizenPathSearch.Failure.MEMORY_REFUSED) return err(reason);
            incomplete |= reason == CitizenPathSearch.Failure.INCOMPLETE;
        }
        return err(incomplete || !candidates.isEmpty()
                ? CitizenPathSearch.Failure.INCOMPLETE : CitizenPathSearch.Failure.NO_PATH);
    }

    private static boolean clearBody(BlockPoint feet, Set<BlockPoint> placed) {
        return !placed.contains(feet) && feet.y() < Integer.MAX_VALUE
                && !placed.contains(new BlockPoint(feet.x(), feet.y() + 1, feet.z()));
    }

    private static boolean closeEnough(BlockPoint target, BlockPoint stance) {
        return Math.abs((long) target.x() - stance.x()) + Math.abs((long) target.y() - stance.y())
                + Math.abs((long) target.z() - stance.z()) <= ShelterConstructionOrder.MAX_REACH;
    }
}
