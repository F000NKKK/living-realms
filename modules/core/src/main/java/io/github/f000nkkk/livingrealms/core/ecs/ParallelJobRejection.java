package io.github.f000nkkk.livingrealms.core.ecs;

/** Expected owner-side task admission failures. */
public enum ParallelJobRejection {
    CLOSED,
    DUPLICATE,
    FULL,
    GLOBAL_FULL,
    PARTITION_UNAVAILABLE,
    WORKER_REJECTED
}
