package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Arrays;
import java.util.Set;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Small, deterministic, owner-local breadth-first movement search. No retained route or world writes. */
public final class CitizenPathSearch {

    public static final int HORIZONTAL_RADIUS = 4;
    public static final int CONSTRUCTION_RADIUS = 8;
    public static final int VERTICAL_RADIUS = 2;
    public static final int MAX_CELLS = (2 * HORIZONTAL_RADIUS + 1)
            * (2 * HORIZONTAL_RADIUS + 1) * (2 * VERTICAL_RADIUS + 1);
    public static final int MAX_PROBES = MAX_CELLS * 12;
    public static final int MAX_SCAFFOLD_PROBES = MAX_PROBES + MAX_CELLS * 2;
    public static final long SCRATCH_BYTES = (long) MAX_CELLS * 2 * Integer.BYTES;
    public static final long CONSTRUCTION_SCRATCH_BYTES = (2L * CONSTRUCTION_RADIUS + 1)
            * (2L * CONSTRUCTION_RADIUS + 1) * (2L * VERTICAL_RADIUS + 1) * 2 * Integer.BYTES;

    private static final int UNVISITED = -1;
    private static final int[] DX = {1, -1, 0, 0};
    private static final int[] DZ = {0, 0, 1, -1};

    public enum Failure { OUTSIDE_WINDOW, NO_PATH, INCOMPLETE, MEMORY_REFUSED }
    public enum Edge { PASSABLE, BLOCKED, UNAVAILABLE }

    @FunctionalInterface
    public interface Reader {
        /** Validate the entire directed transition, not just the destination cell. Never load chunks. */
        Edge read(BlockPoint from, BlockPoint to);
    }

    /** First step of a shortest known-safe path and the number of steps to its goal. */
    public record Route(BlockPoint next, int distance) {}

    /** One reached goal and the shortest observed route to it. */
    public record GoalRoute(BlockPoint goal, Route route) {}

    private CitizenPathSearch() {}

    /**
     * Search the clipped window around the start. Support and head must fit inside
     * the territory. Unknown edges are never traversed, and can prevent a definitive
     * no-path result. Uniform step costs, deterministic cardinal and elevation order.
     * Returned distance is optimal among observed passable edges within this window.
     */
    public static Result<Route, Failure> find(Cuboid territory, BlockPoint start, BlockPoint goal,
            MemoryBudget budget, Reader reader) {
        return find(territory, start, goal, budget, reader, null, HORIZONTAL_RADIUS);
    }

    /** Also admit one-rung, same-column edges only when the separate shaft check accepts them. */
    public static Result<Route, Failure> findWithScaffolding(Cuboid territory, BlockPoint start, BlockPoint goal,
            MemoryBudget budget, Reader reader, Reader shaft) {
        return find(territory, start, goal, budget, reader, requireNonNull(shaft), HORIZONTAL_RADIUS);
    }

    /** A bounded work window, plus long checked shafts with at most one deck step. */
    public static Result<Route, Failure> findConstruction(Cuboid territory, BlockPoint start, BlockPoint goal,
            MemoryBudget budget, Reader reader, Reader shaft) {
        requireNonNull(territory);
        requireNonNull(start);
        requireNonNull(goal);
        requireNonNull(budget);
        requireNonNull(reader);
        requireNonNull(shaft);
        long height = (long) goal.y() - start.y();
        long across = Math.abs((long) goal.x() - start.x()) + Math.abs((long) goal.z() - start.z());
        if (Math.abs(height) > VERTICAL_RADIUS && across <= 1) {
            if (Math.abs(height) + across > CitizenRouteTask.MAX_STEPS
                    || !territory.contains(start) || !territory.contains(goal)
                    || Math.min(start.y(), goal.y()) <= territory.min().y()
                    || Math.max(start.y(), goal.y()) >= territory.max().y()) {
                return err(Failure.OUTSIDE_WINDOW);
            }
            return across == 0 ? directScaffold(start, goal, shaft, (int) height)
                    : scaffoldWithDeck(start, goal, reader, shaft, (int) height);
        }
        return find(territory, start, goal, budget, reader, shaft, CONSTRUCTION_RADIUS);
    }

    /** Check the two shortest possible shapes without opening a larger search window. */
    private static Result<Route, Failure> scaffoldWithDeck(BlockPoint start, BlockPoint goal,
            Reader walk, Reader shaft, int height) {
        var top = new BlockPoint(start.x(), goal.y(), start.z());
        var bottom = new BlockPoint(goal.x(), start.y(), goal.z());
        var climbFirst = requireNonNull(walk.read(top, goal));
        var walkFirst = requireNonNull(walk.read(start, bottom));
        boolean incomplete = climbFirst == Edge.UNAVAILABLE || walkFirst == Edge.UNAVAILABLE;
        int distance = Math.abs(height) + 1;
        if (climbFirst == Edge.PASSABLE) {
            var route = directScaffold(start, top, shaft, height);
            if (route.isOk()) return route.map(value -> new Route(value.next(), distance));
            incomplete |= route.isErrAnd(Failure.INCOMPLETE::equals);
        }
        if (walkFirst == Edge.PASSABLE) {
            var route = directScaffold(bottom, goal, shaft, height);
            if (route.isOk()) return ok(new Route(bottom, distance));
            incomplete |= route.isErrAnd(Failure.INCOMPLETE::equals);
        }
        return err(incomplete ? Failure.INCOMPLETE : Failure.NO_PATH);
    }

    /** At most one existing route leg, no expanded search volume or speculative jump. */
    private static Result<Route, Failure> directScaffold(BlockPoint start, BlockPoint goal, Reader shaft, int height) {
        int step = Integer.signum(height);
        var first = new BlockPoint(start.x(), start.y() + step, start.z());
        var from = start;
        var to = first;
        while (true) {
            switch (requireNonNull(shaft.read(from, to))) {
                case UNAVAILABLE -> { return err(Failure.INCOMPLETE); }
                case BLOCKED -> { return err(Failure.NO_PATH); }
                case PASSABLE -> { }
            }
            if (to.equals(goal)) return ok(new Route(first, Math.abs(height)));
            from = to;
            to = new BlockPoint(from.x(), from.y() + step, from.z());
        }
    }

    /** Larger work/escape window without inferring any scaffold transitions. */
    public static Result<Route, Failure> findConstructionWalk(Cuboid territory, BlockPoint start, BlockPoint goal,
            MemoryBudget budget, Reader reader) {
        return find(territory, start, goal, budget, reader, null, CONSTRUCTION_RADIUS);
    }

    private static Result<Route, Failure> find(Cuboid territory, BlockPoint start, BlockPoint goal,
            MemoryBudget budget, Reader reader, Reader shaft, int radius) {
        requireNonNull(territory);
        requireNonNull(start);
        requireNonNull(goal);
        requireNonNull(budget);
        requireNonNull(reader);
        var window = Window.clipped(territory, start, radius);
        if (!window.contains(start) || !window.contains(goal)) {
            return err(Failure.OUTSIDE_WINDOW);
        }
        return search(window, start, goal::equals, budget, reader, shaft).map(GoalRoute::route);
    }

    /** Find the first reachable goal for the same bounded breadth-first search. */
    public static Result<GoalRoute, Failure> findAny(Cuboid territory, BlockPoint start, Set<BlockPoint> goals,
            MemoryBudget budget, Reader reader) {
        return findAny(territory, start, goals, budget, reader, HORIZONTAL_RADIUS);
    }

    /** Prefer a family destination if it costs at most two extra steps over the
     * nearest ordinary destination. One bounded BFS, one scratch reservation. */
    public static Result<GoalRoute, Failure> findPreferred(Cuboid territory, BlockPoint start,
            Set<BlockPoint> goals, Set<BlockPoint> preferred, MemoryBudget budget, Reader reader) {
        requireNonNull(territory);
        requireNonNull(start);
        requireNonNull(goals);
        requireNonNull(preferred);
        requireNonNull(budget);
        requireNonNull(reader);
        var window = Window.clipped(territory, start, HORIZONTAL_RADIUS);
        if (!window.contains(start) || goals.stream().noneMatch(window::contains)) return err(Failure.OUTSIDE_WINDOW);
        if (preferred.stream().noneMatch(point -> goals.contains(point) && window.contains(point))) {
            return search(window, start, goals::contains, budget, reader, null);
        }
        return search(window, start, point -> goals.contains(point) && preferred.contains(point),
                budget, reader, null, goals::contains);
    }

    /** Larger work window for choosing a standing position before starting a placement. */
    public static Result<GoalRoute, Failure> findAnyConstructionWalk(Cuboid territory, BlockPoint start,
            Set<BlockPoint> goals, MemoryBudget budget, Reader reader) {
        return findAny(territory, start, goals, budget, reader, CONSTRUCTION_RADIUS);
    }

    private static Result<GoalRoute, Failure> findAny(Cuboid territory, BlockPoint start, Set<BlockPoint> goals,
            MemoryBudget budget, Reader reader, int radius) {
        requireNonNull(territory);
        requireNonNull(start);
        requireNonNull(goals);
        requireNonNull(budget);
        requireNonNull(reader);
        var window = Window.clipped(territory, start, radius);
        if (!window.contains(start) || goals.stream().noneMatch(window::contains)) {
            return err(Failure.OUTSIDE_WINDOW);
        }
        return search(window, start, goals::contains, budget, reader, null);
    }

    private static Result<GoalRoute, Failure> search(Window window, BlockPoint start, Predicate<BlockPoint> goal,
            MemoryBudget budget, Reader reader, Reader shaft) {
        return search(window, start, goal, budget, reader, shaft, point -> false);
    }

    private static Result<GoalRoute, Failure> search(Window window, BlockPoint start, Predicate<BlockPoint> goal,
            MemoryBudget budget, Reader reader, Reader shaft, Predicate<BlockPoint> alternative) {
        if (goal.test(start)) {
            return ok(new GoalRoute(start, new Route(start, 0)));
        }
        GoalRoute fallback = alternative.test(start) ? new GoalRoute(start, new Route(start, 0)) : null;
        var admission = budget.reserve(window.scratchBytes());
        if (admission.isErr()) {
            return err(Failure.MEMORY_REFUSED);
        }
        var reservation = admission.ok().toOptional().orElseThrow();
        try {
            int[] queue = new int[window.cells()];
            int[] first = new int[window.cells()];
            Arrays.fill(first, UNVISITED);
            int startIndex = window.index(start);
            queue[0] = startIndex;
            first[startIndex] = startIndex;
            int tail = 1;
            int head = 0;
            int distance = 0;
            boolean incomplete = false;
            while (head < tail) {
                int layerEnd = tail;
                distance++;
                if (fallback != null && distance > fallback.route().distance() + 2) return ok(fallback);
                while (head < layerEnd) {
                    int current = queue[head++];
                    var from = window.point(current);
                    int directions = DX.length + (shaft == null ? 0 : 1);
                    for (int direction = 0; direction < directions; direction++) {
                        boolean vertical = direction == DX.length;
                        long x = (long) from.x() + (vertical ? 0 : DX[direction]);
                        long z = (long) from.z() + (vertical ? 0 : DZ[direction]);
                        for (int elevation = -1; elevation <= 1; elevation += vertical ? 2 : 1) {
                            long y = (long) from.y() + elevation;
                            if (!window.contains(x, y, z)) {
                                continue;
                            }
                            var to = new BlockPoint((int) x, (int) y, (int) z);
                            int index = window.index(to);
                            if (first[index] != UNVISITED) {
                                continue;
                            }
                            var edge = requireNonNull((vertical ? shaft : reader).read(from, to));
                            if (edge == Edge.UNAVAILABLE) {
                                incomplete = true;
                            }
                            if (edge != Edge.PASSABLE) {
                                continue;
                            }
                            first[index] = current == startIndex ? index : first[current];
                            if (goal.test(to)) {
                                return ok(new GoalRoute(to, new Route(window.point(first[index]), distance)));
                            }
                            if (fallback == null && alternative.test(to)) {
                                fallback = new GoalRoute(to, new Route(window.point(first[index]), distance));
                            }
                            queue[tail++] = index;
                        }
                    }
                }
            }
            return fallback != null ? ok(fallback) : err(incomplete ? Failure.INCOMPLETE : Failure.NO_PATH);
        } finally {
            reservation.close();
        }
    }

    private record Window(long minX, long maxX, long minY, long maxY, long minZ, long maxZ) {

        static Window clipped(Cuboid territory, BlockPoint start, int radius) {
            return new Window(
                    Math.max(territory.min().x(), (long) start.x() - radius),
                    Math.min(territory.max().x(), (long) start.x() + radius),
                    Math.max((long) territory.min().y() + 1, (long) start.y() - VERTICAL_RADIUS),
                    Math.min((long) territory.max().y() - 1, (long) start.y() + VERTICAL_RADIUS),
                    Math.max(territory.min().z(), (long) start.z() - radius),
                    Math.min(territory.max().z(), (long) start.z() + radius));
        }

        boolean contains(BlockPoint point) {
            return contains(point.x(), point.y(), point.z());
        }

        boolean contains(long x, long y, long z) {
            return x >= minX && x <= maxX && y >= minY && y <= maxY && z >= minZ && z <= maxZ;
        }

        private int width() {
            return (int) (maxX - minX + 1);
        }

        private int depth() {
            return (int) (maxZ - minZ + 1);
        }

        int cells() { return width() * depth() * (int) (maxY - minY + 1); }
        long scratchBytes() { return Math.max(SCRATCH_BYTES, (long) cells() * 2 * Integer.BYTES); }

        int index(BlockPoint point) {
            return ((int) (point.y() - minY) * depth() + (int) (point.z() - minZ)) * width()
                    + (int) (point.x() - minX);
        }

        BlockPoint point(int index) {
            int horizontal = index / width();
            return new BlockPoint((int) (minX + index % width()),
                    (int) (minY + horizontal / depth()), (int) (minZ + horizontal % depth()));
        }
    }
}
