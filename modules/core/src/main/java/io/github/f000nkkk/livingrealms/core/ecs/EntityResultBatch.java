package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.IntSnapshotPublisher;

import static java.util.Objects.requireNonNull;

/** Owner-local result batch with immutable task-to-entity bindings. */
public final class EntityResultBatch {

    public record EntityResult(EntityRef entity, ParallelIntResult result) {
        public EntityResult {
            requireNonNull(entity);
            requireNonNull(result);
        }
    }

    private final EcsStorage storage;
    private final Map<ParallelTaskKey, EntityRef> targets;
    private final ParallelResultBatch batch;

    EntityResultBatch(EcsStorage storage, IntSnapshotPublisher publisher, Revision revision,
            long tick, Map<ParallelTaskKey, EntityRef> targets) {
        this.storage = storage;
        this.targets = Map.copyOf(targets);
        batch = new ParallelResultBatch(publisher, revision, tick, List.copyOf(this.targets.keySet()));
        if (!targetsLive()) {
            throw new IllegalArgumentException("Entity target is not live in this store");
        }
    }

    boolean isCurrent() {
        return batch.isCurrent();
    }

    /** Only publisher-qualified jobs can enter an entity-bound batch. */
    public ParallelResultAdmission admitJob(ParallelSnapshotJob job) {
        return batch.admitJob(job);
    }

    /**
     * Validates every target immediately before one-shot merge. No callback is
     * invoked if any target is stale. The callback must apply synchronously
     * and must not destroy, migrate or invalidate any target during application.
     * As with scalar merge, callback failure consumes the batch without rollback.
     */
    public ParallelMergeStatus merge(Consumer<List<EntityResult>> apply) {
        requireNonNull(apply);
        return batch.mergeChecked(this::targetsLive, results -> apply.accept(results.stream()
                .map(result -> new EntityResult(targets.get(result.key()), result)).toList()));
    }

    private boolean targetsLive() {
        storage.checkCommandFlush();
        for (var target : targets.values()) {
            if (!storage.isLive(target)) {
                return false;
            }
        }
        return true;
    }
}
