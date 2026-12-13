package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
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

    /** Close family inferred from known parent records of current residents.
     * Unknown lineage never implies kinship. No separate household graph is retained. */
    public static Set<UUID> family(UUID settlement, UUID citizen, List<CitizenPosition.State> residents) {
        requireNonNull(settlement);
        requireNonNull(citizen);
        requireNonNull(residents);
        var self = residents.stream().filter(row -> row.identity().settlement().equals(settlement)
                && row.identity().citizen().equals(citizen)).findFirst().orElse(null);
        if (self == null) return Set.of();
        var parents = self.lineage().toOptional().orElse(null);
        var result = new HashSet<UUID>();
        if (parents instanceof CitizenLineage.Parents p) {
            result.add(p.mother());
            result.add(p.father());
        }
        for (var row : residents) {
            if (!row.identity().settlement().equals(settlement) || row.identity().citizen().equals(citizen)) continue;
            if (!(row.lineage().toOptional().orElse(null) instanceof CitizenLineage.Parents p)) continue;
            if (p.mother().equals(citizen) || p.father().equals(citizen)) {
                result.add(row.identity().citizen());
                result.add(p.mother().equals(citizen) ? p.father() : p.mother());
            }
            if (parents instanceof CitizenLineage.Parents own
                    && (own.mother().equals(p.mother()) || own.mother().equals(p.father())
                        || own.father().equals(p.mother()) || own.father().equals(p.father()))) {
                result.add(row.identity().citizen());
            }
        }
        result.remove(citizen);
        return Set.copyOf(result);
    }

    public static boolean hasRoom(int beds, int occupantsAndArrivals) {
        if (beds < 0 || occupantsAndArrivals < 0) throw new IllegalArgumentException("Negative home capacity");
        return occupantsAndArrivals < beds;
    }
}
