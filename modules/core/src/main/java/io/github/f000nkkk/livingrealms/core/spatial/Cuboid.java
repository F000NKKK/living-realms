package io.github.f000nkkk.livingrealms.core.spatial;

import java.util.Objects;

/** Inclusive block bounds with normalized corners. */
public record Cuboid(BlockPoint min, BlockPoint max) {
    public Cuboid {
        Objects.requireNonNull(min, "min");
        Objects.requireNonNull(max, "max");
        if (min.x() > max.x() || min.y() > max.y() || min.z() > max.z()) {
            throw new IllegalArgumentException("Invalid cuboid bounds");
        }
    }

    public static Cuboid between(BlockPoint a, BlockPoint b) {
        return new Cuboid(
                new BlockPoint(Math.min(a.x(), b.x()), Math.min(a.y(), b.y()), Math.min(a.z(), b.z())),
                new BlockPoint(Math.max(a.x(), b.x()), Math.max(a.y(), b.y()), Math.max(a.z(), b.z())));
    }

    public boolean contains(BlockPoint point) {
        return point.x() >= min.x() && point.x() <= max.x()
                && point.y() >= min.y() && point.y() <= max.y()
                && point.z() >= min.z() && point.z() <= max.z();
    }

    public boolean intersects(Cuboid other) {
        return min.x() <= other.max.x() && max.x() >= other.min.x()
                && min.y() <= other.max.y() && max.y() >= other.min.y()
                && min.z() <= other.max.z() && max.z() >= other.min.z();
    }

    public long volume() {
        long width = (long) max.x() - min.x() + 1;
        long height = (long) max.y() - min.y() + 1;
        long depth = (long) max.z() - min.z() + 1;
        return Math.multiplyExact(Math.multiplyExact(width, height), depth);
    }
}
