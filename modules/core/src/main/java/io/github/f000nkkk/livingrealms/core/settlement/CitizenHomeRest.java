package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

import static java.util.Objects.requireNonNull;

/** Small policy for voluntary nighttime shelter visits; no permanent bed ownership. */
public final class CitizenHomeRest {
    public static final int NIGHT_START = 13000;
    public static final int NIGHT_END = 23000;
    public static final int MAX_HOME_CHECKS = 2;

    private CitizenHomeRest() {}

    public static boolean night(long tick) {
        if (tick < 0) return false;
        long phase = tick % CitizenSchoolPolicy.DAY_TICKS;
        return phase >= NIGHT_START && phase < NIGHT_END;
    }

    /** Candidate standing cells in the local level-walking window, not a path approval. */
    public static List<BlockPoint> goals(Cuboid interior, BlockPoint start) {
        requireNonNull(interior);
        requireNonNull(start);
        if (!interior.fitsVolume(9) || interior.min().y() != interior.max().y()
                || start.y() != interior.min().y()) return List.of();
        var result = new ArrayList<BlockPoint>(9);
        for (long z = interior.min().z(); z <= interior.max().z(); z++) {
            for (long x = interior.min().x(); x <= interior.max().x(); x++) {
                if (Math.abs(x - start.x()) <= CitizenPathSearch.HORIZONTAL_RADIUS
                        && Math.abs(z - start.z()) <= CitizenPathSearch.HORIZONTAL_RADIUS) {
                    result.add(new BlockPoint((int) x, start.y(), (int) z));
                }
            }
        }
        return List.copyOf(result);
    }

    public static boolean hasRoom(int beds, int occupantsAndArrivals) {
        if (beds < 0 || occupantsAndArrivals < 0) throw new IllegalArgumentException("Negative home capacity");
        return occupantsAndArrivals < beds;
    }
}
