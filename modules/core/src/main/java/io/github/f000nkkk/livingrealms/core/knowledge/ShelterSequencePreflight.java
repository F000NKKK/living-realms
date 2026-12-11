package io.github.f000nkkk.livingrealms.core.knowledge;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Cold conservative dry run of the existing canonical shelter stream.
 * The reader must be a stable detached terrain snapshot. No native writes,
 * new support, forced chunk loads, reordered cells or retained route queue.
 * A successful dry run is evidence of one local route sequence, not approval
 * or a permission to execute it later against changed terrain.
 */
public final class ShelterSequencePreflight {
    public enum Cause { INVALID_START, NOT_CLEAR, NO_STAND, NO_RETREAT }
    public record Failure(int cell, Cause cause) {}
    public record Report(int verifiedCells, BlockPoint exit) {}

    public interface Terrain {
        /** True only for known clear and approved initial target cells. */
        boolean clear(BlockPoint point);
        /** True only for known natural support, free body and approved stance. */
        boolean stand(BlockPoint point);
        /** Existing directed edge; unknown is never traversable. */
        CitizenPathSearch.Edge edge(BlockPoint from, BlockPoint to);
    }

    private ShelterSequencePreflight() {}

    /**
     * At most one bounded BFS and twelve retreat edges per cell. Use the
     * existing LRMS scratch admission; no materialized per-cell world copy.
     * Each placement is followed by a distinct safe outside-plan stance
     * before the next approach. The greedy search can refuse feasible sites.
     */
    public static Result<Report, Failure> verify(MaterializedShelter plan, Cuboid territory,
            BlockPoint start, MemoryBudget budget, Terrain terrain) {
        requireNonNull(plan);
        requireNonNull(territory);
        requireNonNull(start);
        requireNonNull(budget);
        requireNonNull(terrain);
        var bounds = plan.bounds();
        if (!territory.contains(bounds.min()) || !territory.contains(bounds.max())
                || !outsideStand(bounds, territory, start) || !terrain.stand(start)) {
            return err(new Failure(0, Cause.INVALID_START));
        }
        // Check the whole initial footprint before considering any approaches.
        for (int i = 0; i < plan.cellCount(); i++) {
            if (!terrain.clear(plan.cellAt(i).point())) return err(new Failure(i, Cause.NOT_CLEAR));
        }
        BlockPoint current = start;
        for (int i = 0; i < plan.cellCount(); i++) {
            int prefix = i;
            var target = plan.cellAt(i).point();
            var candidates = ShelterWorkStand.availableRouteCells(target, current, bounds, territory, terrain::stand);
            var route = CitizenPathSearch.findAny(territory, current, candidates, budget,
                    (from, to) -> edge(plan, prefix, terrain, from, to));
            if (route.isErr()) return err(new Failure(i, Cause.NO_STAND));
            var standing = route.ok().toOptional().orElseThrow().goal();
            var retreat = retreat(plan, i + 1, territory, standing, terrain);
            if (retreat == null) return err(new Failure(i, Cause.NO_RETREAT));
            current = retreat;
        }
        return ok(new Report(plan.cellCount(), current));
    }

    private static BlockPoint retreat(MaterializedShelter plan, int prefix, Cuboid territory,
            BlockPoint stand, Terrain terrain) {
        // Fixed cardinal order and elevation order. A single existing safe
        // edge to a distinct outside-plan stance is the deliberately narrow
        // refuge contract for this dry run, not a global escape route.
        for (int direction = 0; direction < 4; direction++) {
            int dx = direction == 0 ? 1 : direction == 1 ? -1 : 0;
            int dz = direction == 2 ? 1 : direction == 3 ? -1 : 0;
            for (int dy = 0; dy <= 2; dy++) {
                long x = (long) stand.x() + dx;
                long y = (long) stand.y() + (dy == 2 ? -1 : dy);
                long z = (long) stand.z() + dz;
                if (x < territory.min().x() || x > territory.max().x()
                        || z < territory.min().z() || z > territory.max().z()
                        || y <= territory.min().y() || y >= territory.max().y()) continue;
                var next = new BlockPoint((int) x, (int) y, (int) z);
                if (outsideStand(plan.bounds(), territory, next) && terrain.stand(next)
                        && edge(plan, prefix, terrain, stand, next) == CitizenPathSearch.Edge.PASSABLE) return next;
            }
        }
        return null;
    }

    private static boolean outsideStand(Cuboid bounds, Cuboid territory, BlockPoint point) {
        return territory.contains(point) && point.y() > territory.min().y() && point.y() < territory.max().y()
                && !bounds.contains(point) && !bounds.contains(new BlockPoint(point.x(), point.y() + 1, point.z()));
    }

    private static CitizenPathSearch.Edge edge(MaterializedShelter plan, int prefix,
            Terrain terrain, BlockPoint from, BlockPoint to) {
        // A step can sweep both body columns at both elevations. Conservatively
        // reject all prior solid cells in that span; never credit planned support.
        long bottom = Math.min(from.y(), to.y());
        long top = (long) Math.max(from.y(), to.y()) + 1;
        for (long y = bottom; y <= top; y++) {
            if (solidBefore(plan, prefix, from.x(), y, from.z())
                    || solidBefore(plan, prefix, to.x(), y, to.z())) return CitizenPathSearch.Edge.BLOCKED;
        }
        return requireNonNull(terrain.edge(from, to));
    }

    /** Canonical X-fastest geometry provides a constant-space prefix query. */
    private static boolean solidBefore(MaterializedShelter plan, int prefix, int x, long y, int z) {
        var min = plan.bounds().min();
        var max = plan.bounds().max();
        if (x < min.x() || x > max.x() || y < min.y() || y > max.y() || z < min.z() || z > max.z()) return false;
        int width = max.x() - min.x() + 1;
        int depth = max.z() - min.z() + 1;
        int index = ((int) (y - min.y()) * depth + (z - min.z())) * width + (x - min.x());
        return index < prefix && plan.cellAt(index).block().isSome();
    }
}
