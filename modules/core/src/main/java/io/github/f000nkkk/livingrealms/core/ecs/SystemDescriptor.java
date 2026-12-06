package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.Set;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/**
 * Cold immutable system metadata. Dependencies denote systems that must execute
 * before this one; graph-wide existence and cycle checks belong to the planner.
 */
public record SystemDescriptor(NamespacedId id, SystemAccess access, Set<NamespacedId> after) {

    public SystemDescriptor {
        requireNonNull(id);
        requireNonNull(access);
        after = Set.copyOf(after);
        if (after.contains(id)) {
            throw new IllegalArgumentException("System cannot depend on itself");
        }
    }
}
