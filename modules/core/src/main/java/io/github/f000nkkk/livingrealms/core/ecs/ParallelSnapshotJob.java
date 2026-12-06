package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.concurrent.Callable;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.IntSnapshotPublisher;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

/** A submitted job; cancellation is not evidence that borrowed memory has been released. */
public final class ParallelSnapshotJob {

    private final ParallelTaskKey key;
    private final Revision revision;
    private final IntSnapshotPublisher publisher;
    private final FutureTask<Option<ParallelIntResult>> future;
    private volatile boolean quiescent;

    ParallelSnapshotJob(ParallelTaskKey key, Revision revision, IntSnapshotPublisher publisher,
            Callable<Option<ParallelIntResult>> body) {
        this.key = key;
        this.revision = revision;
        this.publisher = publisher;
        future = new FutureTask<>(body);
    }

    void run() {
        try {
            future.run();
        } finally {
            quiescent = true;
        }
    }

    boolean isFrom(IntSnapshotPublisher expected) {
        return publisher == expected;
    }

    public ParallelTaskKey key() {
        return key;
    }

    public Revision revision() {
        return revision;
    }

    public Future<Option<ParallelIntResult>> future() {
        return future;
    }

    /** True only after the accepted worker invocation exits, even for cancelled jobs. */
    public boolean isQuiescent() {
        return quiescent;
    }

    public boolean cancel() {
        return future.cancel(true);
    }
}
