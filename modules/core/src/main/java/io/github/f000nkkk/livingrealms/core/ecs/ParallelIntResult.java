package io.github.f000nkkk.livingrealms.core.ecs;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

/** Immutable scalar proposal, independent of the lifetime of the input snapshot. */
public record ParallelIntResult(ParallelTaskKey key, Revision revision, long value) {

    public ParallelIntResult {
        requireNonNull(key);
        requireNonNull(revision);
    }
}
