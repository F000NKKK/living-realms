package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Detached conservative site admission for a new ordinary railway.
 * No excavation, inventory reservation or block placement is authorized.
 * The reader supplies stable, trusted and authorized terrain observations.
 */
public final class VanillaRailSitePreparation {

    private static final int SUPPORT_OFFSET = -1;
    private static final int HEADROOM_BLOCKS = 2;
    public static final int MAX_READS = VanillaRailGeometry.MAX_CELLS * (HEADROOM_BLOCKS + 2);

    public enum Failure {
        INVALID_GEOMETRY, OUTSIDE_CORRIDOR, OVERLAPPING_CORRIDOR, SUPPORT_MISSING, BLOCKED, INCOMPLETE
    }

    /** Immutable work proposal; one new ordinary rail per segment. */
    public record Proposal(List<VanillaRailGeometry.Segment> segments, List<BlockPoint> clearance) {
        public Proposal {
            segments = List.copyOf(segments);
            clearance = List.copyOf(clearance);
        }

        public int railCount() {
            return segments.size();
        }
    }

    private VanillaRailSitePreparation() {}

    /**
     * Reuse the canonical rail geometry validator. Require a solid support
     * directly under each rail cell and two clear blocks above it, including
     * on slopes. CLEARABLE is accepted only as a proposed clearance task,
     * never as support. Reject intersecting columns conservatively.
     * Validate the complete footprint against allowed and excluded bounds
     * before invoking the reader; at most MAX_READS observations.
     */
    public static Result<Proposal, Failure> prepare(List<BlockPoint> route, Cuboid plot, Cuboid excluded,
            ShelterSiteSearch.Reader reader) {
        requireNonNull(plot);
        requireNonNull(excluded);
        requireNonNull(reader);
        var geometry = VanillaRailGeometry.plan(route);
        if (geometry.isErr()) {
            return err(Failure.INVALID_GEOMETRY);
        }
        var segments = geometry.ok().toOptional().orElseThrow();
        var footprint = new HashSet<BlockPoint>();
        for (var segment : segments) {
            var rail = segment.point();
            // Validate before integer arithmetic, even at coordinate extremes.
            if (rail.y() <= plot.min().y() || (long) rail.y() + HEADROOM_BLOCKS > plot.max().y()) {
                return err(Failure.OUTSIDE_CORRIDOR);
            }
            for (int offset = SUPPORT_OFFSET; offset <= HEADROOM_BLOCKS; offset++) {
                var cell = vertical(rail, offset);
                if (!plot.contains(cell) || excluded.contains(cell)) {
                    return err(Failure.OUTSIDE_CORRIDOR);
                }
                if (!footprint.add(cell)) {
                    return err(Failure.OVERLAPPING_CORRIDOR);
                }
            }
        }

        var clearance = new ArrayList<BlockPoint>();
        for (var segment : segments) {
            var rail = segment.point();
            var support = requireNonNull(reader.read(vertical(rail, SUPPORT_OFFSET)));
            if (support == ShelterSiteSearch.Observation.UNAVAILABLE) {
                return err(Failure.INCOMPLETE);
            }
            if (support != ShelterSiteSearch.Observation.SUPPORT) {
                return err(Failure.SUPPORT_MISSING);
            }
            for (int offset = 0; offset <= HEADROOM_BLOCKS; offset++) {
                var cell = vertical(rail, offset);
                var actual = requireNonNull(reader.read(cell));
                if (actual == ShelterSiteSearch.Observation.UNAVAILABLE) {
                    return err(Failure.INCOMPLETE);
                }
                if (actual == ShelterSiteSearch.Observation.CLEARABLE) {
                    clearance.add(cell);
                } else if (actual != ShelterSiteSearch.Observation.CLEAR) {
                    return err(Failure.BLOCKED);
                }
            }
        }
        return ok(new Proposal(segments, clearance));
    }

    private static BlockPoint vertical(BlockPoint point, int offset) {
        return new BlockPoint(point.x(), point.y() + offset, point.z());
    }
}
