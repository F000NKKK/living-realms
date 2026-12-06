package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

public record CursorMismatch() implements StructuredError {

    @Override
    public ErrorDescriptor descriptor() {
        return QueryErrors.CURSOR_MISMATCH;
    }
}
