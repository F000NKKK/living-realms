package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Local length-constrained 3D engineering corridor planner.
 * Observations are directed transitions on a stable authorized snapshot.
 * This is not a native track geometry or excavation permission check.
 */
public final class EngineeringRouteSearch {
    public static final int HORIZONTAL_RADIUS = 4;
    public static final int VERTICAL_RADIUS = 2;
    public static final int MAX_ROUTE_CELLS = 32;
    public static final int MAX_COST = 10_000;
    public static final int BLOCKED = 0;
    public static final int UNAVAILABLE = -1;
    private static final int UNREAD = -2;
    private static final int SIDE = 2 * HORIZONTAL_RADIUS + 1;
    private static final int HEIGHT = 2 * VERTICAL_RADIUS + 1;
    private static final int PLANE = SIDE * SIDE;
    public static final int MAX_CELLS = PLANE * HEIGHT;
    private static final int EDGES = 12;
    private static final int STATES = MAX_CELLS * MAX_ROUTE_CELLS;
    private static final int CENTER = VERTICAL_RADIUS * PLANE + HORIZONTAL_RADIUS * SIDE + HORIZONTAL_RADIUS;
    public static final long SCRATCH_BYTES = (2L * STATES + (long) MAX_CELLS * EDGES) * Integer.BYTES;
    private static final int[] DX = {1, -1, 0, 0};
    private static final int[] DZ = {0, 0, 1, -1};

    public enum Failure { INVALID_START, START_BLOCKED, INCOMPLETE, NO_ROUTE, MEMORY_REFUSED }

    @FunctionalInterface
    public interface Reader {
        /**
         * A positive cost, BLOCKED or UNAVAILABLE. from==to denotes start
         * admission. Validate the entire transition (support, clearance,
         * slope, ownership and any proposed engineering work), not just feet.
         */
        int cost(BlockPoint from, BlockPoint to);
    }

    public record Route(List<BlockPoint> cells, int cost) {
        public Route {
            cells = List.copyOf(cells);
        }
    }

    private EngineeringRouteSearch() {}

    /**
     * Cardinal horizontal transitions with elevation -1, 0 or +1.
     * Exact length layers preserve expensive shorter prefixes. Positive costs
     * make cycles unnecessary. Ties prefer shorter then deterministic order.
     * The excluded cuboid cannot be entered; the reader checks swept volume.
     */
    public static Result<Route, Failure> find(Cuboid plot, Cuboid excluded, BlockPoint start,
            MemoryBudget budget, Reader reader, Predicate<BlockPoint> goal) {
        requireNonNull(plot);
        requireNonNull(excluded);
        requireNonNull(start);
        requireNonNull(budget);
        requireNonNull(reader);
        requireNonNull(goal);
        if (!plot.contains(start) || start.y() <= plot.min().y() || start.y() >= plot.max().y()
                || excluded.contains(start)) {
            return err(Failure.INVALID_START);
        }
        int initial = checkedCost(reader, start, start);
        if (initial == UNAVAILABLE) return err(Failure.INCOMPLETE);
        if (initial == BLOCKED) return err(Failure.START_BLOCKED);
        if (goal.test(start)) return ok(new Route(List.of(start), initial));
        var admission = budget.reserve(SCRATCH_BYTES);
        if (admission.isErr()) return err(Failure.MEMORY_REFUSED);
        var reservation = admission.ok().toOptional().orElseThrow();
        try {
            int[] costs = new int[STATES];
            int[] parents = new int[STATES];
            int[] observations = new int[MAX_CELLS * EDGES];
            Arrays.fill(observations, UNREAD);
            costs[CENTER] = initial;
            int bestState = -1;
            int bestCost = Integer.MAX_VALUE;
            boolean incomplete = false;
            for (int layer = 0; layer < MAX_ROUTE_CELLS; layer++) {
                int offset = layer * MAX_CELLS;
                for (int cell = 0; cell < MAX_CELLS; cell++) {
                    int state = offset + cell;
                    int cost = costs[state];
                    if (cost == 0 || cost >= bestCost) continue;
                    var from = point(start, cell);
                    if (goal.test(from)) {
                        bestCost = cost;
                        bestState = state;
                        continue;
                    }
                    if (layer == MAX_ROUTE_CELLS - 1) continue;
                    for (int d = 0; d < DX.length; d++) {
                        int x = cell % SIDE + DX[d];
                        int z = cell / SIDE % SIDE + DZ[d];
                        if (x < 0 || x >= SIDE || z < 0 || z >= SIDE) continue;
                        for (int dy = -1; dy <= 1; dy++) {
                            int y = cell / PLANE + dy;
                            if (y < 0 || y >= HEIGHT) continue;
                            int edge = cell * EDGES + d * 3 + dy + 1;
                            int observed = observations[edge];
                            int next = y * PLANE + z * SIDE + x;
                            if (observed == UNREAD) {
                                observed = observe(plot, excluded, start, from, x, y, z, reader);
                                observations[edge] = observed;
                            }
                            if (observed == UNAVAILABLE) incomplete = true;
                            if (observed <= 0) continue;
                            int candidate = cost + observed;
                            int nextState = offset + MAX_CELLS + next;
                            if (costs[nextState] == 0 || candidate < costs[nextState]) {
                                costs[nextState] = candidate;
                                parents[nextState] = state;
                            }
                        }
                    }
                }
            }
            if (bestState < 0) return err(incomplete ? Failure.INCOMPLETE : Failure.NO_ROUTE);
            return ok(new Route(reconstruct(start, parents, bestState), bestCost));
        } finally {
            reservation.close();
        }
    }

    private static int observe(Cuboid plot, Cuboid excluded, BlockPoint start, BlockPoint from,
            int x, int y, int z, Reader reader) {
        long wx = (long) start.x() + x - HORIZONTAL_RADIUS;
        long wy = (long) start.y() + y - VERTICAL_RADIUS;
        long wz = (long) start.z() + z - HORIZONTAL_RADIUS;
        if (wx < plot.min().x() || wx > plot.max().x()
                || wy <= plot.min().y() || wy >= plot.max().y()
                || wz < plot.min().z() || wz > plot.max().z()) return BLOCKED;
        var to = new BlockPoint((int) wx, (int) wy, (int) wz);
        return excluded.contains(to) ? BLOCKED : checkedCost(reader, from, to);
    }

    private static int checkedCost(Reader reader, BlockPoint from, BlockPoint to) {
        int cost = reader.cost(from, to);
        if (cost < UNAVAILABLE || cost > MAX_COST) {
            throw new IllegalArgumentException("Invalid trusted engineering transition cost");
        }
        return cost;
    }

    private static BlockPoint point(BlockPoint start, int cell) {
        return new BlockPoint((int) ((long) start.x() + cell % SIDE - HORIZONTAL_RADIUS),
                (int) ((long) start.y() + cell / PLANE - VERTICAL_RADIUS),
                (int) ((long) start.z() + cell / SIDE % SIDE - HORIZONTAL_RADIUS));
    }

    private static List<BlockPoint> reconstruct(BlockPoint start, int[] parents, int state) {
        var path = new ArrayList<BlockPoint>(MAX_ROUTE_CELLS);
        while (state != CENTER) {
            path.add(point(start, state % MAX_CELLS));
            state = parents[state];
        }
        path.add(start);
        return List.copyOf(path.reversed());
    }
}
