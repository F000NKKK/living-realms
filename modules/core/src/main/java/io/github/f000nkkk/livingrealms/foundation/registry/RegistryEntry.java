package io.github.f000nkkk.livingrealms.foundation.registry;


import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Values must be immutable or owned by the snapshot consumer. */
public record RegistryEntry<T>(NamespacedId id, T value) {

    public RegistryEntry {
        requireNonNull(id);
        requireNonNull(value);
    }
}
