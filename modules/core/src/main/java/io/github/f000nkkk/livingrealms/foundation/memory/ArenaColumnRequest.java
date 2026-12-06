package io.github.f000nkkk.livingrealms.foundation.memory;

import static java.util.Objects.requireNonNull;

/** Cold-path layout request; length is validated during planning. */
public record ArenaColumnRequest(ArenaColumnType type, int length) {

    public ArenaColumnRequest {
        requireNonNull(type);
    }
}
