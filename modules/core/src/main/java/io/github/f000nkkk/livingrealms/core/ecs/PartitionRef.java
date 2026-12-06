package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;

import static java.util.Objects.requireNonNull;

/** Process-local partition identity, not a persistent world or citizen identifier. */
public record PartitionRef(UUID registryId, long handle, NamespacedId name) {

    public PartitionRef {
        requireNonNull(registryId);
        requireNonNull(name);
        if ((int) handle < 0 || (int) (handle >>> Integer.SIZE) < 0) {
            throw new IllegalArgumentException("Invalid packed partition handle");
        }
    }
}
