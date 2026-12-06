package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

public record InvalidPageLimit(int requested, int maximum) implements StructuredError {

    @Override
    public ErrorDescriptor descriptor() {
        return QueryErrors.INVALID_LIMIT;
    }
}
