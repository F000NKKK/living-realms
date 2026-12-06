package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

/** Identifies one scoped, filtered read snapshot. Filter ID is server-issued, not client trusted. */
public record CursorBinding(NamespacedId queryType, NamespacedId scope, UUID actorId,
                            UUID filterId, Revision revision) {

    public CursorBinding {
        requireNonNull(queryType);
        requireNonNull(scope);
        requireNonNull(actorId);
        requireNonNull(filterId);
        requireNonNull(revision);
    }
}
