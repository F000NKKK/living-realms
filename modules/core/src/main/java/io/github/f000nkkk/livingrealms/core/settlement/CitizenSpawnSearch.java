package io.github.f000nkkk.livingrealms.core.settlement;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Bounded terrain candidate search, independent of physical entity creation. */
public final class CitizenSpawnSearch {

    public static final int HORIZONTAL_RADIUS = 2;
    public static final int VERTICAL_RADIUS = 1;
    public static final int MAX_PROBES = (2 * HORIZONTAL_RADIUS + 1)
            * (2 * HORIZONTAL_RADIUS + 1) * (2 * VERTICAL_RADIUS + 1);

    public enum Observation { CANDIDATE, BLOCKED, UNAVAILABLE }

    public enum Failure { ANCHOR_OUTSIDE, NO_CANDIDATE, INCOMPLETE }

    @FunctionalInterface
    public interface Reader {
        Observation read(BlockPoint feet);
    }

    private CitizenSpawnSearch() {}

    /**
     * Search the clipped neighborhood in increasing Y, Z, X order.
     * Each candidate's support block and head block must also be in bounds.
     * Reader must be authorized, owner-local and loaded-only. Unavailable
     * observations cannot establish absence, but do not invalidate a later
     * positive observation. No world writes or retained scratch.
     */
    public static Result<BlockPoint, Failure> find(Cuboid territory, BlockPoint anchor, Reader reader) {
        requireNonNull(territory);
        requireNonNull(anchor);
        requireNonNull(reader);
        if (!territory.contains(anchor)) {
            return err(Failure.ANCHOR_OUTSIDE);
        }
        // Long arithmetic keeps the clipped ranges and loop increments safe
        // even at the full signed block-coordinate limits.
        long minX = Math.max(territory.min().x(), (long) anchor.x() - HORIZONTAL_RADIUS);
        long maxX = Math.min(territory.max().x(), (long) anchor.x() + HORIZONTAL_RADIUS);
        long minY = Math.max((long) territory.min().y() + 1, (long) anchor.y() - VERTICAL_RADIUS);
        long maxY = Math.min((long) territory.max().y() - 1, (long) anchor.y() + VERTICAL_RADIUS);
        long minZ = Math.max(territory.min().z(), (long) anchor.z() - HORIZONTAL_RADIUS);
        long maxZ = Math.min(territory.max().z(), (long) anchor.z() + HORIZONTAL_RADIUS);
        boolean incomplete = false;
        for (long y = minY; y <= maxY; y++) {
            for (long z = minZ; z <= maxZ; z++) {
                for (long x = minX; x <= maxX; x++) {
                    var point = new BlockPoint((int) x, (int) y, (int) z);
                    var observation = requireNonNull(reader.read(point));
                    if (observation == Observation.CANDIDATE) {
                        return ok(point);
                    }
                    if (observation == Observation.UNAVAILABLE) {
                        incomplete = true;
                    }
                }
            }
        }
        return err(incomplete ? Failure.INCOMPLETE : Failure.NO_CANDIDATE);
    }
}
