package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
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
    private static final long TOTAL_NS = 5_000_000_000L;
    private static final long CAPTURE_SLICE_NS = 1_000_000L;
    private static final int CAPTURE_CELLS = 128;
    private static final CitizenPathSearch.Reader NO_SHAFT = (from, to) -> CitizenPathSearch.Edge.BLOCKED;

    private final BlockPoint start;
    private final BlockPoint refuge;
    private final Cuboid area;
    private final int width;
    private final byte[] open;
    private final MemoryBudget budget;
    private final MemoryReservation lease;
    private final long began;
    private final AtomicBoolean cancelled = new AtomicBoolean();
    private int captured;

    private ConstructionRetreatSnapshot(BlockPoint start, BlockPoint refuge, Cuboid area, int width, int cells,
            MemoryBudget budget, MemoryReservation lease) {
        this.start = start;
        this.refuge = refuge;
        this.area = area;
        this.width = width;
        this.open = new byte[cells];
        this.budget = budget;
        this.lease = lease;
        began = System.nanoTime();
    }

    public static Option<ConstructionRetreatSnapshot> start(Cuboid territory, BlockPoint start,
            BlockPoint refuge, MemoryBudget budget) {
        if (!territory.contains(start) || !territory.contains(refuge) || start.y() != refuge.y()
                || start.y() <= territory.min().y() || start.y() >= territory.max().y()) return none();
        int radius = CitizenPathSearch.RetreatScan.RADIUS;
        int x0 = (int) Math.max(territory.min().x(), (long) start.x() - radius);
        int x1 = (int) Math.min(territory.max().x(), (long) start.x() + radius);
        int z0 = (int) Math.max(territory.min().z(), (long) start.z() - radius);
        int z1 = (int) Math.min(territory.max().z(), (long) start.z() + radius);
        var area = new Cuboid(new BlockPoint(x0, start.y() - 1, z0),
                new BlockPoint(x1, start.y() + 1, z1));
        if (!area.contains(refuge)) return none();
        int width = x1 - x0 + 1;
        int cells = width * (z1 - z0 + 1);
        var admitted = budget.reserve(cells + 512).ok().toOptional();
        if (admitted.isEmpty()) return none();
        var lease = admitted.orElseThrow();
        try {
            return some(new ConstructionRetreatSnapshot(start, refuge, area, width, cells, budget, lease));
        } catch (RuntimeException | Error failure) {
            lease.close();
            throw failure;
        }
    }

    public Cuboid area() { return area; }

    /** Called only by the owner before handing the complete snapshot to a worker. */
    public boolean capture(Predicate<BlockPoint> passable) {
        long pulse = System.nanoTime();
        for (int i = 0; i < CAPTURE_CELLS && captured < open.length && !expired()
                && System.nanoTime() - pulse < CAPTURE_SLICE_NS; i++, captured++) {
            var point = new BlockPoint(area.min().x() + captured % width, start.y(),
                    area.min().z() + captured / width);
            if (passable.test(point)) open[captured] = 1;
        }
        return captured == open.length;
    }

    public boolean expired() { return cancelled.get() || System.nanoTime() - began >= TOTAL_NS; }

    public void cancel() { cancelled.set(true); }

    private boolean open(BlockPoint point) {
        return point.y() == start.y() && area.contains(point)
                && open[(point.z() - area.min().z()) * width + point.x() - area.min().x()] != 0;
    }

    /** Worker only. No server, entity, callback, or mutable world handle crosses the thread boundary. */
    public List<BlockPoint> solve() {
        if (captured != open.length || expired() || !open(start) || !open(refuge)) return List.of();
        var opened = CitizenPathSearch.RetreatScan.start(area, start, refuge, budget, () -> began)
                .ok().toOptional();
        if (opened.isEmpty()) return List.of();
        try (var scan = opened.orElseThrow()) {
            CitizenPathSearch.Reader walk = (from, to) -> open(to)
                    ? CitizenPathSearch.Edge.PASSABLE : CitizenPathSearch.Edge.BLOCKED;
            while (!expired()) {
                var state = scan.advance(walk, NO_SHAFT);
                if (state == CitizenPathSearch.RetreatScan.Status.FOUND) {
                    return expired() ? List.of() : scan.witness();
                }
                if (state != CitizenPathSearch.RetreatScan.Status.RUNNING) break;
            }
            return List.of();
        }
    }

    @Override public void close() {
        cancel();
        lease.close();
    }
}
