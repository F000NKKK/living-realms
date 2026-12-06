package io.github.f000nkkk.livingrealms.core.ecs;

/** Outcome of an owner-local attempt to consume a batch of detached results. */
public enum ParallelMergeStatus {
    MERGED,
    INCOMPLETE,
    STALE_REVISION,
    ALREADY_MERGED,
    TARGET_UNAVAILABLE
}
