package io.github.f000nkkk.livingrealms.foundation.identity;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

public record InvalidRevision(long value) implements StructuredError {

    @Override
    public ErrorDescriptor descriptor() {
        return IdentityErrors.INVALID_REVISION;
    }
}
