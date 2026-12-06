package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.UUID;

import static java.util.Objects.requireNonNull;

/** Process-local registry-qualified entity reference; not a persistent citizen identity. */
public record EntityRef(UUID registryId, long handle) {

    public EntityRef {
        requireNonNull(registryId);
        if ((int) handle < 0 || (int) (handle >>> Integer.SIZE) < 0) {
            throw new IllegalArgumentException("Invalid packed entity handle");
        }
    }
}
