package io.github.f000nkkk.livingrealms.foundation.identity;

import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

public record RevisionExhausted(Revision revision) implements StructuredError {

    private static final ErrorDescriptor DESCRIPTOR = new ErrorDescriptor(
            new ErrorCode("livingrealms:identity/revision_exhausted"),
            ErrorCategory.CAPACITY, "error.livingrealms.identity.revision_exhausted");

    public RevisionExhausted {
        Objects.requireNonNull(revision, "revision");
    }

    @Override
    public ErrorDescriptor descriptor() {
        return DESCRIPTOR;
    }
}
