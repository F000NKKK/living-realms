package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new WrongThreadException();
        }
    }
}
