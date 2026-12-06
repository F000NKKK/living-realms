package io.github.f000nkkk.livingrealms.foundation.registry;


import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

public record DuplicateRegistryEntry(NamespacedId id) implements RegistryError {

    public DuplicateRegistryEntry {
        requireNonNull(id);
    }

    @Override
    public ErrorDescriptor descriptor() {
        return RegistryErrors.DUPLICATE_ENTRY;
    }
}
