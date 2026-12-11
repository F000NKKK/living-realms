package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

/** Integer Chebyshev distance to inclusive bounds; large zones containing the origin have distance zero. */
final class OverlayDistance {

    private OverlayDistance() {}

    static BlockPoint center(Cuboid bounds) {
        return new BlockPoint(midpoint(bounds.min().x(), bounds.max().x()),
                midpoint(bounds.min().y(), bounds.max().y()), midpoint(bounds.min().z(), bounds.max().z()));
    }

    static long toBounds(BlockPoint origin, Cuboid bounds) {
        return Math.max(axis(origin.x(), bounds.min().x(), bounds.max().x()),
                Math.max(axis(origin.y(), bounds.min().y(), bounds.max().y()),
                        axis(origin.z(), bounds.min().z(), bounds.max().z())));
    }

    private static long axis(int point, int low, int high) {
        return Math.max(0L, Math.max((long) low - point, (long) point - high));
    }

    private static int midpoint(int low, int high) {
        return (int) (low + ((long) high - low) / 2);
    }
}
