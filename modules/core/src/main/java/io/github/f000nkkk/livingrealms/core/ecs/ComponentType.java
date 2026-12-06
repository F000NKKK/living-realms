package io.github.f000nkkk.livingrealms.core.ecs;

import static java.util.Objects.requireNonNull;

/** Catalog-local ordinal and immutable schema; never persist the ordinal. */
public record ComponentType(int ordinal, ComponentSchema schema) {

    public ComponentType {
        if (ordinal < 0) {
            throw new IllegalArgumentException("Negative component ordinal");
        }
        requireNonNull(schema);
    }
}
