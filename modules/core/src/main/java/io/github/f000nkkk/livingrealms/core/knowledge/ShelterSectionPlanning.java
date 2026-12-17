package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.UUID;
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

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** One detached speculative section per owner; owner observation callbacks must not reenter it. */
public final class ShelterSectionPlanning implements AutoCloseable {
    private static final int CAPTURE_CELLS = 128;
    private static final long CAPTURE_NANOS = 1_000_000;
    private static final long SNAPSHOT_OVERHEAD = 512;
    private static final ShelterBuildSite.Sample[] SAMPLES = ShelterBuildSite.Sample.values();

    /** The owner advances the revision whenever watched terrain, claims, support, or refuge changes. */
    public record Scope(UUID order, Revision revision, Cuboid cube, Cuboid halo, BlockPoint refuge) {
        public Scope {
            requireNonNull(order);
            requireNonNull(revision);
            requireNonNull(cube);
            requireNonNull(halo);
            requireNonNull(refuge);
        }
    }

    /** Evidence about one snapshot only, not permission to place or to skip live validation. */
    public record Outcome(Scope scope, Result<ShelterBuildPlan.Section, ShelterBuildPlan.Failure> plan) {}

    public enum Admission { CAPTURING, BUSY, INVALID, MEMORY_REFUSED }
    public enum Pulse { CAPTURING, WORKING, VALIDATING, IDLE, STALE }

    private final Thread owner = Thread.currentThread();
    private final SingleFlight<Outcome> flight;
    private final LongSupplier time;
    private Snapshot capturing;
    private Snapshot pending;
    private Outcome review;
    private int validated;
    private boolean obsolete;
    private boolean closed;
    private boolean operationActive;

    public ShelterSectionPlanning() {
        this(new SingleFlight<>(), System::nanoTime);
    }

    ShelterSectionPlanning(SingleFlight<Outcome> flight, LongSupplier time) {
        this.flight = requireNonNull(flight);
        this.time = requireNonNull(time);
    }

    public Admission begin(MaterializedShelter blueprint, Scope scope, int attempts, MemoryBudget budget,
            Predicate<NamespacedId> fullSolid) {
        enterOperation();
        try {
            if (closed) return Admission.INVALID;
            if (capturing != null || pending != null) return Admission.BUSY;
            int cells = ShelterBuildSite.sectionVolume(blueprint, scope.cube(), scope.halo(), scope.refuge(), attempts);
            if (cells == 0 || blueprint.blockCounts().stream().anyMatch(block -> !fullSolid.test(block.block()))) {
                return Admission.INVALID;
            }
            var held = budget.reserve(cells + SNAPSHOT_OVERHEAD).ok().toOptional();
            if (held.isEmpty()) return Admission.MEMORY_REFUSED;
            var lease = held.orElseThrow();
            try {
                capturing = new Snapshot(scope, blueprint, attempts, budget, lease, cells);
            } catch (RuntimeException | Error failure) {
                lease.close();
                throw failure;
            }
            return Admission.CAPTURING;
        } finally {
            operationActive = false;
        }
    }

    /** At most 128 loaded reads or approximately one millisecond, whichever comes first. */
    public Pulse pulse(Scope current, ShelterBuildSite.Reader ownerRead) {
        enterOperation();
        try {
            if (capturing == null) {
                if (pending == null) return Pulse.IDLE;
                if (!pending.scope.equals(current)) invalidateCurrent();
                if (obsolete) return Pulse.STALE;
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
                    snapshot.samples[index] = (byte) requireNonNull(ownerRead.read(snapshot.point(index))).ordinal();
                    snapshot.count++;
                }
                if (snapshot.count != snapshot.samples.length) return Pulse.CAPTURING;
                flight.submitRequired(snapshot::solve);
                capturing = null;
                pending = snapshot;
                obsolete = false;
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
     * Nonblocking. A successful answer is returned only after the owner has
     * re-read the complete halo, in bounded pulses, and matched the original
     * samples. The scope revision must still track changes between pulses.
     * Loss of an observed route, footing, or clearance invalidates the plan
     * even if the scope revision was not advanced.
     */
    public Option<Outcome> poll(Scope current, ShelterBuildSite.Reader ownerRead) {
        enterOperation();
        try {
            if (pending == null) return none();
            if (!pending.scope.equals(current)) obsolete = true;
            try {
                if (review == null) {
                    var answer = flight.poll().toOptional();
                    if (answer.isEmpty()) return none();
                    if (obsolete) {
                        retire();
                        return none();
                    }
                    review = answer.orElseThrow();
                }
                if (obsolete) {
                    retire();
                    return none();
                }
                if (review.plan().isOk()) {
                    long start = time.getAsLong();
                    for (int i = 0; i < CAPTURE_CELLS && validated < pending.samples.length
                            && time.getAsLong() - start < CAPTURE_NANOS; i++, validated++) {
                        if (requireNonNull(ownerRead.read(pending.point(validated))).ordinal() != pending.samples[validated]) {
                            retire();
                            return none();
                        }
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

    public void invalidate() {
        checkOwner();
        invalidateCurrent();
    }

    private void invalidateCurrent() {
        obsolete = true;
        if (capturing != null) {
            capturing.lease.close();
            capturing = null;
        }
        // The worker borrows the snapshot until its completion is consumed.
        if (review != null) retire();
    }

    /** Drain only when shutting down the owner; never call this from a tick. */
    @Override public void close() {
        invalidate();
        closed = true;
        try {
            flight.await();
        } finally {
            if (pending != null) retire();
        }
    }

    private void enterOperation() {
        checkOwner();
        operationActive = true;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Section planning belongs to its owner");
        if (operationActive) throw new IllegalStateException("Section planning operation already active");
    }

    /** Detached, written only by the owner before submission, then read only by the worker. */
    private static final class Snapshot {
        final Scope scope;
        final MaterializedShelter blueprint;
        final int attempts;
        final MemoryBudget budget;
        final MemoryReservation lease;
        final byte[] samples;
        final int width;
        final int depth;
        int count;

        Snapshot(Scope scope, MaterializedShelter blueprint, int attempts, MemoryBudget budget,
                MemoryReservation lease, int cells) {
            this.scope = scope;
            this.blueprint = blueprint;
            this.attempts = attempts;
            this.budget = budget;
            this.lease = lease;
            samples = new byte[cells];
            var halo = scope.halo();
            width = halo.max().x() - halo.min().x() + 1;
            depth = halo.max().z() - halo.min().z() + 1;
        }

        BlockPoint point(int index) {
            var min = scope.halo().min();
            int layer = index / width;
            return new BlockPoint(min.x() + index % width, min.y() + layer / depth, min.z() + layer % depth);
        }

        ShelterBuildSite.Sample sample(BlockPoint point) {
            var min = scope.halo().min();
            int index = ((point.y() - min.y()) * depth + point.z() - min.z()) * width + point.x() - min.x();
            return SAMPLES[samples[index]];
        }

        Outcome solve() {
            // Materials were checked by the owner before sampling; the worker needs no live registry.
            return new Outcome(scope, ShelterBuildSite.planSection(blueprint, scope.cube(), scope.halo(),
                    scope.refuge(), attempts, budget, material -> true, this::sample));
        }
    }
}
