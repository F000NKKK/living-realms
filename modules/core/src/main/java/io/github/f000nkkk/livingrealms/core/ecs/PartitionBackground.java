package io.github.f000nkkk.livingrealms.core.ecs;

import io.github.f000nkkk.livingrealms.foundation.memory.IntSnapshotPublisher;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;

/** One store's detached snapshot work. The worker pool is shared and caller-owned. */
public final class PartitionBackground {

    private final IntSnapshotPublisher publisher;
    private final ParallelJobTracker jobs;

    PartitionBackground(MemoryBudget budget, MemoryBackend backend, int retirementCapacity,
            SystemWorkerPool workers, int jobCapacity, ParallelJobBudget jobBudget) {
        publisher = new IntSnapshotPublisher(budget, backend, retirementCapacity);
        jobs = new ParallelJobTracker(new ParallelSnapshotExecutor(publisher, workers), jobCapacity, jobBudget);
    }

    public IntSnapshotPublisher publisher() {
        return publisher;
    }

    public ParallelJobTracker jobs() {
        return jobs;
    }

    void stop() {
        publisher.retire();
        jobs.stop();
    }

    boolean pollDrained() {
        jobs.reapQuiescent();
        publisher.reclaimReady();
        return isDrained();
    }

    boolean isDrained() {
        return jobs.isDrained() && publisher.isDrained();
    }
}
