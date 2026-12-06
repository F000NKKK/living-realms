package io.github.f000nkkk.livingrealms.core.spatial;

/** Expected mutation rejection, with no partial publication. */
public enum ZoneMutationError {
    DUPLICATE_ID,
    CAPACITY_EXCEEDED,
    NOT_FOUND,
    FORBIDDEN,
    STALE_REVISION,
    UNKNOWN_DIMENSION,
    UNKNOWN_TYPE,
    OUT_OF_BOUNDS,
    VOLUME_EXCEEDED,
    OVERLAP,
    INVALID_REVISION,
    REVISION_EXHAUSTED
}
