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

    /** A bounded larger window for moving among approved work and escape cells. */
    public static Result<Route, Failure> findConstruction(Cuboid territory, BlockPoint start, BlockPoint goal,
            MemoryBudget budget, Reader reader, Reader shaft) {
        return find(territory, start, goal, budget, reader, requireNonNull(shaft), CONSTRUCTION_RADIUS);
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
        if (goal.test(start)) {
            return ok(new GoalRoute(start, new Route(start, 0)));
        }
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
                            queue[tail++] = index;
                        }
                    }
                }
            }
            return err(incomplete ? Failure.INCOMPLETE : Failure.NO_PATH);
        } finally {
            reservation.close();
        }
    }

    /** Bounded continuation for construction only, disposed by the owner at cancellation. */
    public static final class RetreatScan implements AutoCloseable {
        public static final int RADIUS = 24;
        private static final long TOTAL_NS = 5_000_000_000L;
        private static final long SLICE_NS = 1_000_000L;
        private static final int MAX_EDGES_PER_PULSE = 64;
        private static final int WALK_EDGES = DX.length * 3;
        private static final int EDGES = WALK_EDGES + 2;
        public enum Status { RUNNING, FOUND, REFUSED, TIMED_OUT }

        private final Window window;
        private final int goal;
        private final long started;
        private final io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation lease;
        private final int[] queue;
        private final int[] parent;
        private int head;
        private int tail = 1;
        private int layerEnd = 1;
        private int depth;
        private int edge;
        private Status status = Status.RUNNING;
        private java.util.List<BlockPoint> witness = java.util.List.of();

        private RetreatScan(Window window, BlockPoint start, BlockPoint refuge, long now,
                io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation lease) {
            this.window = window;
            this.goal = window.index(refuge);
            this.started = now;
            this.lease = lease;
            queue = new int[window.cells()];
            parent = new int[window.cells()];
            Arrays.fill(parent, UNVISITED);
            int origin = window.index(start);
            queue[0] = origin;
            parent[origin] = origin;
            if (origin == goal) found();
        }

        public static Result<RetreatScan, Failure> start(Cuboid territory, BlockPoint start,
                BlockPoint refuge, MemoryBudget budget) {
            return start(territory, start, refuge, budget, System::nanoTime);
        }

        static Result<RetreatScan, Failure> start(Cuboid territory, BlockPoint start,
                BlockPoint refuge, MemoryBudget budget, java.util.function.LongSupplier time) {
            var window = Window.clipped(territory, start, RADIUS);
            if (!window.contains(start) || !window.contains(refuge)) return err(Failure.OUTSIDE_WINDOW);
            var held = budget.reserve(window.scratchBytes() + 2048).ok().toOptional();
            if (held.isEmpty()) return err(Failure.MEMORY_REFUSED);
            var reservation = held.orElseThrow();
            try {
                return ok(new RetreatScan(window, start, refuge, time.getAsLong(), reservation));
            } catch (RuntimeException | Error failure) {
                reservation.close();
                throw failure;
            }
        }

        /** Each pulse reads current loaded terrain. The complete result must be revalidated before use. */
        public Status advance(Reader walk, Reader shaft) {
            return advance(walk, shaft, System::nanoTime);
        }

        Status advance(Reader walk, Reader shaft, java.util.function.LongSupplier time) {
            if (status != Status.RUNNING) return status;
            long pulse = time.getAsLong();
            for (int count = 0; count < MAX_EDGES_PER_PULSE; count++) {
                long now = time.getAsLong();
                if (now - started >= TOTAL_NS) return status = Status.TIMED_OUT;
                if (now - pulse >= SLICE_NS) return status;
                if (head == tail || depth >= CitizenRouteTask.MAX_STEPS) return status = Status.REFUSED;
                int current = queue[head];
                var from = window.point(current);
                boolean vertical = edge >= WALK_EDGES;
                int direction = edge / 3;
                long x = (long) from.x() + (vertical ? 0 : DX[direction]);
                long z = (long) from.z() + (vertical ? 0 : DZ[direction]);
                long y = (long) from.y() + (vertical ? (edge == WALK_EDGES ? -1 : 1) : edge % 3 - 1);
                if (++edge == EDGES) {
                    edge = 0;
                    head++;
                }
                if (window.contains(x, y, z)) {
                    var to = new BlockPoint((int) x, (int) y, (int) z);
                    int index = window.index(to);
                    if (parent[index] == UNVISITED) {
                        var state = (vertical ? shaft : walk).read(from, to);
                        if (time.getAsLong() - started >= TOTAL_NS) return status = Status.TIMED_OUT;
                        if (state == Edge.PASSABLE) {
                            parent[index] = current;
                            queue[tail++] = index;
                            if (index == goal) {
                                found();
                                return status;
                            }
                        }
                    }
                }
                if (head == layerEnd) {
                    layerEnd = tail;
                    depth++;
                }
            }
            return status;
        }

        private void found() {
            var points = new java.util.ArrayList<BlockPoint>();
            for (int cursor = goal;; cursor = parent[cursor]) {
                points.add(window.point(cursor));
                if (parent[cursor] == cursor) break;
            }
            witness = java.util.List.copyOf(points.reversed());
            status = Status.FOUND;
        }

        public java.util.List<BlockPoint> witness() {
            return witness;
        }

        @Override public void close() {
            if (status == Status.RUNNING) status = Status.REFUSED;
            lease.close();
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
