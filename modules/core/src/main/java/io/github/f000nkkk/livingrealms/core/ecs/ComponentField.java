package io.github.f000nkkk.livingrealms.core.ecs;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;

import static java.util.Objects.requireNonNull;

/** Stable field identity and its primitive storage representation. */
public record ComponentField(NamespacedId id, ArenaColumnType type) {

    public ComponentField {
        requireNonNull(id);
        requireNonNull(type);
    }
}
