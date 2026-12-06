package io.github.f000nkkk.livingrealms.core.spatial;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Dimension-scoped cuboid and semantic type. */
public record ZoneDefinition(NamespacedId dimension, NamespacedId type, Cuboid bounds) {
    public ZoneDefinition {
        requireNonNull(dimension);
        requireNonNull(type);
        requireNonNull(bounds);
    }
}
