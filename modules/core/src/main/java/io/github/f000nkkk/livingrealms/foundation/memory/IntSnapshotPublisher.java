package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.function.BiFunction;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Single-owner publication with bounded retirement and concurrent read admission. */
public final class IntSnapshotPublisher {

    private final Thread owner = Thread.currentThread();
    private final MemoryBudget budget;
    private final MemoryBackend backend;
    private final SharedIntSnapshot[] retired;
    private final Object monitor = new Object();
    private SharedIntSnapshot current;
    private Revision revision;
    private int retiredCount;
    private boolean closed;

    public IntSnapshotPublisher(MemoryBudget budget, MemoryBackend backend, int retirementCapacity) {
        this.budget = requireNonNull(budget);
        this.backend = requireNonNull(backend);
        if (retirementCapacity <= 0) {
            throw new IllegalArgumentException("Retirement capacity must be positive");
        }
        retired = new SharedIntSnapshot[retirementCapacity];
    }

    /**
     * Copies outside the publication monitor. Only the owner may publish or retire,
     * so other threads cannot change admission state between preflight and commit.
     */
    public Result<SnapshotPublishStatus, MemoryError> publish(Revision next, IntColumn source) {
        checkOwner();
        requireNonNull(next);
        requireNonNull(source);
        if (closed) {
            return ok(SnapshotPublishStatus.CLOSED);
        }
        if (revision != null && next.compareTo(revision) <= 0) {
            return ok(SnapshotPublishStatus.STALE_REVISION);
        }
        if (current != null && retiredCount == retired.length) {
            return ok(SnapshotPublishStatus.RETIREMENT_FULL);
        }
        Result<SnapshotPublishStatus, MemoryError> outcome = ok(SnapshotPublishStatus.PUBLISHED);
        return SharedIntSnapshot.copyOf(budget, backend, source).andThen(snapshot -> {
            synchronized (monitor) {
                if (current != null) {
                    current.retire();
                    retired[retiredCount++] = current;
                }
                current = snapshot;
                revision = next;
            }
            return outcome;
        });
    }

    /** Captures the revision and its lease under the same publication monitor. */
    public Option<VersionedIntLease> tryBorrow() {
        return tryBorrow(VersionedIntLease::new);
    }

    Option<VersionedIntLease> tryBorrow(BiFunction<Revision, SharedIntLease, VersionedIntLease> factory) {
        synchronized (monitor) {
            if (closed || current == null) {
                return none();
            }
            return current.tryBorrow().andThen(lease -> {
                try {
                    return some(factory.apply(revision, lease));
                } catch (RuntimeException | Error failure) {
                    lease.close();
                    throw failure;
                }
            });
        }
    }

    public Option<Revision> currentRevision() {
        synchronized (monitor) {
            return closed || current == null ? none() : some(revision);
        }
    }

    public int retiredCount() {
        checkOwner();
        return retiredCount;
    }

    /** Closes reader admission immediately. Current snapshot remains tracked separately. */
    public void retire() {
        checkOwner();
        synchronized (monitor) {
            closed = true;
            if (current != null) {
                current.retire();
            }
        }
    }

    /** Bounded scan, not FIFO blocking: any quiescent retired version can be reclaimed. */
    public int reclaimReady() {
        checkOwner();
        int reclaimed = 0;
        int index = 0;
        while (index < retiredCount) {
            if (retired[index].tryReclaim()) {
                retired[index] = retired[--retiredCount];
                retired[retiredCount] = null;
                reclaimed++;
            } else {
                index++;
            }
        }
        if (closed && current != null && current.tryReclaim()) {
            current = null;
            reclaimed++;
        }
        return reclaimed;
    }

    public boolean isDrained() {
        checkOwner();
        return closed && current == null && retiredCount == 0;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new WrongThreadException();
        }
    }
}
