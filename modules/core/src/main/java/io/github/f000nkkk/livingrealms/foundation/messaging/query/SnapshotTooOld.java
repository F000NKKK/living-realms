package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

public record SnapshotTooOld(Revision minimum, Revision actual) implements StructuredError {

    public SnapshotTooOld {
        requireNonNull(minimum);
        requireNonNull(actual);
    }

    @Override
    public ErrorDescriptor descriptor() {
        return QueryErrors.SNAPSHOT_TOO_OLD;
    }
}
