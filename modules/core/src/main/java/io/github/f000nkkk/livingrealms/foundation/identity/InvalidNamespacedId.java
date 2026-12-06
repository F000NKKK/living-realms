package io.github.f000nkkk.livingrealms.foundation.identity;

import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCategory;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorCode;
import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

public record InvalidNamespacedId(Option<String> input) implements StructuredError {

    private static final ErrorDescriptor DESCRIPTOR = new ErrorDescriptor(
            new ErrorCode("livingrealms:identity/invalid_id"),
            ErrorCategory.VALIDATION, "error.livingrealms.identity.invalid_id");

    public InvalidNamespacedId {
        Objects.requireNonNull(input, "input");
    }

    @Override
    public ErrorDescriptor descriptor() {
        return DESCRIPTOR;
    }
}
