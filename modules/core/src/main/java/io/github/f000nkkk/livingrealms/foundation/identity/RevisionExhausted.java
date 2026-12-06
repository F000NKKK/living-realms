package io.github.f000nkkk.livingrealms.foundation.identity;

import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

public record RevisionExhausted(Revision revision) implements StructuredError {

    public RevisionExhausted {
        Objects.requireNonNull(revision, "revision");
    }

    @Override
    public ErrorDescriptor descriptor() {
        return IdentityErrors.REVISION_EXHAUSTED;
    }
}
