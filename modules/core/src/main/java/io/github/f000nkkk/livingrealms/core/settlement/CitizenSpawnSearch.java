package io.github.f000nkkk.livingrealms.core.settlement;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;
import static java.util.Objects.requireNonNull;

/** Bounded terrain candidate search, independent of physical entity creation. */
public final class CitizenSpawnSearch {

    public static final int HORIZONTAL_RADIUS = 2;
    public static final int VERTICAL_RADIUS = 1;
    public static final int MAX_PROBES = (2 * HORIZONTAL_RADIUS + 1)
            * (2 * HORIZONTAL_RADIUS + 1) * (2 * VERTICAL_RADIUS + 1);

    /** Founder placement widens only if the ordinary neighborhood cannot fit the crew. */
    public static final int FOUNDING_HORIZONTAL_RADIUS = HORIZONTAL_RADIUS + 1;
    public static final int FOUNDING_VERTICAL_RADIUS = VERTICAL_RADIUS + 1;
    public static final int MAX_FOUNDING_PROBES = (2 * FOUNDING_HORIZONTAL_RADIUS + 1)
            * (2 * FOUNDING_HORIZONTAL_RADIUS + 1) * (2 * FOUNDING_VERTICAL_RADIUS + 1);

    public enum Observation { CANDIDATE, BLOCKED, UNAVAILABLE }

    public enum Failure { ANCHOR_OUTSIDE, NO_CANDIDATE, INCOMPLETE }

    @FunctionalInterface
    public interface Reader {
        Observation read(BlockPoint feet);
    }

    /** True for the recovery neighborhood, including a changed height in the original cell. */
    public static boolean withinRecovery(BlockPoint origin, BlockPoint candidate) {
        return Math.abs((long) candidate.x() - origin.x()) <= HORIZONTAL_RADIUS
                && Math.abs((long) candidate.y() - origin.y()) <= VERTICAL_RADIUS
                && Math.abs((long) candidate.z() - origin.z()) <= HORIZONTAL_RADIUS;
    }

    /** Closest loaded, admitted rest by squared 3D distance; ties follow Y, Z, X order. */
    public static Option<CitizenPosition.Rest> nearestRest(
            Cuboid territory, CitizenPosition.Rest origin,
            Function<BlockPoint, Option<CitizenPosition.Rest>> reader) {
        requireNonNull(territory);
        requireNonNull(origin);
        requireNonNull(reader);
        var anchor = origin.point();
        var feet = origin.feet();
        CitizenPosition.Rest best = null;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (long y = Math.max(territory.min().y(), (long) anchor.y() - VERTICAL_RADIUS);
                y <= Math.min(territory.max().y(), (long) anchor.y() + VERTICAL_RADIUS); y++) {
            for (long z = Math.max(territory.min().z(), (long) anchor.z() - HORIZONTAL_RADIUS);
                    z <= Math.min(territory.max().z(), (long) anchor.z() + HORIZONTAL_RADIUS); z++) {
                for (long x = Math.max(territory.min().x(), (long) anchor.x() - HORIZONTAL_RADIUS);
                        x <= Math.min(territory.max().x(), (long) anchor.x() + HORIZONTAL_RADIUS); x++) {
                    var point = new BlockPoint((int) x, (int) y, (int) z);
                    var candidate = reader.apply(point).toOptional().orElse(null);
                    if (candidate == null || candidate.equals(origin) || !candidate.point().equals(point)) continue;
                    var at = candidate.feet();
                    double dx = at.x() - feet.x(), dy = at.y() - feet.y(), dz = at.z() - feet.z();
                    double distance = dx * dx + dy * dy + dz * dz;
                    if (distance < bestDistance) {
                        bestDistance = distance;
                        best = candidate;
                    }
                }
            }
        }
        return fromNullable(best);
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
        return findDistinct(territory, anchor, 1, reader).map(List::getFirst);
    }

    /** Looks for distinct spaces in one bounded scan instead of rescanning for each citizen. */
    public static Result<List<BlockPoint>, Failure> findDistinct(
            Cuboid territory, BlockPoint anchor, int count, Reader reader) {
        requireNonNull(territory);
        requireNonNull(anchor);
        requireNonNull(reader);
        if (count < 1 || count > MAX_PROBES) throw new IllegalArgumentException("Invalid placement count");
        if (!territory.contains(anchor)) {
            return err(Failure.ANCHOR_OUTSIDE);
        }
        var scan = new Scan(count);
        scan.visit(territory, anchor, HORIZONTAL_RADIUS, VERTICAL_RADIUS, false, reader);
        if (scan.complete()) return ok(List.copyOf(scan.candidates));
        return err(scan.incomplete ? Failure.INCOMPLETE : Failure.NO_CANDIDATE);
    }

    /** Partial positive observations can be used after founding, never for a full-crew preview. */
    public record FoundingSurvey(List<BlockPoint> candidates, boolean incomplete) {}

    public static Result<FoundingSurvey, Failure> surveyFounding(
            Cuboid territory, BlockPoint anchor, int count, Reader reader) {
        requireNonNull(territory);
        requireNonNull(anchor);
        requireNonNull(reader);
        if (count < 1 || count > MAX_PROBES) throw new IllegalArgumentException("Invalid placement count");
        if (!territory.contains(anchor)) return err(Failure.ANCHOR_OUTSIDE);
        var scan = new Scan(count);
        scan.visit(territory, anchor, HORIZONTAL_RADIUS, VERTICAL_RADIUS, false, reader);
        if (!scan.complete()) {
            scan.visit(territory, anchor, FOUNDING_HORIZONTAL_RADIUS, FOUNDING_VERTICAL_RADIUS, true, reader);
        }
        return ok(new FoundingSurvey(List.copyOf(scan.candidates), !scan.complete() && scan.incomplete));
    }

    private static final class Scan {
        private final int limit;
        private final ArrayList<BlockPoint> candidates;
        private boolean incomplete;

        private Scan(int limit) {
            this.limit = limit;
            candidates = new ArrayList<>(limit);
        }

        private boolean complete() {
            return candidates.size() == limit;
        }

        private void visit(Cuboid territory, BlockPoint anchor, int horizontal, int vertical, boolean outer,
                Reader reader) {
            // Long clipping preserves valid signed coordinates at the world limits.
            long minX = Math.max(territory.min().x(), (long) anchor.x() - horizontal);
            long maxX = Math.min(territory.max().x(), (long) anchor.x() + horizontal);
            long minY = Math.max((long) territory.min().y() + 1, (long) anchor.y() - vertical);
            long maxY = Math.min((long) territory.max().y() - 1, (long) anchor.y() + vertical);
            long minZ = Math.max(territory.min().z(), (long) anchor.z() - horizontal);
            long maxZ = Math.min(territory.max().z(), (long) anchor.z() + horizontal);
            for (long y = minY; y <= maxY; y++) {
                for (long z = minZ; z <= maxZ; z++) {
                    for (long x = minX; x <= maxX; x++) {
                        var point = new BlockPoint((int) x, (int) y, (int) z);
                        if (outer && withinRecovery(anchor, point)) continue;
                        switch (requireNonNull(reader.read(point))) {
                            case CANDIDATE -> {
                                candidates.add(point);
                                if (complete()) return;
                            }
                            case UNAVAILABLE -> incomplete = true;
                            case BLOCKED -> { }
                        }
                    }
                }
            }
        }
    }
}
