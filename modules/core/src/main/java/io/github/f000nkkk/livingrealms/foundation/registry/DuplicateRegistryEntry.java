package io.github.f000nkkk.livingrealms.foundation.registry;

import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

public record DuplicateRegistryEntry(NamespacedId id) implements RegistryError {

    public DuplicateRegistryEntry {
        Objects.requireNonNull(id, "id");
    }

    @Override
    public ErrorDescriptor descriptor() {
        return RegistryErrors.DUPLICATE_ENTRY;
    }
}
