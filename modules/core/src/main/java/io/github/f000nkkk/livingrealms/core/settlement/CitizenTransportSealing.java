package io.github.f000nkkk.livingrealms.core.settlement;

import java.io.IOException;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.function.BooleanSupplier;

import io.github.f000nkkk.livingrealms.foundation.async.SingleFlight;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.persistence.file.DirectorySync;

import static java.util.Objects.requireNonNull;

/** Owner-confined admission; independent cold writes execute without native world access. */
public final class CitizenTransportSealing implements AutoCloseable {
    private static final int WATCHES_PER_TICK = 64;

    public enum Status { WAITING, SEALED, FAILED, STALE }
    public enum ReviewStatus { WAITING, LOADED, FAILED, STALE }

    /** Detached bytes, never permission to publish or retire a transport. */
    public record ReviewResult(ReviewStatus status, byte[] evidence) {
        public ReviewResult { evidence = evidence.clone(); }
        @Override public byte[] evidence() { return evidence.clone(); }
    }

    public static final class Review {
        private final CitizenTransportJournal.Selection selection;
        private Review(CitizenTransportJournal.Selection selection) { this.selection = selection; }
    }

    /** In-memory identity, never reconstructed from a journal file. */
    public static final class Attempt {
        private final CitizenTransportJournal.Selection selection;
        private Attempt(CitizenTransportJournal.Selection selection) { this.selection = selection; }
    }

    private static final class Pending {
        final Attempt attempt;
        final SingleFlight<Status> flight;
        final ScopedWorkQuota.Lease quota;
        final MemoryReservation memory;
        Status result = Status.WAITING;

        Pending(Attempt attempt, Executor executor, ScopedWorkQuota.Lease quota, MemoryReservation memory) {
            this.attempt = attempt;
            flight = new SingleFlight<>(executor);
            this.quota = quota;
            this.memory = memory;
        }

        void release() {
            memory.close();
            quota.close();
        }
    }

    private static final class PendingReview {
        final Review review;
        final SingleFlight<ReviewResult> flight;
        final ScopedWorkQuota.Lease quota;
        final MemoryReservation memory;

        PendingReview(Review review, Executor executor, ScopedWorkQuota.Lease quota, MemoryReservation memory) {
            this.review = review;
            this.flight = new SingleFlight<>(executor);
            this.quota = quota;
            this.memory = memory;
        }

        void release() {
            memory.close();
            quota.close();
        }
    }

    /** Owner-only liveness probe, never captured by a detached worker. */
    private static final class Watch {
        final Pending pending;
        final CitizenTransportOrders orders;
        final CitizenTransportOrders.Publication publication;
        final BooleanSupplier projectionCurrent;
        boolean abandoned;

        Watch(Pending pending, CitizenTransportOrders orders, CitizenTransportOrders.Publication publication,
                BooleanSupplier projectionCurrent) {
            this.pending = pending;
            this.orders = orders;
            this.publication = publication;
            this.projectionCurrent = projectionCurrent;
        }
    }

    /** Owner-confined review lifetime; a lost projection never consumes evidence. */
    private static final class ReviewWatch {
        final PendingReview pending;
        final BooleanSupplier projectionCurrent;
        boolean abandoned;

        ReviewWatch(PendingReview pending, BooleanSupplier projectionCurrent) {
            this.pending = pending;
            this.projectionCurrent = projectionCurrent;
        }
    }

    private final Thread owner = Thread.currentThread();
    private final Map<UUID, Pending> active = new LinkedHashMap<>();
    private final Map<UUID, PendingReview> reviews = new LinkedHashMap<>();
    private final LinkedHashMap<UUID, Watch> watches = new LinkedHashMap<>();
    private final LinkedHashMap<UUID, ReviewWatch> reviewWatches = new LinkedHashMap<>();
    private final ScopedWorkQuota quota;
    private final MemoryBudget memory;
    private final DirectorySync sync;
    private final Executor executor;
    private final Path worldRoot;
    private boolean closed;

    public CitizenTransportSealing(ScopedWorkQuota.Limits limits, MemoryBudget memory, DirectorySync sync) {
        this(limits, memory, sync, Thread::startVirtualThread, null);
    }

    public CitizenTransportSealing(ScopedWorkQuota.Limits limits, MemoryBudget memory, DirectorySync sync, Path worldRoot) {
        this(limits, memory, sync, Thread::startVirtualThread, requireNonNull(worldRoot).toAbsolutePath());
    }

    CitizenTransportSealing(ScopedWorkQuota.Limits limits, MemoryBudget memory, DirectorySync sync, Executor executor) {
        this(limits, memory, sync, executor, null);
    }

    private CitizenTransportSealing(ScopedWorkQuota.Limits limits, MemoryBudget memory, DirectorySync sync,
            Executor executor, Path worldRoot) {
        this.worldRoot = worldRoot;
        quota = new ScopedWorkQuota(limits);
        this.memory = requireNonNull(memory);
        this.sync = requireNonNull(sync);
        this.executor = requireNonNull(executor);
    }

    /** Deterministic world-local identity: retained evidence prevents reusing an order/direction. */
    static final String INTENT_PREFIX = "livingrealms-transport-";
    static final String INTENT_SUFFIX = ".intent";

    public static Path intentPath(Path worldRoot, CitizenTransportJournal.Selection selection) {
        requireNonNull(selection);
        return intentPath(worldRoot, selection.order().id(), selection.transfer());
    }

    static Path intentPath(Path worldRoot, UUID order, CitizenTransportOrders.Transfer transfer) {
        return requireNonNull(worldRoot).resolve(INTENT_PREFIX + requireNonNull(order)
                + "-" + requireNonNull(transfer).name() + INTENT_SUFFIX);
    }

    public Optional<Attempt> submit(CitizenTransportJournal.Selection selection, byte[] evidence) {
        checkOwner();
        if (worldRoot == null) return Optional.empty();
        return submit(intentPath(worldRoot, selection), selection, evidence);
    }

    /** Trusted unique path. No queued world objects or callback closures leave the owner thread. */
    Optional<Attempt> submit(Path path, CitizenTransportJournal.Selection selection, byte[] evidence) {
        checkOwner();
        requireNonNull(path);
        requireNonNull(selection);
        requireNonNull(evidence);
        var order = selection.order();
        if (closed || active.containsKey(order.id()) || reviews.containsKey(order.id()) || evidence.length == 0
                || evidence.length > CitizenTransportJournal.MAX_EVIDENCE_BYTES) return Optional.empty();
        var lease = quota.acquire(new ScopedWorkQuota.Scope(order.kingdom(), order.settlement())).orElse(null);
        if (lease == null) return Optional.empty();
        if (!lease.bindResident(selection.worker())) {
            lease.close();
            return Optional.empty();
        }
        // Journal readback, detached copies and bounded header/checksum scratch.
        var reservation = memory.reserve(8L * evidence.length + 32_768).ok().toOptional().orElse(null);
        if (reservation == null) {
            lease.close();
            return Optional.empty();
        }
        var attempt = new Attempt(selection);
        var pending = new Pending(attempt, executor, lease, reservation);
        try {
            var bytes = evidence.clone();
            var target = path.toAbsolutePath();
            var host = sync;
            pending.flight.submitRequired(() -> {
                try {
                    CitizenTransportJournal.sealForPublication(target, selection, bytes, host);
                    return Status.SEALED;
                } catch (IOException | RuntimeException error) {
                    return Status.FAILED;
                }
            });
            active.put(order.id(), pending);
            return Optional.of(attempt);
        } catch (RuntimeException | Error failure) {
            pending.release();
            throw failure;
        }
    }

    private Pending find(Attempt attempt) {
        var pending = active.get(requireNonNull(attempt).selection.order().id());
        return pending != null && pending.attempt == attempt ? pending : null;
    }

    /**
     * Bind accepted work to its original publication and owner-side projection.
     * The owner must tick maintain; no native access or liveness callbacks on the I/O thread.
     */
    public boolean monitor(Attempt attempt, CitizenTransportJournal.Selection selected,
            CitizenTransportOrders orders, CitizenTransportOrders.Publication publication,
            BooleanSupplier projectionCurrent) {
        checkOwner();
        requireNonNull(orders);
        requireNonNull(projectionCurrent);
        var pending = find(attempt);
        if (pending == null || !attempt.selection.equals(selected)
                || !orders.isPublicationCurrent(publication, selected)
                || watches.containsKey(selected.order().id())) {
            return false;
        }
        watches.put(selected.order().id(), new Watch(pending, orders, publication, projectionCurrent));
        return true;
    }

    /**
     * Round-robin bounded owner tick. Abandon lost projections immediately when observed,
     * but retain technical quota and memory until accepted I/O actually completes.
     * Never delete evidence, wait on I/O, or apply a native effect here.
     */
    public void maintain() {
        checkOwner();
        int writeBudget = Math.min(watches.size(), reviewWatches.isEmpty() ? WATCHES_PER_TICK : WATCHES_PER_TICK / 2);
        int reviewBudget = Math.min(reviewWatches.size(), WATCHES_PER_TICK - writeBudget);
        writeBudget = Math.min(watches.size(), WATCHES_PER_TICK - reviewBudget);
        maintainWrites(writeBudget);
        maintainReviews(reviewBudget);
    }

    private void maintainWrites(int remaining) {
        while (remaining-- > 0) {
            var entry = watches.pollFirstEntry();
            var id = entry.getKey();
            var watch = entry.getValue();
            refreshWriteWatch(watch);
            if (watch.abandoned && observe(watch.pending) != Status.WAITING) {
                active.remove(id).release();
            } else {
                watches.put(id, watch);
            }
        }
    }

    /** Revalidate at the actual owner consumption boundary, not just at a preceding maintenance tick. */
    private static void refreshWriteWatch(Watch watch) {
        if (watch.abandoned) {
            return;
        }
        boolean current = false;
        try {
            current = watch.orders.isPublicationCurrent(watch.publication, watch.pending.attempt.selection)
                    && watch.projectionCurrent.getAsBoolean()
                    && watch.orders.isPublicationCurrent(watch.publication, watch.pending.attempt.selection);
        } catch (RuntimeException failure) {
            // A broken projection cannot grant permission to move inventory.
        }
        if (!current) {
            watch.abandoned = true;
            watch.orders.abandonPublication(watch.publication);
        }
    }

    private void maintainReviews(int remaining) {
        while (remaining-- > 0) {
            var entry = reviewWatches.firstEntry();
            var id = entry.getKey();
            var watch = entry.getValue();
            // Keep the watch registered while probing: explicit withdrawal must mark this same watch.
            refreshReviewWatch(watch);
            reviewWatches.remove(id);
            if (watch.abandoned && discardCompletedReview(watch.pending)) {
                reviews.remove(id).release();
            } else {
                reviewWatches.put(id, watch);
            }
        }
    }

    private static void refreshReviewWatch(ReviewWatch watch) {
        if (watch.abandoned) {
            return;
        }
        try {
            if (!watch.projectionCurrent.getAsBoolean()) {
                watch.abandoned = true;
            }
        } catch (RuntimeException failure) {
            watch.abandoned = true;
        }
    }

    private static boolean discardCompletedReview(PendingReview pending) {
        try {
            return pending.flight.poll().toOptional().isPresent();
        } catch (RuntimeException failure) {
            return true;
        }
    }

    /** Poll does not consume, block, or authorize a native effect. */
    public Status poll(Attempt attempt) {
        checkOwner();
        var pending = find(attempt);
        if (pending == null) return Status.STALE;
        var watch = watches.get(attempt.selection.order().id());
        return watch != null && watch.abandoned ? Status.STALE : observe(pending);
    }

    private Status observe(Pending pending) {
        if (pending.result == Status.WAITING) {
            try {
                pending.result = pending.flight.poll().toOptional().orElse(Status.WAITING);
            } catch (RuntimeException failure) {
                pending.result = Status.FAILED;
            }
        }
        return pending.result;
    }

    /** Consume a completed attempt exactly once, bound to its independent selection. */
    public Status take(Attempt attempt, CitizenTransportJournal.Selection expected) {
        checkOwner();
        if (!requireNonNull(attempt).selection.equals(expected)) return Status.STALE;
        var pending = find(attempt);
        if (pending == null) {
            return Status.STALE;
        }
        var watch = watches.get(expected.order().id());
        if (watch != null) {
            refreshWriteWatch(watch);
            if (watch.abandoned) {
                // The maintenance lane drains the actual I/O before releasing its reservations.
                return Status.STALE;
            }
        }
        var status = observe(pending);
        if (status == Status.SEALED || status == Status.FAILED) {
            watches.remove(expected.order().id());
            active.remove(expected.order().id()).release();
        }
        return status;
    }

    /** Read only an independently selected intent. No scan or discovery grants authority. */
    public Optional<Review> review(CitizenTransportJournal.Selection selection) {
        checkOwner();
        if (worldRoot == null) return Optional.empty();
        return review(intentPath(worldRoot, selection), selection);
    }

    Optional<Review> review(Path path, CitizenTransportJournal.Selection selection) {
        checkOwner();
        requireNonNull(path);
        requireNonNull(selection);
        var order = selection.order();
        if (closed || active.containsKey(order.id()) || reviews.containsKey(order.id())) return Optional.empty();
        var lease = quota.acquire(new ScopedWorkQuota.Scope(order.kingdom(), order.settlement())).orElse(null);
        if (lease == null) return Optional.empty();
        if (!lease.bindResident(selection.worker())) {
            lease.close();
            return Optional.empty();
        }
        // The size is not trusted until the bounded journal reader validates it.
        var reservation = memory.reserve(8L * CitizenTransportJournal.MAX_EVIDENCE_BYTES + 32_768)
                .ok().toOptional().orElse(null);
        if (reservation == null) {
            lease.close();
            return Optional.empty();
        }
        var review = new Review(selection);
        var pending = new PendingReview(review, executor, lease, reservation);
        try {
            var target = path.toAbsolutePath();
            pending.flight.submitRequired(() -> {
                try {
                    return new ReviewResult(ReviewStatus.LOADED, CitizenTransportJournal.loadForReview(target, selection));
                } catch (IOException | RuntimeException error) {
                    return new ReviewResult(ReviewStatus.FAILED, new byte[0]);
                }
            });
            reviews.put(order.id(), pending);
            return Optional.of(review);
        } catch (RuntimeException | Error failure) {
            pending.release();
            throw failure;
        }
    }

    /** Bind a review to an independently selected, current quarantined ticket and projection. */
    public boolean monitorReview(Review review, CitizenTransportJournal.Selection selected,
            CitizenTransportOrders orders, CitizenTransportOrders.Ticket ticket, BooleanSupplier projectionCurrent) {
        checkOwner();
        requireNonNull(review);
        requireNonNull(orders);
        requireNonNull(projectionCurrent);
        var pending = reviews.get(review.selection.order().id());
        if (pending == null || pending.review != review || !review.selection.equals(selected)
                || ticket == null || !orders.recoverySelection(ticket).filter(selected::equals).isPresent()
                || reviewWatches.containsKey(selected.order().id())) {
            return false;
        }
        reviewWatches.put(selected.order().id(), new ReviewWatch(pending,
                () -> orders.recoverySelection(ticket).filter(selected::equals).isPresent()
                        && projectionCurrent.getAsBoolean()
                        && orders.recoverySelection(ticket).filter(selected::equals).isPresent()));
        return true;
    }

    /** Discard an accepted review without touching its journal or the transport claims. */
    public void abandonReview(Review review) {
        checkOwner();
        requireNonNull(review);
        var id = review.selection.order().id();
        var pending = reviews.get(id);
        if (pending == null || pending.review != review) return;
        var watch = reviewWatches.computeIfAbsent(id, ignored -> new ReviewWatch(pending, () -> false));
        watch.abandoned = true;
    }

    /** Consume exactly once, with the original independent selection. */
    public ReviewResult takeReview(Review review, CitizenTransportJournal.Selection expected) {
        checkOwner();
        requireNonNull(review);
        var pending = reviews.get(review.selection.order().id());
        if (pending == null || pending.review != review || !review.selection.equals(expected))
            return new ReviewResult(ReviewStatus.STALE, new byte[0]);
        var watch = reviewWatches.get(expected.order().id());
        if (watch != null) {
            refreshReviewWatch(watch);
            if (watch.abandoned) {
                return new ReviewResult(ReviewStatus.STALE, new byte[0]);
            }
        }
        try {
            var result = pending.flight.poll().toOptional();
            if (result.isEmpty()) return new ReviewResult(ReviewStatus.WAITING, new byte[0]);
            reviewWatches.remove(expected.order().id());
            reviews.remove(expected.order().id());
            pending.release();
            return result.orElseThrow();
        } catch (RuntimeException failure) {
            reviewWatches.remove(expected.order().id());
            reviews.remove(expected.order().id());
            pending.release();
            return new ReviewResult(ReviewStatus.FAILED, new byte[0]);
        }
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) throw new IllegalStateException("Transport sealing owner mismatch");
    }

    /** Drain accepted writes at shutdown; never delete journal evidence. */
    @Override public void close() {
        checkOwner();
        closed = true;
        for (var watch : watches.values()) {
            watch.orders.abandonPublication(watch.publication);
        }
        watches.clear();
        for (var pending : active.values()) {
            try {
                if (pending.flight.isOccupied()) pending.flight.await();
            } catch (RuntimeException failure) {
                // A failed worker cannot grant publication permission.
            } finally {
                pending.release();
            }
        }
        active.clear();
        for (var pending : reviews.values()) {
            try {
                if (pending.flight.isOccupied()) pending.flight.await();
            } catch (RuntimeException failure) {
                // A failed observation is not a recovery decision.
            } finally {
                pending.release();
            }
        }
        reviews.clear();
        reviewWatches.clear();
    }
}
