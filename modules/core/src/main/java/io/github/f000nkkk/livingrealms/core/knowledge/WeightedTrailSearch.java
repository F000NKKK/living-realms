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
 * Bounded, detached, length-constrained minimum-cost flat corridor search.
 * Positive integer costs describe construction effort, not permission to build.
 * Reader and network predicate must represent a stable authorized snapshot.
 */
public final class WeightedTrailSearch {
    public static final int MAX_CELL_COST = 10_000;
    public static final int BLOCKED = 0;
    public static final int UNAVAILABLE = -1;
    private static final int UNREAD = -2;
    private static final int SIDE = TrailRouteSearch.SIDE;
    private static final int RADIUS = TrailRouteSearch.RADIUS;
    private static final int CELLS = TrailRouteSearch.MAX_CELLS;
    private static final int LENGTH = ShelterSitePreparation.MAX_PATH_CELLS;
    private static final int STATES = CELLS * LENGTH;
    private static final int CENTER = RADIUS * SIDE + RADIUS;
    public static final long SCRATCH_BYTES = (2L * STATES + CELLS) * Integer.BYTES;
    private static final int[] DX = {1, -1, 0, 0};
    private static final int[] DZ = {0, 0, 1, -1};

    public enum Failure { INVALID_START, START_BLOCKED, INCOMPLETE, NO_ROUTE, MEMORY_REFUSED }

    @FunctionalInterface
    public interface Reader {
        /** BLOCKED, UNAVAILABLE, or positive cost <= MAX_CELL_COST. */
        int cost(BlockPoint feet);
    }

    public record Route(List<BlockPoint> cells, int cost) {
        public Route {
            cells = List.copyOf(cells);
        }
    }

    private WeightedTrailSearch() {}

    /**
     * Dynamic programming over exact path lengths, not one cheapest prefix
     * per coordinate: a cheap but long prefix must not suppress a feasible
     * shorter prefix. Positive costs ensure a winning route contains no loops.
     * Equal-cost routes prefer fewer cells, then deterministic scan order.
     */
    public static Result<Route, Failure> find(Cuboid plot, Cuboid excluded, BlockPoint start,
            MemoryBudget budget, Reader reader, Predicate<BlockPoint> connectedNetwork) {
        requireNonNull(plot);
        requireNonNull(excluded);
        requireNonNull(start);
        requireNonNull(budget);
        requireNonNull(reader);
        requireNonNull(connectedNetwork);
        if (!plot.contains(start) || start.y() <= plot.min().y() || start.y() >= plot.max().y()
                || excluded.contains(start)) {
            return err(Failure.INVALID_START);
        }
        int initial = checkedCost(reader, start);
        if (initial == UNAVAILABLE) return err(Failure.INCOMPLETE);
        if (initial == BLOCKED) return err(Failure.START_BLOCKED);
        if (connectedNetwork.test(start)) return ok(new Route(List.of(start), initial));
        var admission = budget.reserve(SCRATCH_BYTES);
        if (admission.isErr()) return err(Failure.MEMORY_REFUSED);
        var reservation = admission.ok().toOptional().orElseThrow();
        try {
            int[] costs = new int[STATES];
            int[] parents = new int[STATES];
            int[] observations = new int[CELLS];
            Arrays.fill(observations, UNREAD);
            observations[CENTER] = initial;
            costs[CENTER] = initial;
            int bestState = -1;
            int bestCost = Integer.MAX_VALUE;
            boolean incomplete = false;
            for (int layer = 0; layer < LENGTH; layer++) {
                int offset = layer * CELLS;
                for (int cell = 0; cell < CELLS; cell++) {
                    int state = offset + cell;
                    int cost = costs[state];
                    if (cost == 0 || cost >= bestCost) continue;
                    var point = point(start, cell);
                    if (connectedNetwork.test(point)) {
                        bestCost = cost;
                        bestState = state;
                        continue;
                    }
                    if (layer == LENGTH - 1) continue;
                    for (int d = 0; d < DX.length; d++) {
                        int x = cell % SIDE + DX[d];
                        int z = cell / SIDE + DZ[d];
                        if (x < 0 || x >= SIDE || z < 0 || z >= SIDE) continue;
                        int next = z * SIDE + x;
                        int observed = observations[next];
                        if (observed == UNREAD) {
                            long wx = (long) start.x() + x - RADIUS;
                            long wz = (long) start.z() + z - RADIUS;
                            if (wx < plot.min().x() || wx > plot.max().x()
                                    || wz < plot.min().z() || wz > plot.max().z()) {
                                observed = BLOCKED;
                            } else {
                                var target = new BlockPoint((int) wx, start.y(), (int) wz);
                                observed = excluded.contains(target) ? BLOCKED : checkedCost(reader, target);
                            }
                            observations[next] = observed;
                        }
                        if (observed == UNAVAILABLE) incomplete = true;
                        if (observed <= 0) continue;
                        int candidate = cost + observed;
                        int nextState = offset + CELLS + next;
                        if (costs[nextState] == 0 || candidate < costs[nextState]) {
                            costs[nextState] = candidate;
                            parents[nextState] = state;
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

    private static int checkedCost(Reader reader, BlockPoint point) {
        int cost = reader.cost(point);
        if (cost < UNAVAILABLE || cost > MAX_CELL_COST) {
            throw new IllegalArgumentException("Invalid trusted trail cell cost");
        }
        return cost;
    }

    private static BlockPoint point(BlockPoint start, int cell) {
        return new BlockPoint((int) ((long) start.x() + cell % SIDE - RADIUS), start.y(),
                (int) ((long) start.z() + cell / SIDE - RADIUS));
    }

    private static List<BlockPoint> reconstruct(BlockPoint start, int[] parents, int state) {
        var path = new ArrayList<BlockPoint>(LENGTH);
        while (state != CENTER) {
            path.add(point(start, state % CELLS));
            state = parents[state];
        }
        path.add(start);
        return List.copyOf(path.reversed());
    }
}
