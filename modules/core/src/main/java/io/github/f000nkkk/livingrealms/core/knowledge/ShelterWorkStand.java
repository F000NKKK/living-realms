package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.HashSet;
import java.util.Set;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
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
        BlockPoint best = null;
        long cost = Long.MAX_VALUE;
        long distanceToCell = Long.MAX_VALUE;
        for (var point : availableCells(target, workerFeet, footprint, territory, available)) {
            long walk = Math.abs((long) point.x() - workerFeet.x()) + Math.abs((long) point.z() - workerFeet.z());
            long reach = Math.abs((long) point.x() - target.x()) + Math.abs((long) point.z() - target.z());
            if (walk < cost || walk == cost && (reach < distanceToCell
                    || reach == distanceToCell && (point.x() < best.x()
                    || point.x() == best.x() && point.z() < best.z()))) {
                cost = walk;
                distanceToCell = reach;
                best = point;
            }
        }
        return best == null ? none() : some(best);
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
}
