package io.github.f000nkkk.livingrealms.foundation.registry;


import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

public record RegistryRevisionConflict(Revision expected, Revision actual) implements RegistryError {

    public RegistryRevisionConflict {
        requireNonNull(expected);
        requireNonNull(actual);
    }

    @Override
    public ErrorDescriptor descriptor() {
        return RegistryErrors.REVISION_CONFLICT;
    }
}
