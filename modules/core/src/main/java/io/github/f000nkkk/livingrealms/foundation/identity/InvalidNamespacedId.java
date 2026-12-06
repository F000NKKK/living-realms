package io.github.f000nkkk.livingrealms.foundation.identity;

import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

public record InvalidNamespacedId(Option<String> input) implements StructuredError {

    public InvalidNamespacedId {
        Objects.requireNonNull(input, "input");
    }

    @Override
    public ErrorDescriptor descriptor() {
        return IdentityErrors.INVALID_NAMESPACED_ID;
    }
}
