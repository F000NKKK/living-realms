package io.github.f000nkkk.livingrealms.foundation.identity;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

public record InvalidRevision(long value) implements StructuredError {

    private static final ErrorDescriptor DESCRIPTOR = new ErrorDescriptor(
            new ErrorCode("livingrealms:identity/invalid_revision"),
            ErrorCategory.VALIDATION, "error.livingrealms.identity.invalid_revision");

    @Override
    public ErrorDescriptor descriptor() {
        return DESCRIPTOR;
    }
}
