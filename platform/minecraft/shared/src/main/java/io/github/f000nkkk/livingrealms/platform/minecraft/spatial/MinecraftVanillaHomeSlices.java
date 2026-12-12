package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;

import io.github.f000nkkk.livingrealms.core.knowledge.ShelterConstructionOrder;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Bounded support/dependency slices; not a path, scaffold design, or permission to write. */
final class MinecraftVanillaHomeSlices {
    enum Phase { FOUNDATION, STRUCTURE, CLOSE_ENTRANCE }
    enum Failure { DISCONNECTED, ENTRANCE }

    record Slice(Phase phase, int y, List<MinecraftVanillaHomeWorkPlan.Placement> placements) {
        Slice {
            placements = List.copyOf(placements);
        }

        boolean needsElevatedStance(BlockPoint landing) {
            return placements.stream().flatMap(group -> group.cells().stream()).anyMatch(cell ->
                    (long) cell.point().y() - landing.y() > ShelterConstructionOrder.MAX_REACH);
        }
    }

    private MinecraftVanillaHomeSlices() {}

    static Result<List<Slice>, Failure> order(List<MinecraftVanillaHomeWorkPlan.Placement> steps,
            Set<BlockPoint> surveyedGround, int floorY) {
        var levels = new TreeMap<Integer, List<MinecraftVanillaHomeWorkPlan.Placement>>();
        var solid = new HashSet<>(surveyedGround);
        // Planned fill is not ground until its own operation has been scheduled.
        for (var step : steps) {
            for (var cell : step.cells()) solid.remove(cell.point());
        }
        MinecraftVanillaHomeWorkPlan.Placement door = null;
        for (var step : steps) {
            if (step.item() == Items.OAK_DOOR) {
                if (door != null || step.cells().size() != 2) return err(Failure.ENTRANCE);
                door = step;
            } else {
                levels.computeIfAbsent(step.cells().getFirst().point().y(), ignored -> new ArrayList<>()).add(step);
            }
        }
        var result = new ArrayList<Slice>(levels.size() + 1);
        for (var level : levels.entrySet()) {
            int y = level.getKey();
            var ordered = resolve(level.getValue(), solid);
            if (ordered.isEmpty()) return err(Failure.DISCONNECTED);
            result.add(new Slice(y < floorY ? Phase.FOUNDATION : Phase.STRUCTURE, y, ordered));
        }
        if (door == null || !solid.containsAll(door.supports())) return err(Failure.ENTRANCE);
        result.add(new Slice(Phase.CLOSE_ENTRANCE, door.cells().getFirst().point().y(), List.of(door)));
        return ok(List.copyOf(result));
    }

    private static List<MinecraftVanillaHomeWorkPlan.Placement> resolve(
            List<MinecraftVanillaHomeWorkPlan.Placement> pending, Set<BlockPoint> solid) {
        var ordered = new ArrayList<MinecraftVanillaHomeWorkPlan.Placement>(pending.size());
        while (!pending.isEmpty()) {
            int before = pending.size();
            for (var iterator = pending.iterator(); iterator.hasNext();) {
                var step = iterator.next();
                if (!solid.containsAll(step.supports())) continue;
                var supports = step.supports();
                if (supports.isEmpty()) {
                    // Early structural connection only. A partial stair cannot be
                    // treated as a walking surface without a separate native check.
                    var adjacent = grip(step.cells().getFirst().point(), solid);
                    if (adjacent == null) continue;
                    supports = List.of(adjacent);
                }
                ordered.add(new MinecraftVanillaHomeWorkPlan.Placement(step.item(), step.cells(), supports));
                for (var cell : step.cells()) {
                    var state = cell.state();
                    if (state.is(Blocks.COBBLESTONE) || state.is(Blocks.OAK_PLANKS)
                            || state.is(Blocks.STRIPPED_OAK_LOG) || state.is(Blocks.OAK_STAIRS)) {
                        solid.add(cell.point());
                    }
                }
                iterator.remove();
            }
            if (pending.size() == before) return List.of();
        }
        return ordered;
    }

    private static BlockPoint grip(BlockPoint p, Set<BlockPoint> solid) {
        if (p.y() > Integer.MIN_VALUE) {
            var below = new BlockPoint(p.x(), p.y() - 1, p.z());
            if (solid.contains(below)) return below;
        }
        for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            long x = (long) p.x() + side.getStepX();
            long z = (long) p.z() + side.getStepZ();
            if (x < Integer.MIN_VALUE || x > Integer.MAX_VALUE || z < Integer.MIN_VALUE || z > Integer.MAX_VALUE) continue;
            var adjacent = new BlockPoint((int) x, p.y(), (int) z);
            if (solid.contains(adjacent)) return adjacent;
        }
        return null;
    }
}
