package io.github.f000nkkk.livingrealms.core.spatial;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Extensible type catalog entry; exclusivity is symmetric within its layer. */
public record ZoneType(NamespacedId layer, boolean exclusive) {
    public ZoneType {
        requireNonNull(layer);
    }
}
