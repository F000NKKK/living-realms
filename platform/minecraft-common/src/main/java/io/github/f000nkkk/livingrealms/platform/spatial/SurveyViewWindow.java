package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

import static java.util.Objects.requireNonNull;

/**
 * Owner-thread spatial broad phase. The retained window includes a margin,
 * while submission uses the exact inclusive block visibility bounds.
 */
public final class SurveyViewWindow {

    public static final int RADIUS = 16;
    public static final int MARGIN = 4;
    public static final int RETAINED_RADIUS = RADIUS + MARGIN;

    public record Window(Cuboid visible, Cuboid retained) {

        /** Unit-cube block origin; no temporary point allocation on the render path. */
        public boolean includes(double x, double y, double z) {
            var min = visible.min();
            var max = visible.max();
            return x >= min.x() && x <= max.x()
                    && y >= min.y() && y <= max.y()
                    && z >= min.z() && z <= max.z();
        }
    }

    private BlockPoint center;
    private Window window;

    /** Keep the retained projection while the whole new visible cube still fits. */
    public Window update(BlockPoint next) {
        requireNonNull(next);
        if (window != null && next.equals(center)) {
            return window;
        }
        var visible = bounds(next, RADIUS);
        var retained = window == null ? bounds(next, RETAINED_RADIUS) : window.retained();
        if (!retained.contains(visible.min()) || !retained.contains(visible.max())) {
            retained = bounds(next, RETAINED_RADIUS);
        }
        center = next;
        window = new Window(visible, retained);
        return window;
    }

    public void clear() {
        center = null;
        window = null;
    }

    private static Cuboid bounds(BlockPoint center, int radius) {
        return new Cuboid(new BlockPoint(clamp((long) center.x() - radius),
                clamp((long) center.y() - radius), clamp((long) center.z() - radius)),
                new BlockPoint(clamp((long) center.x() + radius),
                        clamp((long) center.y() + radius), clamp((long) center.z() + radius)));
    }

    private static int clamp(long coordinate) {
        return (int) Math.clamp(coordinate, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }
}
