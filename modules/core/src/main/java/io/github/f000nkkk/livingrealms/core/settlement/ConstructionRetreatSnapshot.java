package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Bounded flat-site snapshot. Terrain reads stay on the owner; the solver consumes only detached bytes. */
public final class ConstructionRetreatSnapshot implements AutoCloseable {
    public static final int MAX_RADIUS = CitizenRouteTask.MAX_STEPS;
    private static final int STARTER_VOLUME = 96;
    private static final int MAX_EXTRA_BANDS = 10;
    private static final long SECOND_NS = 1_000_000_000L;
    private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final byte ORIGIN = 5;
    private static final long CAPTURE_SLICE_NS = 1_000_000L;
    private static final int CAPTURE_CELLS = 128;

    private final BlockPoint start;
    private final BlockPoint refuge;
    private final Cuboid area;
    private final int width;
    private final int stepLimit;
    private final byte[] open;
    private final MemoryBudget budget;
    private final MemoryReservation lease;
    private final LongSupplier time;
    private final long began;
    private final long allowance;
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private int captured;
    private int capturedEndpoints;
    private boolean blockedEndpoint;

    private ConstructionRetreatSnapshot(BlockPoint start, BlockPoint refuge, Cuboid area, int width, int cells,
            int stepLimit, MemoryBudget budget, MemoryReservation lease, long allowance, LongSupplier time) {
        this.start = start;
        this.refuge = refuge;
        this.area = area;
        this.width = width;
        this.stepLimit = stepLimit;
        this.open = new byte[cells];
        this.budget = budget;
        this.lease = lease;
        this.time = time;
        this.allowance = allowance;
        began = time.getAsLong();
    }

    /** The caller supplies the approved placement count of the active work scope, not the entire settlement. */
    public static Option<ConstructionRetreatSnapshot> start(Cuboid territory, BlockPoint start,
            BlockPoint refuge, int placements, MemoryBudget budget) {
        return start(territory, start, refuge, placements, budget, System::nanoTime);
    }

    static Option<ConstructionRetreatSnapshot> start(Cuboid territory, BlockPoint start,
            BlockPoint refuge, int placements, MemoryBudget budget, LongSupplier time) {
        return start(territory, start, refuge, placements, MAX_RADIUS, budget, time);
    }

    static Option<ConstructionRetreatSnapshot> startWalk(Cuboid territory, CitizenRouteTask task,
            MemoryBudget budget, LongSupplier time) {
        return start(territory, task.expected(), task.goal(), 1, task.remaining(), budget, time);
    }

    private static Option<ConstructionRetreatSnapshot> start(Cuboid territory, BlockPoint start,
            BlockPoint refuge, int placements, int stepLimit, MemoryBudget budget, LongSupplier time) {
        long distance = distance(start.x(), start.z(), refuge);
        if (placements <= 0 || !territory.contains(start) || !territory.contains(refuge) || start.y() != refuge.y()
                || start.y() <= territory.min().y() || start.y() >= territory.max().y()
                || distance > stepLimit) return none();
        // A complete path via any candidate requires at least the endpoint
        // distance, plus twice the distance outside their bounding rectangle.
        long margin = (stepLimit - distance) / 2;
        int x0 = (int) Math.max(territory.min().x(), Math.min(start.x(), refuge.x()) - margin);
        int x1 = (int) Math.min(territory.max().x(), Math.max(start.x(), refuge.x()) + margin);
        int z0 = (int) Math.max(territory.min().z(), Math.min(start.z(), refuge.z()) - margin);
        int z1 = (int) Math.min(territory.max().z(), Math.max(start.z(), refuge.z()) + margin);
        var area = new Cuboid(new BlockPoint(x0, start.y() - 1, z0),
                new BlockPoint(x1, start.y() + 1, z1));
        int width = x1 - x0 + 1;
        int cells = width * (z1 - z0 + 1);
        var admitted = budget.reserve(cells + 512).ok().toOptional();
        if (admitted.isEmpty()) return none();
        var lease = admitted.orElseThrow();
        try {
            return some(new ConstructionRetreatSnapshot(start, refuge, area, width, cells,
                    stepLimit, budget, lease, allowance(placements), time));
        } catch (RuntimeException | Error failure) {
            lease.close();
            throw failure;
        }
    }

    private static long allowance(int placements) {
        // Five seconds for up to one starter house. Each additional started
        // volume band adds one second, with a hard worker/admission ceiling.
        int extra = Math.min(MAX_EXTRA_BANDS, (placements - 1) / STARTER_VOLUME);
        return (5L + extra) * SECOND_NS;
    }

    private static long distance(int x, int z, BlockPoint point) {
        return Math.abs((long) x - point.x()) + Math.abs((long) z - point.z());
    }

    public Cuboid area() { return area; }

    /** Owner only. True means capture completed or an endpoint already ruled out this path. */
    public boolean capture(Predicate<BlockPoint> passable) {
        if (blockedEndpoint) return true;
        long pulse = time.getAsLong();
        int origin = index(start), target = index(refuge);
        for (int i = 0; i < CAPTURE_CELLS && captured < open.length && !expired()
                && time.getAsLong() - pulse < CAPTURE_SLICE_NS; i++) {
            if (capturedEndpoints < 2) {
                boolean first = capturedEndpoints == 0;
                if (!passable.test(first ? start : refuge)) {
                    blockedEndpoint = true;
                    return true;
                }
                open[first ? origin : target] = 1;
                capturedEndpoints = origin == target ? 2 : capturedEndpoints + 1;
                continue;
            }
            int cell = captured++;
            if (cell == origin || cell == target) continue;
            int x = area.min().x() + cell % width;
            int z = area.min().z() + cell / width;
            if (distance(x, z, start) + distance(x, z, refuge) <= stepLimit
                    && passable.test(new BlockPoint(x, start.y(), z))) open[cell] = 1;
        }
        return captured == open.length;
    }

    public boolean expired() { return cancelled.get() || deadlineReached(); }

    // A worker closes its lease before publishing; the owner still checks age.
    boolean deadlineReached() { return time.getAsLong() - began >= allowance; }

    public void cancel() { cancelled.set(true); }

    private int index(BlockPoint point) {
        return (point.z() - area.min().z()) * width + point.x() - area.min().x();
    }

    /** A complete flat snapshot can rule out a route before a worker is allocated. */
    boolean hasWalkableEndpoints() {
        return open[index(start)] != 0 && open[index(refuge)] != 0;
    }

    /** Worker only. No server, entity, callback, or mutable world handle crosses the thread boundary. */
    public List<BlockPoint> solve() {
        int origin = index(start), target = index(refuge);
        // Endpoint rejection is terminal even when the remaining terrain was never captured.
        if (!hasWalkableEndpoints() || captured != open.length || expired()) return List.of();
        var held = budget.reserve((long) open.length * (Integer.BYTES + Byte.BYTES) + 2048).ok().toOptional();
        if (held.isEmpty()) return List.of();
        try (var scratch = held.orElseThrow()) {
            return flatRoute(origin, target);
        }
    }

    private List<BlockPoint> flatRoute(int origin, int target) {
        if (origin == target) return expired() ? List.of() : List.of(start);
        // Four integer neighbors, no per-edge position objects or vertical probes.
        int[] queue = new int[open.length];
        byte[] parent = new byte[open.length];
        queue[0] = origin;
        parent[origin] = ORIGIN;
        int depth = 0, tail = 1, layerEnd = 1;
        int rows = open.length / width;
        for (int head = 0; head < tail && !expired(); head++) {
            int cell = queue[head];
            if (depth < stepLimit) {
                int x = cell % width, z = cell / width;
                for (int i = 0; i < DIRECTIONS.length; i++) {
                    int nx = x + DIRECTIONS[i][0], nz = z + DIRECTIONS[i][1];
                    if (nx < 0 || nz < 0 || nx >= width || nz >= rows) continue;
                    int next = nz * width + nx;
                    if (open[next] != 0 && parent[next] == 0) {
                        parent[next] = (byte) (i + 1);
                        // Unit edge costs: first discovery already proves the shortest path.
                        if (next == target) return witness(next, parent);
                        queue[tail++] = next;
                    }
                }
            }
            if (head + 1 == layerEnd) {
                layerEnd = tail;
                depth++;
            }
        }
        return List.of();
    }

    private List<BlockPoint> witness(int target, byte[] parent) {
        var reversed = new ArrayList<BlockPoint>();
        for (int cell = target;;) {
            reversed.add(new BlockPoint(area.min().x() + cell % width, start.y(), area.min().z() + cell / width));
            byte direction = parent[cell];
            if (direction == ORIGIN) break;
            cell -= DIRECTIONS[direction - 1][0] + DIRECTIONS[direction - 1][1] * width;
        }
        return expired() ? List.of() : List.copyOf(reversed.reversed());
    }

    @Override public void close() {
        cancel();
        lease.close();
    }
}
