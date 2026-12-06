package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

/** Immutable read request; handlers must not mutate domain state. */
public interface Query<R, E extends StructuredError> {
}
