package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.async.SingleFlight;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;

/** Small, owner-thread admission queue for independent plans of flat work routes. */
public final class CitizenTravelPlanning implements AutoCloseable {
    private static final int CAPACITY = 2;
    private static final Pulse WAIT = new Pulse(true, List.of());
    private static final Pulse FALLBACK = new Pulse(false, List.of());

    /** Empty and not waiting leaves the normal live search available to the caller. */
    public record Pulse(boolean waiting, List<BlockPoint> witness) {}

    private final Thread owner = Thread.currentThread();
    private final Map<UUID, Search> active = new LinkedHashMap<>();
    private final Executor worker;
    private final LongSupplier clock;
    private final BiConsumer<UUID, RuntimeException> onFailure;

    private static final class Search {
        final CitizenRouteTask task;
        final ConstructionRetreatSnapshot snapshot;
        final SingleFlight<List<BlockPoint>> flight;
        boolean retired;

        Search(CitizenRouteTask task, ConstructionRetreatSnapshot snapshot, Executor worker) {
            this.task = task;
            this.snapshot = snapshot;
            flight = new SingleFlight<>(worker);
        }
    }

    public CitizenTravelPlanning() {
        this(Thread::startVirtualThread, System::nanoTime);
    }

    /** Reports one resident's failed detached optimization on the owner thread. */
    public CitizenTravelPlanning(BiConsumer<UUID, RuntimeException> onFailure) {
        this(Thread::startVirtualThread, System::nanoTime, onFailure);
    }

    CitizenTravelPlanning(Executor worker, LongSupplier clock) {
        this(worker, clock, (resident, failure) -> { throw failure; });
    }

    CitizenTravelPlanning(Executor worker, LongSupplier clock, BiConsumer<UUID, RuntimeException> onFailure) {
        this.worker = worker;
        this.clock = clock;
        this.onFailure = java.util.Objects.requireNonNull(onFailure);
    }

    /** Prefer a worker before the first attempt when a flat route exceeds the ordinary walk radius. */
    public static boolean prefersInitialSnapshot(CitizenRouteTask task) {
        var start = task.expected();
        var goal = task.goal();
        long distance = flatDistance(start, goal);
        return start.y() == goal.y() && distance > CitizenPathSearch.HORIZONTAL_RADIUS
                && distance <= task.remaining();
    }

    private static long flatDistance(BlockPoint start, BlockPoint goal) {
        return Math.abs((long) start.x() - goal.x()) + Math.abs((long) start.z() - goal.z());
    }

    /** Retire cancelled, advanced or superseded routes without freeing a running worker slot early. */
    public void retain(BiPredicate<UUID, CitizenRouteTask> current) {
        checkOwner();
        var entries = active.entrySet().iterator();
        while (entries.hasNext()) {
            var entry = entries.next();
            var search = entry.getValue();
            if (!search.retired && current.test(entry.getKey(), search.task)) continue;
            search.retired = true;
            if (search.flight.isOccupied()) {
                search.snapshot.cancel();
                try {
                    if (search.flight.poll().isNone()) continue;
                } catch (RuntimeException | Error failure) {
                    // The worker has closed its snapshot. A consumed failure
                    // must not keep this resident's admission slot occupied.
                    var resident = entry.getKey();
                    entries.remove();
                    reportFailure(resident, failure);
                    continue;
                }
            } else {
                search.snapshot.close();
            }
            entries.remove();
        }
    }

    /** Capture one bounded slice on the owner, or poll only this resident's immutable result. */
    public Pulse pulse(UUID resident, CitizenRouteTask task, Cuboid territory,
            MemoryBudget memory, Predicate<BlockPoint> standing) {
        checkOwner();
        var search = active.get(resident);
        if (search != null && (search.retired || search.task != task)) return WAIT;
        if (search == null) {
            var start = task.expected();
            var goal = task.goal();
            if (start.y() != goal.y() || start.equals(goal) || !territory.contains(start)
                    || flatDistance(start, goal) > task.remaining()) return FALLBACK;
            var bounds = localWindow(territory, start);
            // Reject geometry that the detached flat solver cannot represent,
            // even while all worker slots belong to other residents.
            if (!bounds.contains(goal) || start.y() <= bounds.min().y()
                    || start.y() >= bounds.max().y()) return FALLBACK;
            if (active.size() == CAPACITY) return WAIT;
            var captured = ConstructionRetreatSnapshot.startWalk(bounds, task, memory, clock).toOptional();
            if (captured.isEmpty()) return FALLBACK;
            search = new Search(task, captured.orElseThrow(), worker);
            active.put(resident, search);
        }
        var snapshot = search.snapshot;
        if (search.flight.isOccupied()) {
            try {
                var solved = search.flight.poll().toOptional();
                if (solved.isEmpty()) {
                    if (!snapshot.deadlineReached()) return WAIT;
                    // Let the owner use the live path once, but keep the
                    // worker's slot until retain() has observed it quiesce.
                    search.retired = true;
                    snapshot.cancel();
                    return FALLBACK;
                }
                active.remove(resident);
                if (snapshot.deadlineReached()) return FALLBACK;
                return new Pulse(false, solved.orElseThrow());
            } catch (RuntimeException | Error failure) {
                active.remove(resident);
                reportFailure(resident, failure);
                return FALLBACK;
            }
        }
        try {
            if (snapshot.expired()) {
                active.remove(resident);
                snapshot.close();
                return FALLBACK;
            }
            boolean captured = snapshot.capture(standing);
            if (snapshot.expired() || (captured && !snapshot.hasWalkableEndpoints())) {
                active.remove(resident);
                snapshot.close();
                return FALLBACK;
            }
            if (captured) {
                search.flight.submit(() -> {
                    try (snapshot) {
                        return snapshot.solve();
                    }
                });
            }
        } catch (RuntimeException | Error failure) {
            active.remove(resident);
            snapshot.close();
            reportFailure(resident, failure);
            return FALLBACK;
        }
        return WAIT;
    }

    private void reportFailure(UUID resident, Throwable failure) {
        if (failure instanceof Error fatal) throw fatal;
        if (failure instanceof CompletionException && failure.getCause() instanceof Error fatal) throw fatal;
        onFailure.accept(resident, (RuntimeException) failure);
    }

    private static Cuboid localWindow(Cuboid territory, BlockPoint origin) {
        int radius = CitizenPathSearch.CONSTRUCTION_RADIUS;
        return new Cuboid(
                new BlockPoint((int) Math.max(territory.min().x(), (long) origin.x() - radius),
                        territory.min().y(), (int) Math.max(territory.min().z(), (long) origin.z() - radius)),
                new BlockPoint((int) Math.min(territory.max().x(), (long) origin.x() + radius),
                        territory.max().y(), (int) Math.min(territory.max().z(), (long) origin.z() + radius)));
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Citizen travel planning belongs to another thread");
        }
    }

    @Override public void close() {
        checkOwner();
        // Cancel all before draining, so a slow early search does not hold a later one open.
        active.values().forEach(search -> search.snapshot.cancel());
        RuntimeException failure = null;
        for (var search : active.values()) {
            try {
                if (search.flight.isOccupied()) search.flight.await();
                else search.snapshot.close();
            } catch (RuntimeException error) {
                if (failure == null) failure = error;
                else if (failure != error) failure.addSuppressed(error);
            }
        }
        active.clear();
        if (failure != null) throw failure;
    }
}
