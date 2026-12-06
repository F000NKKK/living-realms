package io.github.f000nkkk.livingrealms.core.ecs;

/** Admission outcome for a detached result; acceptance does not apply changes to ECS. */
public enum ParallelResultAdmission {
    ACCEPTED,
    UNKNOWN_TASK,
    STALE_REVISION,
    DUPLICATE,
    FOREIGN_PUBLISHER,
    RESULT_UNAVAILABLE
}
