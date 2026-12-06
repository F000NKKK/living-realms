package io.github.f000nkkk.livingrealms.foundation.registry;

import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

public record RegistryRevisionExhausted(Revision revision) implements RegistryError {

    public RegistryRevisionExhausted {
        Objects.requireNonNull(revision, "revision");
    }

    @Override
    public ErrorDescriptor descriptor() {
        return RegistryErrors.REVISION_EXHAUSTED;
    }
}
