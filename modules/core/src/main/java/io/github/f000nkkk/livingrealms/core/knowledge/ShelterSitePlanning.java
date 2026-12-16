package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.LongSupplier;
import java.util.function.Predicate;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.async.SingleFlight;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * One transient whole-site proposal; does not reserve stock, authorize actions, or edit the world.
 * Owner callbacks may observe the world but cannot reenter this planner.
 */
public final class ShelterSitePlanning implements AutoCloseable {
    private static final int CAPTURE_CELLS = 128;
    private static final long CAPTURE_NANOS = 1_000_000;
    private static final long SNAPSHOT_OVERHEAD = 512;
    private static final int RETAINED_BYTES_PER_ACTION = 64;
    private static final int STARTER_VOLUME = 125;
    private static final int BASE_DEADLINE_SECONDS = 5;
    private static final int MAX_EXTRA_SECONDS = 10;
    private static final ShelterBuildSite.Sample[] SAMPLES = ShelterBuildSite.Sample.values();

    /** The owner must replace this exact request on edits, revision or authorization changes. */
    public record Scope(UUID order, Revision revision, Cuboid site, BlockPoint refuge) {
        public Scope {
            requireNonNull(order);
            requireNonNull(revision);
            requireNonNull(site);
            requireNonNull(refuge);
        }
    }

    public record Outcome(Scope scope, Result<ShelterBuildSite.Schedule, ShelterBuildPlan.Failure> plan) {}
    public enum Admission { CAPTURING, BUSY, INVALID, MEMORY_REFUSED }
    public enum Pulse { CAPTURING, WORKING, VALIDATING, IDLE, STALE, UNKNOWN }

    private final Thread owner = Thread.currentThread();
    private final SingleFlight<Outcome> worker;
    private final LongSupplier time;
    private Snapshot capturing;
    private Snapshot pending;
    private Outcome review;
    private int validated;
    private boolean closed;
    private boolean operationActive;

    public ShelterSitePlanning() {
        this(new SingleFlight<>(), System::nanoTime);
    }

    ShelterSitePlanning(SingleFlight<Outcome> worker, LongSupplier time) {
        this.worker = requireNonNull(worker);
        this.time = requireNonNull(time);
    }

    /** Check actual block id/class on the owner; do not retain the validator. */
    public Admission begin(MaterializedShelter blueprint, Scope scope, int attempts, MemoryBudget budget,
            Predicate<NamespacedId> fullSolid, int possibleSupports) {
        enterOperation();
        try {
            if (closed) return Admission.INVALID;
            if (capturing != null || pending != null) return Admission.BUSY;
            int cells = ShelterBuildSite.wholeVolume(blueprint, scope.site(), scope.refuge(), attempts, possibleSupports);
            if (cells == 0 || blueprint.blockCounts().stream().anyMatch(block -> !fullSolid.test(block.block()))) {
                return Admission.INVALID;
            }
            long bytes = SNAPSHOT_OVERHEAD + cells + (long) RETAINED_BYTES_PER_ACTION
                    * (blueprint.cellCount() + 2 * possibleSupports);
            var lease = budget.reserve(bytes).ok().toOptional();
            if (lease.isEmpty()) return Admission.MEMORY_REFUSED;
            var held = lease.orElseThrow();
            try {
                capturing = new Snapshot(scope, blueprint, attempts, possibleSupports, cells, budget, held, time);
                return Admission.CAPTURING;
            } catch (RuntimeException | Error failure) {
                held.close();
                throw failure;
            }
        } finally {
            operationActive = false;
        }
    }

    /** At most 128 canonical cells and approximately one millisecond (a single native read may overrun). */
    public Pulse pulse(Scope current, ShelterBuildSite.Reader ownerRead) {
        enterOperation();
        try {
            if (capturing == null) {
                if (pending == null) return Pulse.IDLE;
                if (!pending.scope.equals(current)) {
                    invalidateCurrent();
                    return Pulse.STALE;
                }
                if (pending.cancelled.get()) return Pulse.STALE;
                return review == null ? Pulse.WORKING : Pulse.VALIDATING;
            }
            if (!capturing.scope.equals(current)) {
                invalidateCurrent();
                return Pulse.STALE;
            }
            var snapshot = capturing;
            try {
                long pulse = time.getAsLong();
                for (int i = 0; i < CAPTURE_CELLS && snapshot.count < snapshot.samples.length
                        && time.getAsLong() - pulse < CAPTURE_NANOS; i++) {
                    int index = snapshot.count;
                    var sample = requireNonNull(ownerRead.read(snapshot.point(index)));
                    if (sample == ShelterBuildSite.Sample.UNKNOWN) {
                        snapshot.lease.close();
                        capturing = null;
                        return Pulse.UNKNOWN;
                    }
                    snapshot.samples[index] = (byte) sample.ordinal();
                    snapshot.count++;
                }
                if (snapshot.count != snapshot.samples.length) return Pulse.CAPTURING;
                worker.submitRequired(snapshot::solve);
                capturing = null;
                pending = snapshot;
                return Pulse.WORKING;
            } catch (RuntimeException | Error failure) {
                snapshot.lease.close();
                capturing = null;
                throw failure;
            }
        } finally {
            operationActive = false;
        }
    }

    /**
     * Never wait on the owner. Re-read all equivalent observed cells before accepting
     * a successful proposal. The host still needs exact scope and native checks on use.
     */
    public Option<Outcome> poll(Scope current, ShelterBuildSite.Reader ownerRead) {
        enterOperation();
        try {
            if (pending == null) return none();
            if (!pending.scope.equals(current)) {
                invalidateCurrent();
                if (pending == null) return none();
            }
            try {
                if (review == null) {
                    var ready = worker.poll().toOptional();
                    if (ready.isEmpty()) return none();
                    review = ready.orElseThrow();
                }
                if (pending.cancelled.get()) {
                    retire();
                    return none();
                }
                if (review.plan().isOk()) {
                    long pulse = time.getAsLong();
                    for (int i = 0; i < CAPTURE_CELLS && validated < pending.samples.length
                            && time.getAsLong() - pulse < CAPTURE_NANOS; i++) {
                        var observed = requireNonNull(ownerRead.read(pending.point(validated)));
                        if (observed.ordinal() != pending.samples[validated]) {
                            retire();
                            return none();
                        }
                        validated++;
                    }
                    if (validated != pending.samples.length) return none();
                }
                var answer = review;
                retire();
                return some(answer);
            } catch (RuntimeException | Error failure) {
                retire();
                throw failure;
            }
        } finally {
            operationActive = false;
        }
    }

    private void retire() {
        pending.lease.close();
        pending = null;
        review = null;
        validated = 0;
    }

    /** Discard capturing/review immediately; the active worker releases only after its bounded result. */
    public void invalidate() {
        checkOwner();
        invalidateCurrent();
    }

    private void invalidateCurrent() {
        if (capturing != null) {
            capturing.lease.close();
            capturing = null;
        }
        if (pending != null) pending.cancelled.set(true);
        if (review != null) retire();
    }

    @Override public void close() {
        invalidate();
        closed = true;
        try {
            worker.await();
        } finally {
            if (pending != null) retire();
        }
    }

    private void enterOperation() {
        checkOwner();
        operationActive = true;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Site planning belongs to its owner");
        // Terrain and material observations are synchronous, read-only ports. A nested
        // mutation could otherwise retire the snapshot before the outer call submits it.
        if (operationActive) throw new IllegalStateException("Site planning operation already active");
    }

    private static final class Snapshot {
        final Scope scope;
        final MaterializedShelter blueprint;
        final int attempts;
        final int supports;
        final MemoryBudget budget;
        final MemoryReservation lease;
        final LongSupplier time;
        final byte[] samples;
        final int width;
        final int depth;
        final AtomicBoolean cancelled = new AtomicBoolean();
        int count;

        Snapshot(Scope scope, MaterializedShelter blueprint, int attempts, int supports, int cells,
                MemoryBudget budget, MemoryReservation lease, LongSupplier time) {
            this.scope = scope;
            this.blueprint = blueprint;
            this.attempts = attempts;
            this.supports = supports;
            this.budget = budget;
            this.lease = lease;
            this.time = time;
            this.samples = new byte[cells];
            width = scope.site().max().x() - scope.site().min().x() + 1;
            depth = scope.site().max().z() - scope.site().min().z() + 1;
        }

        BlockPoint point(int index) {
            var min = scope.site().min();
            int layer = index / width;
            return new BlockPoint(min.x() + index % width, min.y() + layer / depth, min.z() + layer % depth);
        }

        ShelterBuildSite.Sample sample(BlockPoint point) {
            var min = scope.site().min();
            int index = ((point.y() - min.y()) * depth + point.z() - min.z()) * width + point.x() - min.x();
            return SAMPLES[samples[index]];
        }

        Outcome solve() {
            long begin = time.getAsLong();
            int extra = Math.min(MAX_EXTRA_SECONDS, (blueprint.cellCount() - 1) / STARTER_VOLUME);
            long allowed = TimeUnit.SECONDS.toNanos(BASE_DEADLINE_SECONDS + extra);
            Runnable checkpoint = () -> {
                if (cancelled.get() || time.getAsLong() - begin >= allowed) throw SearchInterrupted.INSTANCE;
            };
            try {
                checkpoint.run();
                var plan = ShelterBuildSite.planDetached(blueprint, scope.site(), scope.refuge(), attempts,
                        budget, this::sample, supports, checkpoint);
                checkpoint.run();
                return new Outcome(scope, plan);
            } catch (SearchInterrupted expired) {
                return new Outcome(scope, err(ShelterBuildPlan.Failure.SEARCH_LIMIT));
            }
        }
    }

    private static final class SearchInterrupted extends RuntimeException {
        private static final long serialVersionUID = 1L;
        static final SearchInterrupted INSTANCE = new SearchInterrupted();
        private SearchInterrupted() { super(null, null, false, false); }
    }
}
