package io.github.f000nkkk.livingrealms.foundation.registry;

import java.util.Objects;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

/** Values must be immutable or owned by the snapshot consumer. */
public record RegistryEntry<T>(NamespacedId id, T value) {

    public RegistryEntry {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(value, "value");
    }
}
