package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Deterministic bounded search over caller-ordered candidate floor origins.
 * Read-only; no terrain modification, forced chunk loads, or placement rights.
 * Native scheduling must supply an owner-thread or detached safe reader.
 */
public final class ShelterSiteSearch {

    public static final int MAX_CANDIDATES = 16;
    public static final int MAX_SELECTION_RELIEF = 3;
    public static final int MAX_READS_PER_SITE = ShelterPlan.MAX_SIDE * ShelterPlan.MAX_SIDE
            * (ShelterPlan.MAX_WALL_HEIGHT + 3) + 4;

    public enum Observation { CLEAR, SUPPORT, CLEARABLE, BLOCKED, UNAVAILABLE }
    public enum Failure { INVALID_CANDIDATES, INVALID_SIZE, NO_SITE, INCOMPLETE }
    private enum Site { READY, BLOCKED, UNAVAILABLE }

    @FunctionalInterface
    public interface Reader {
        Observation read(BlockPoint point);
    }

    private ShelterSiteSearch() {}

    /**
     * Return the first viable candidate in supplied priority order. Unknown
     * terrain never counts as clear. Entire footprint, foundation and outside
     * entrance landing must be inside the allowed plot.
     */
    public static Result<ShelterPlan, Failure> find(List<BlockPoint> origins, int width, int depth,
            int wallHeight, Cuboid plot, Reader reader) {
        requireNonNull(origins);
        requireNonNull(plot);
        requireNonNull(reader);
        if (origins.isEmpty() || origins.size() > MAX_CANDIDATES) {
            return err(Failure.INVALID_CANDIDATES);
        }
        boolean incomplete = false;
        for (var origin : origins) {
            var generated = ShelterPlan.create(origin, width, depth, wallHeight, plot);
            if (generated.isErr()) {
                if (generated.err().toOptional().orElseThrow() == ShelterPlan.Failure.INVALID_SIZE) {
                    return err(Failure.INVALID_SIZE);
                }
                continue;
            }
            // Widening is unnecessary after these strict lower-face checks.
            if (origin.y() <= plot.min().y() || origin.z() <= plot.min().z()) {
                continue;
            }
            var plan = generated.ok().toOptional().orElseThrow();
            var site = inspect(plan, origin, width, reader);
            if (site == Site.READY) {
                return ok(plan);
            }
            if (site == Site.UNAVAILABLE) {
                incomplete = true;
            }
        }
        return err(incomplete ? Failure.INCOMPLETE : Failure.NO_SITE);
    }

    /**
     * Resolve the floor of a wand-selected footprint without moving it horizontally.
     * Keep the selected upper level if it fits. One level higher accounts for
     * selecting a supporting block rather than the air above it; then try the
     * remaining selected levels. No candidate can grade or fill the terrain.
     */
    public static Result<ShelterPlan, Failure> findSelectedTerrace(Cuboid selection,
            int width, int depth, int wallHeight, Cuboid plot, Reader reader) {
        requireNonNull(selection);
        var min = selection.min();
        var max = selection.max();
        long relief = (long) max.y() - min.y();
        if ((long) max.x() - min.x() + 1 != width || (long) max.z() - min.z() + 1 != depth
                || relief > MAX_SELECTION_RELIEF) {
            return err(Failure.INVALID_CANDIDATES);
        }
        var origins = new ArrayList<BlockPoint>(MAX_SELECTION_RELIEF + 2);
        origins.add(new BlockPoint(min.x(), max.y(), min.z()));
        if (max.y() < Integer.MAX_VALUE) {
            origins.add(new BlockPoint(min.x(), max.y() + 1, min.z()));
        }
        for (long y = (long) max.y() - 1; y >= min.y(); y--) {
            origins.add(new BlockPoint(min.x(), (int) y, min.z()));
        }
        return find(origins, width, depth, wallHeight, plot, reader);
    }

    /**
     * Recheck the approved floor's immediate support before reserving any materials.
     * Reserve-time terrain can differ from the earlier site survey. Missing chunks
     * never count as support, and this pass neither approves building cells nor a path.
     */
    public static Result<Boolean, Failure> checkFoundation(MaterializedShelter shelter, Cuboid plot, Reader reader) {
        var floor = requireNonNull(shelter).bounds();
        requireNonNull(plot);
        requireNonNull(reader);
        if (!plot.contains(floor.min()) || !plot.contains(floor.max())
                || floor.min().y() <= plot.min().y()) {
            return err(Failure.NO_SITE);
        }
        int y = floor.min().y() - 1;
        for (long z = floor.min().z(); z <= floor.max().z(); z++) {
            for (long x = floor.min().x(); x <= floor.max().x(); x++) {
                var cell = check(reader, new BlockPoint((int) x, y, (int) z), Observation.SUPPORT);
                if (cell == Site.UNAVAILABLE) return err(Failure.INCOMPLETE);
                if (cell == Site.BLOCKED) return err(Failure.NO_SITE);
            }
        }
        return ok(true);
    }

    private static Site inspect(ShelterPlan plan, BlockPoint origin, int width, Reader reader) {
        for (int i = 0; i < plan.cellCount(); i++) {
            var point = plan.positionAt(i);
            if (plan.roleAt(i) == ShelterPlan.Role.FLOOR) {
                var foundation = check(reader, new BlockPoint(point.x(), point.y() - 1, point.z()),
                        Observation.SUPPORT);
                if (foundation != Site.READY) {
                    return foundation;
                }
            }
            var clearance = check(reader, point, Observation.CLEAR);
            if (clearance != Site.READY) {
                return clearance;
            }
        }
        // A natural approach can be one step below the floor. Keep the two
        // clear cells above the doorway-side block in both cases; for the
        // lower approach this also checks the swept head space for ascent.
        // This is a local check, not a path approval.
        int x = origin.x() + width / 2;
        int y = origin.y();
        int z = origin.z() - 1;
        switch (requireNonNull(reader.read(new BlockPoint(x, y, z)))) {
            case SUPPORT -> { }
            case CLEAR -> {
                var base = check(reader, new BlockPoint(x, y - 1, z), Observation.SUPPORT);
                if (base != Site.READY) return base;
            }
            case UNAVAILABLE -> { return Site.UNAVAILABLE; }
            default -> { return Site.BLOCKED; }
        }
        var feet = check(reader, new BlockPoint(x, origin.y() + 1, z), Observation.CLEAR);
        if (feet != Site.READY) {
            return feet;
        }
        return check(reader, new BlockPoint(x, origin.y() + 2, z), Observation.CLEAR);
    }

    private static Site check(Reader reader, BlockPoint point, Observation required) {
        var actual = requireNonNull(reader.read(point));
        if (actual == Observation.UNAVAILABLE) {
            return Site.UNAVAILABLE;
        }
        return actual == required ? Site.READY : Site.BLOCKED;
    }
}
