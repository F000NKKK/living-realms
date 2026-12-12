package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.Comparator;
import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Small, read-only work stand search. This is a goal proposal, not a path or placement permission. */
public final class ShelterWorkStand {

    private ShelterWorkStand() {}

    /**
     * Propose a same-level stance outside the approved footprint and within
     * reach of this exact cell, inside the worker's local routing window.
     * The reader supplies loaded terrain and live
     * occupancy admission; it must not load chunks or edit terrain.
     */
    public static Option<BlockPoint> find(BlockPoint target, BlockPoint workerFeet, Cuboid footprint,
            Cuboid territory, Predicate<BlockPoint> available) {
        // A total ordering makes the proposal independent of immutable-set
        // iteration order, including ties on either horizontal coordinate.
        var ordering = Comparator.<BlockPoint>comparingLong(point -> horizontalDistance(point, workerFeet))
                .thenComparingLong(point -> horizontalDistance(point, target))
                .thenComparingInt(BlockPoint::x)
                .thenComparingInt(BlockPoint::z);
        var best = availableCells(target, workerFeet, footprint, territory, available).stream().min(ordering);
        return best.isEmpty() ? none() : some(best.orElseThrow());
    }

    private static long horizontalDistance(BlockPoint a, BlockPoint b) {
        return Math.abs((long) a.x() - b.x()) + Math.abs((long) a.z() - b.z());
    }

    /** Candidate cells only; a host must still find a route and admit the placement. */
    public static Set<BlockPoint> availableCells(BlockPoint target, BlockPoint workerFeet, Cuboid footprint,
            Cuboid territory, Predicate<BlockPoint> available) {
        return candidates(target, workerFeet, footprint, territory, available, 0);
    }

    /**
     * All eligible stands in the bounded three-dimensional routing window.
     * Each proposed stand must fit the worker's body and support in the territory,
     * be outside the construction volume and be within the exact placement reach.
     * The owner reader checks loaded support, clearance and occupancy. The set
     * is detached and immutable; routing must still validate each directed edge.
     * No scaffolding or terrain changes are proposed.
     */
    public static Set<BlockPoint> availableRouteCells(BlockPoint target, BlockPoint workerFeet, Cuboid footprint,
            Cuboid territory, Predicate<BlockPoint> available) {
        return candidates(target, workerFeet, footprint, territory, available, CitizenPathSearch.VERTICAL_RADIUS);
    }

    private static Set<BlockPoint> candidates(BlockPoint target, BlockPoint workerFeet, Cuboid footprint,
            Cuboid territory, Predicate<BlockPoint> available, int verticalRadius) {
        requireNonNull(target);
        requireNonNull(workerFeet);
        requireNonNull(footprint);
        requireNonNull(territory);
        requireNonNull(available);
        if (!footprint.contains(target) || !territory.contains(footprint.min())
                || !territory.contains(footprint.max()) || !territory.contains(workerFeet)
                || workerFeet.y() <= territory.min().y() || workerFeet.y() >= territory.max().y()) {
            return Set.of();
        }
        int reach = ShelterConstructionOrder.MAX_REACH;
        long bottom = Math.max(Math.max((long) workerFeet.y() - verticalRadius, (long) territory.min().y() + 1),
                (long) target.y() - reach);
        long top = Math.min(Math.min((long) workerFeet.y() + verticalRadius, (long) territory.max().y() - 1),
                (long) target.y() + reach);
        var candidates = new HashSet<BlockPoint>();
        for (long y = bottom; y <= top; y++) {
            int radius = reach - (int) Math.abs(y - target.y());
            collectAtHeight(target, workerFeet, footprint, territory, available, (int) y, radius, candidates);
        }
        return Set.copyOf(candidates);
    }

    private static void collectAtHeight(BlockPoint target, BlockPoint workerFeet, Cuboid footprint,
            Cuboid territory, Predicate<BlockPoint> available, int y, int radius, Set<BlockPoint> candidates) {
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                long travel = Math.abs(dx) + Math.abs(dz);
                if (travel > radius) continue;
                long x = (long) target.x() + dx;
                long z = (long) target.z() + dz;
                if (x < territory.min().x() || x > territory.max().x()
                        || z < territory.min().z() || z > territory.max().z()
                        || Math.abs(x - workerFeet.x()) > CitizenPathSearch.HORIZONTAL_RADIUS
                        || Math.abs(z - workerFeet.z()) > CitizenPathSearch.HORIZONTAL_RADIUS) continue;
                var point = new BlockPoint((int) x, y, (int) z);
                var head = new BlockPoint(point.x(), point.y() + 1, point.z());
                // Both body cells must be outside the construction volume.
                if (footprint.contains(point) || footprint.contains(head) || !available.test(point)) continue;
                candidates.add(point);
            }
        }
    }

    /**
     * Verify a retreat to a distinct host-admitted refuge after adding one solid
     * cell. The new block can obstruct a body column, but is never credited as
     * support. The reader admits existing movement edges only; no world edit,
     * hypothetical jump, or chunk load is needed to discover a trapped worker.
     */
    public static boolean canRetreatAfterPlacement(Cuboid territory, BlockPoint standing,
            BlockPoint refuge, BlockPoint placing, MemoryBudget budget, CitizenPathSearch.Reader reader) {
        if (standing.equals(refuge) || obstructs(placing, standing) || obstructs(placing, refuge)) {
            return false;
        }
        return CitizenPathSearch.find(territory, standing, refuge, budget, (from, to) ->
                // The start was checked above; every later source was an
                // admitted destination. An obstructed column never enters BFS.
                obstructs(placing, to)
                        ? CitizenPathSearch.Edge.BLOCKED : reader.read(from, to)).isOk();
    }

    /**
     * As above, allowing verified one-rung transfers on existing scaffolding.
     * The shaft reader still validates the full native sweep, including bodies
     * that extend beyond the two-cell planning column.
     */
    public static boolean canRetreatViaScaffoldingAfterPlacement(Cuboid territory, BlockPoint standing,
            BlockPoint refuge, BlockPoint placing, MemoryBudget budget, CitizenPathSearch.Reader walk,
            CitizenPathSearch.Reader shaft) {
        return canRetreatViaScaffoldingAfterPlacement(territory, standing, refuge, placing, budget, walk, shaft, false);
    }

    public static boolean canRetreatViaScaffoldingAfterPlacement(Cuboid territory, BlockPoint standing,
            BlockPoint refuge, BlockPoint placing, MemoryBudget budget, CitizenPathSearch.Reader walk,
            CitizenPathSearch.Reader shaft, boolean construction) {
        requireNonNull(walk);
        requireNonNull(shaft);
        // An authored construction stance may already be the refuge. The caller still
        // validates that stance's live body space and footing before native placement.
        if (obstructs(placing, standing) || obstructs(placing, refuge) || (!construction && standing.equals(refuge))) {
            return false;
        }
        CitizenPathSearch.Reader safeWalk = (from, to) ->
                obstructs(placing, to) ? CitizenPathSearch.Edge.BLOCKED : walk.read(from, to);
        CitizenPathSearch.Reader safeShaft = (from, to) ->
                obstructs(placing, to) ? CitizenPathSearch.Edge.BLOCKED : shaft.read(from, to);
        return (construction ? CitizenPathSearch.findConstruction(territory, standing, refuge, budget, safeWalk, safeShaft)
                : CitizenPathSearch.findWithScaffolding(territory, standing, refuge, budget, safeWalk, safeShaft)).isOk();
    }

    private static boolean obstructs(BlockPoint placing, BlockPoint feet) {
        long offset = (long) placing.y() - feet.y();
        return placing.x() == feet.x() && placing.z() == feet.z() && offset >= 0 && offset <= 1;
    }
}
