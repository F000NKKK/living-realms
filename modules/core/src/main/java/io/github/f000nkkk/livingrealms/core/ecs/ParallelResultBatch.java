package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.concurrent.Future;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.IntSnapshotPublisher;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;

/** Owner-confined bounded result admission for a single tick and publisher revision. */
public final class ParallelResultBatch {

    private final Thread owner = Thread.currentThread();
    private final IntSnapshotPublisher publisher;
    private final Revision revision;
    private final Set<ParallelTaskKey> expected;
    private final Map<ParallelTaskKey, ParallelIntResult> accepted = new HashMap<>();
    private boolean merged;

    public ParallelResultBatch(IntSnapshotPublisher publisher, Revision revision,
            long tick, List<ParallelTaskKey> keys) {
        this.publisher = requireNonNull(publisher);
        this.revision = requireNonNull(revision);
        if (tick < 0) {
            throw new IllegalArgumentException("Negative batch tick");
        }
        var unique = new HashSet<ParallelTaskKey>();
        for (var key : List.copyOf(keys)) {
            if (key.tick() != tick) {
                throw new IllegalArgumentException("Foreign task tick");
            }
            if (!unique.add(key)) {
                throw new IllegalArgumentException("Duplicate expected task key");
            }
        }
        expected = Set.copyOf(unique);
    }

    /** Checks publication freshness again, including retirement or absent publication. */
    public boolean isCurrent() {
        checkOwner();
        return publisher.currentRevision().isSomeAnd(revision::equals);
    }

    /**
     * Accepts only expected, fresh, previously unseen keys. The caller must route
     * results from the designated publisher; equal revisions are not global identities.
     */
    public ParallelResultAdmission admit(ParallelIntResult result) {
        checkOwner();
        requireNonNull(result);
        var key = result.key();
        if (!expected.contains(key)) {
            return ParallelResultAdmission.UNKNOWN_TASK;
        }
        if (!revision.equals(result.revision()) || !isCurrent()) {
            return ParallelResultAdmission.STALE_REVISION;
        }
        if (accepted.putIfAbsent(key, result) != null) {
            return ParallelResultAdmission.DUPLICATE;
        }
        return ParallelResultAdmission.ACCEPTED;
    }

    /**
     * Nonblocking admission from an actual submitted job. Publisher identity is
     * checked before reading the completed result; equal keys and revisions in
     * another partition or a reopened publisher cannot authorize admission.
     * Pending, cancelled, failed and empty-result jobs are not admitted.
     */
    public ParallelResultAdmission admitJob(ParallelSnapshotJob job) {
        checkOwner();
        requireNonNull(job);
        if (!job.isFrom(publisher)) {
            return ParallelResultAdmission.FOREIGN_PUBLISHER;
        }
        var future = job.future();
        if (future.state() != Future.State.SUCCESS) {
            return ParallelResultAdmission.RESULT_UNAVAILABLE;
        }
        return future.resultNow().match(this::admit, () -> ParallelResultAdmission.RESULT_UNAVAILABLE);
    }

    public int acceptedCount() {
        checkOwner();
        return accepted.size();
    }

    /** Completeness does not imply freshness; check isCurrent before using results. */
    public boolean isComplete() {
        checkOwner();
        return accepted.size() == expected.size();
    }

    /** Diagnostic lookup only, not a commit or freshness guarantee. */
    public Option<ParallelIntResult> result(ParallelTaskKey key) {
        checkOwner();
        return fromNullable(accepted.get(requireNonNull(key)));
    }

    /**
     * Transfers a complete, current batch exactly once to an owner-local merge
     * callback, in ascending task-key order. The callback receives an immutable
     * list and must apply synchronously, without republishing the input midway.
     * A throwing callback consumes the batch: its side effects are not rolled
     * back and the caller must not replay it.
     */
    public ParallelMergeStatus merge(Consumer<List<ParallelIntResult>> apply) {
        return mergeChecked(() -> true, apply);
    }

    ParallelMergeStatus mergeChecked(BooleanSupplier targetsCurrent, Consumer<List<ParallelIntResult>> apply) {
        checkOwner();
        requireNonNull(apply);
        if (merged) {
            return ParallelMergeStatus.ALREADY_MERGED;
        }
        if (!isCurrent()) {
            return ParallelMergeStatus.STALE_REVISION;
        }
        if (!isComplete()) {
            return ParallelMergeStatus.INCOMPLETE;
        }
        if (!targetsCurrent.getAsBoolean()) {
            return ParallelMergeStatus.TARGET_UNAVAILABLE;
        }
        var ordered = expected.stream().sorted().map(accepted::get).toList();
        merged = true;
        apply.accept(ordered);
        return ParallelMergeStatus.MERGED;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new WrongThreadException();
        }
    }
}
