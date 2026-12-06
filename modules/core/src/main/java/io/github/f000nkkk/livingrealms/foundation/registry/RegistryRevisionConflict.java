package io.github.f000nkkk.livingrealms.foundation.registry;

import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

public record RegistryRevisionConflict(Revision expected, Revision actual) implements RegistryError {

    public RegistryRevisionConflict {
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(actual, "actual");
    }

    @Override
    public ErrorDescriptor descriptor() {
        return RegistryErrors.REVISION_CONFLICT;
    }
}
