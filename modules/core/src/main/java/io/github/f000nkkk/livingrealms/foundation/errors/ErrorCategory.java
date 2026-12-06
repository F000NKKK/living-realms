package io.github.f000nkkk.livingrealms.foundation.errors;

/** Classification for handling policy, not wire ordinals. */
public enum ErrorCategory {
    VALIDATION,
    NOT_FOUND,
    CONFLICT,
    PERMISSION,
    CAPACITY,
    UNSUPPORTED,
    TIMEOUT,
    CANCELLED,
    UNAVAILABLE,
    PERSISTENCE,
    INTERNAL
}
