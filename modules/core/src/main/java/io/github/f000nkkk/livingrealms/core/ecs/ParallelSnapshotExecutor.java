package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.concurrent.Future;

import io.github.f000nkkk.livingrealms.foundation.memory.IntSnapshotPublisher;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;

/** Detached snapshot execution bound to one publisher and a dedicated bounded CPU pool. */
public final class ParallelSnapshotExecutor {

    private final IntSnapshotPublisher publisher;
    private final SystemWorkerPool workers;

    public ParallelSnapshotExecutor(IntSnapshotPublisher publisher, SystemWorkerPool workers) {
        this.publisher = requireNonNull(publisher);
        this.workers = requireNonNull(workers);
    }

    /**
     * Acquires the latest available lease only when the worker starts. Missing
     * or mismatched snapshots yield None; kernel failures complete exceptionally.
     * Saturation or shutdown rejects submission. The returned future must not
     * be waited on from the game tick thread. The executor does not own either
     * the publisher or the worker pool.
     */
    public Future<Option<ParallelIntResult>> submit(ParallelIntTask task) {
        return submitTracked(task).future();
    }

    /** Tracks actual exit separately from Future cancellation/completion. */
    public ParallelSnapshotJob submitTracked(ParallelIntTask task) {
        requireNonNull(task);
        var job = new ParallelSnapshotJob(task.key(), task.expectedRevision(), publisher,
                () -> publisher.tryBorrow().andThen(task::evaluate));
        workers.execute(job::run);
        return job;
    }
}
