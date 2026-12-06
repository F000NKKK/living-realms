package io.github.f000nkkk.livingrealms.core.ecs;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.VersionedIntLease;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** A revision-bound scalar task. Revisions must belong to the batch's designated publisher. */
public record ParallelIntTask(ParallelTaskKey key, Revision expectedRevision, IntSnapshotKernel kernel) {

    public ParallelIntTask {
        requireNonNull(key);
        requireNonNull(expectedRevision);
        requireNonNull(kernel);
    }

    /**
     * Consumes and closes the supplied lease on every exit. A revision mismatch
     * returns None without invoking the kernel. A matching result is still only
     * a proposal: the owner must check freshness again before committing it.
     */
    public Option<ParallelIntResult> evaluate(VersionedIntLease snapshot) {
        requireNonNull(snapshot);
        try {
            if (!expectedRevision.equals(snapshot.revision())) {
                return none();
            }
            var lease = snapshot.lease();
            if (lease.isClosed()) {
                throw new IllegalStateException("Snapshot input is closed");
            }
            long value = kernel.compute(lease.length(), lease::get);
            return some(new ParallelIntResult(key, snapshot.revision(), value));
        } finally {
            snapshot.close();
        }
    }
}
