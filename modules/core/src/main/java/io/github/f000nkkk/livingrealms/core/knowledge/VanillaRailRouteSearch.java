package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Bounded uniform-cost search of simple, geometrically admissible rail prefixes.
 * Does not load chunks, place rails, or prove native block-state connectivity.
 */
public final class VanillaRailRouteSearch {
    public static final int MAX_PREFIXES = 512;
    public static final int MAX_ROUTE_CELLS = EngineeringRouteSearch.MAX_ROUTE_CELLS;
    public static final int HORIZONTAL_RADIUS = EngineeringRouteSearch.HORIZONTAL_RADIUS;
    public static final int VERTICAL_RADIUS = EngineeringRouteSearch.VERTICAL_RADIUS;
    private static final int SIDE = 2 * HORIZONTAL_RADIUS + 1;
    private static final int PLANE = SIDE * SIDE;
    private static final int ELEVATION_CHOICES = 3;
    private static final int EDGES_PER_CELL = 4 * ELEVATION_CHOICES;
    private static final int OBSERVATION_COUNT = EngineeringRouteSearch.MAX_CELLS * EDGES_PER_CELL;
    private static final int UNREAD = -2;
    // Logical prefix allowance plus exact primitive observation payload; not measured JVM heap.
    public static final long SCRATCH_BYTES = MAX_PREFIXES * 128L + (long) OBSERVATION_COUNT * Integer.BYTES;
    private static final int[] DX = {1, -1, 0, 0};
    private static final int[] DZ = {0, 0, 1, -1};

    public enum Failure { INVALID_START, START_BLOCKED, INCOMPLETE, NO_ROUTE, MEMORY_REFUSED, SEARCH_LIMIT }

    public record Route(List<VanillaRailGeometry.Segment> segments, int cost) {
        public Route {
            segments = List.copyOf(segments);
        }
    }

    private record Prefix(BlockPoint point, Prefix parent, int length, int cost, int order) {
        boolean contains(BlockPoint other) {
            for (Prefix p = this; p != null; p = p.parent()) {
                if (p.point().equals(other)) return true;
            }
            return false;
        }
    }

    private VanillaRailRouteSearch() {}

    /**
     * Search complete simple path prefixes instead of merging arrivals by
     * coordinate. Incoming heading, slope and visited cells are significant.
     * Each directed terrain observation is sampled at most once per search;
     * predecessor-dependent geometry is still checked for every prefix.
     * Positive costs allow a popped goal to be cheapest among known paths.
     * If prefix admission is exhausted first, report SEARCH_LIMIT rather
     * than falsely claiming optimality or impossibility. No one-cell railway.
     */
    public static Result<Route, Failure> find(Cuboid plot, Cuboid excluded, BlockPoint start,
            MemoryBudget budget, EngineeringRouteSearch.Reader reader, Predicate<BlockPoint> goal) {
        requireNonNull(plot);
        requireNonNull(excluded);
        requireNonNull(start);
        requireNonNull(budget);
        requireNonNull(reader);
        requireNonNull(goal);
        if (!plot.contains(start) || start.y() <= plot.min().y() || start.y() >= plot.max().y()
                || excluded.contains(start)) return err(Failure.INVALID_START);
        int initial = checkedCost(reader, start, start);
        if (initial == EngineeringRouteSearch.UNAVAILABLE) return err(Failure.INCOMPLETE);
        if (initial == EngineeringRouteSearch.BLOCKED) return err(Failure.START_BLOCKED);
        var admission = budget.reserve(SCRATCH_BYTES);
        if (admission.isErr()) return err(Failure.MEMORY_REFUSED);
        var reservation = admission.ok().toOptional().orElseThrow();
        try {
            int[] observations = new int[OBSERVATION_COUNT];
            Arrays.fill(observations, UNREAD);
            var queue = new PriorityQueue<Prefix>(Comparator.comparingInt(Prefix::cost)
                    .thenComparingInt(Prefix::length).thenComparingInt(Prefix::order));
            queue.add(new Prefix(start, null, 1, initial, 0));
            int admitted = 1;
            boolean incomplete = false;
            while (!queue.isEmpty()) {
                var current = queue.remove();
                if (current.length() > 1 && goal.test(current.point())) {
                    return ok(new Route(VanillaRailGeometry.plan(path(current)).ok().toOptional().orElseThrow(),
                            current.cost()));
                }
                if (current.length() == MAX_ROUTE_CELLS) continue;
                for (int d = 0; d < DX.length; d++) {
                    for (int dy = -1; dy <= 1; dy++) {
                        long x = (long) current.point().x() + DX[d];
                        long y = (long) current.point().y() + dy;
                        long z = (long) current.point().z() + DZ[d];
                        if (!inside(plot, start, x, y, z)) continue;
                        var next = new BlockPoint((int) x, (int) y, (int) z);
                        if (excluded.contains(next) || current.contains(next)) continue;
                        if (current.parent() != null && VanillaRailGeometry.turnShape(
                                current.parent().point(), current.point(), next) == null) continue;
                        int edge = observationIndex(start, current.point(), d, dy);
                        int cost = observations[edge];
                        if (cost == UNREAD) {
                            cost = checkedCost(reader, current.point(), next);
                            observations[edge] = cost;
                        }
                        if (cost == EngineeringRouteSearch.UNAVAILABLE) incomplete = true;
                        if (cost <= 0) continue;
                        if (admitted == MAX_PREFIXES) return err(Failure.SEARCH_LIMIT);
                        queue.add(new Prefix(next, current, current.length() + 1,
                                current.cost() + cost, admitted++));
                    }
                }
            }
            return err(incomplete ? Failure.INCOMPLETE : Failure.NO_ROUTE);
        } finally {
            reservation.close();
        }
    }

    private static boolean inside(Cuboid plot, BlockPoint start, long x, long y, long z) {
        return x >= plot.min().x() && x <= plot.max().x()
                && y > plot.min().y() && y < plot.max().y()
                && z >= plot.min().z() && z <= plot.max().z()
                && Math.abs(x - start.x()) <= HORIZONTAL_RADIUS
                && Math.abs(y - start.y()) <= VERTICAL_RADIUS
                && Math.abs(z - start.z()) <= HORIZONTAL_RADIUS;
    }

    /** Both endpoints have passed the local window checks. A directed edge has exactly one slot. */
    private static int observationIndex(BlockPoint start, BlockPoint from, int direction, int dy) {
        int x = from.x() - start.x() + HORIZONTAL_RADIUS;
        int y = from.y() - start.y() + VERTICAL_RADIUS;
        int z = from.z() - start.z() + HORIZONTAL_RADIUS;
        int cell = y * PLANE + z * SIDE + x;
        return cell * EDGES_PER_CELL + direction * ELEVATION_CHOICES + dy + 1;
    }

    private static int checkedCost(EngineeringRouteSearch.Reader reader, BlockPoint from, BlockPoint to) {
        int cost = reader.cost(from, to);
        if (cost < EngineeringRouteSearch.UNAVAILABLE || cost > EngineeringRouteSearch.MAX_COST) {
            throw new IllegalArgumentException("Invalid trusted rail transition cost");
        }
        return cost;
    }

    private static List<BlockPoint> path(Prefix end) {
        var path = new ArrayList<BlockPoint>(end.length());
        for (Prefix p = end; p != null; p = p.parent()) path.add(p.point());
        return path.reversed();
    }
}
