package io.github.f000nkkk.livingrealms.foundation.registry;


import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

public record RegistryRevisionExhausted(Revision revision) implements RegistryError {

    public RegistryRevisionExhausted {
        requireNonNull(revision);
    }

    @Override
    public ErrorDescriptor descriptor() {
        return RegistryErrors.REVISION_EXHAUSTED;
    }
}
