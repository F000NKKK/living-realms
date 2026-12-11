package io.github.f000nkkk.livingrealms.core.knowledge;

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
        requireNonNull(target);
        requireNonNull(workerFeet);
        requireNonNull(footprint);
        requireNonNull(territory);
        requireNonNull(available);
        long height = Math.abs((long) workerFeet.y() - target.y());
        int reach = ShelterConstructionOrder.MAX_REACH;
        if (!footprint.contains(target) || !territory.contains(footprint.min())
                || !territory.contains(footprint.max()) || !territory.contains(workerFeet)
                || workerFeet.y() <= territory.min().y() || workerFeet.y() >= territory.max().y()
                || height > reach) {
            return none();
        }
        int radius = reach - (int) height;
        BlockPoint best = null;
        long cost = Long.MAX_VALUE;
        long distanceToCell = Long.MAX_VALUE;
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
                var point = new BlockPoint((int) x, workerFeet.y(), (int) z);
                var head = new BlockPoint(point.x(), point.y() + 1, point.z());
                // Both body cells must be outside the construction volume.
                if (footprint.contains(point) || footprint.contains(head) || !available.test(point)) continue;
                long walking = Math.abs(x - workerFeet.x()) + Math.abs(z - workerFeet.z());
                if (walking < cost || walking == cost && travel < distanceToCell) {
                    cost = walking;
                    distanceToCell = travel;
                    best = point;
                }
            }
        }
        return best == null ? none() : some(best);
    }
}
