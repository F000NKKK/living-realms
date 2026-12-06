package io.github.f000nkkk.livingrealms.foundation.identity;


import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

import static java.util.Objects.requireNonNull;

public record RevisionExhausted(Revision revision) implements StructuredError {

    public RevisionExhausted {
        requireNonNull(revision);
    }

    @Override
    public ErrorDescriptor descriptor() {
        return IdentityErrors.REVISION_EXHAUSTED;
    }
}
