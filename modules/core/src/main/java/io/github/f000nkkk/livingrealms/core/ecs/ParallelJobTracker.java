package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.RejectedExecutionException;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Bounded owner-local registry. No polling operation waits for a worker. */
public final class ParallelJobTracker {

    private final Thread owner = Thread.currentThread();
    private final ParallelSnapshotExecutor executor;
    private final int capacity;
    private final ParallelJobBudget budget;
    private final Map<ParallelTaskKey, ParallelSnapshotJob> active = new HashMap<>();
    private boolean closed;

    public ParallelJobTracker(ParallelSnapshotExecutor executor, int capacity) {
        this(executor, capacity, new ParallelJobBudget(capacity));
    }

    ParallelJobTracker(ParallelSnapshotExecutor executor, int capacity, ParallelJobBudget budget) {
        this.executor = requireNonNull(executor);
        if (capacity <= 0) {
            throw new IllegalArgumentException("Job capacity must be positive");
        }
        this.capacity = capacity;
        this.budget = requireNonNull(budget);
        budget.activeCount();
    }

    public Result<ParallelSnapshotJob, ParallelJobRejection> trySubmit(ParallelIntTask task) {
        checkOwner();
        requireNonNull(task);
        if (closed) {
            return err(ParallelJobRejection.CLOSED);
        }
        if (active.containsKey(task.key())) {
            return err(ParallelJobRejection.DUPLICATE);
        }
        if (active.size() == capacity) {
            return err(ParallelJobRejection.FULL);
        }
        if (!budget.tryAcquire()) {
            return err(ParallelJobRejection.GLOBAL_FULL);
        }
        ParallelSnapshotJob job;
        try {
            job = executor.submitTracked(task);
        } catch (RejectedExecutionException rejected) {
            budget.release(1);
            return err(ParallelJobRejection.WORKER_REJECTED);
        }
        active.put(job.key(), job);
        return ok(job);
    }

    /** Cancels obsolete jobs without releasing their slots before actual exit. */
    public int cancelObsolete(Revision current) {
        checkOwner();
        requireNonNull(current);
        int cancelled = 0;
        for (var job : active.values()) {
            if (!current.equals(job.revision()) && job.cancel()) {
                cancelled++;
            }
        }
        return cancelled;
    }

    /** Stops admission and requests cancellation of all tracked work, without waiting. */
    public void stop() {
        checkOwner();
        closed = true;
        for (var job : active.values()) {
            job.cancel();
        }
    }

    /** Removes only actually exited jobs; callers retain their handles to inspect results. */
    public int reapQuiescent() {
        checkOwner();
        int before = active.size();
        active.values().removeIf(ParallelSnapshotJob::isQuiescent);
        int reaped = before - active.size();
        budget.release(reaped);
        return reaped;
    }

    public int activeCount() {
        checkOwner();
        return active.size();
    }

    public boolean isDrained() {
        checkOwner();
        return closed && active.isEmpty();
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new WrongThreadException();
        }
    }
}
