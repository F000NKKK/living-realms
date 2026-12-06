package io.github.f000nkkk.livingrealms.foundation.identity;


import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;

public record InvalidNamespacedId(Option<String> input) implements StructuredError {

    public InvalidNamespacedId {
        requireNonNull(input);
    }

    @Override
    public ErrorDescriptor descriptor() {
        return IdentityErrors.INVALID_NAMESPACED_ID;
    }
}
