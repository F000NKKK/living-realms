package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

/** Three-bit orientation of logical corners relative to normalized cuboid bounds. */
public enum CornerOrder {
    NORMAL, X, Y, XY, Z, XZ, YZ, XYZ;

    private static final int X_BIT = 1;
    private static final int Y_BIT = 2;
    private static final int Z_BIT = 4;
    public static final int MASK = X_BIT | Y_BIT | Z_BIT;
    private static final CornerOrder[] BY_BITS = values();

    /** Declaration order is the stable bit layout used on the wire. */
    public int bits() {
        return ordinal();
    }

    /** Extract an already bounded three-bit field, including from a larger packed word. */
    public static CornerOrder fromLowBits(int value) {
        return BY_BITS[value & MASK];
    }

    public static CornerOrder between(BlockPoint first, BlockPoint second) {
        return fromLowBits((first.x() > second.x() ? X_BIT : 0)
                | (first.y() > second.y() ? Y_BIT : 0)
                | (first.z() > second.z() ? Z_BIT : 0));
    }

    public BlockPoint first(Cuboid bounds) {
        var min = bounds.min();
        var max = bounds.max();
        int bits = bits();
        return new BlockPoint((bits & X_BIT) == 0 ? min.x() : max.x(),
                (bits & Y_BIT) == 0 ? min.y() : max.y(),
                (bits & Z_BIT) == 0 ? min.z() : max.z());
    }

    public BlockPoint second(Cuboid bounds) {
        return fromLowBits(bits() ^ MASK).first(bounds);
    }
}
