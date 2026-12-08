package io.github.f000nkkk.livingrealms.core.spatial;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

/** Immutable zone metadata; contentRevision identifies explicit refresh intent, not captured evidence. */
public record SpatialZone(UUID id, UUID owner, ZoneDefinition definition, Revision revision,
        Revision geometryRevision, Revision contentRevision) {
    public SpatialZone {
        requireNonNull(id);
        requireNonNull(owner);
        requireNonNull(definition);
        requireNonNull(revision);
        requireNonNull(geometryRevision);
        requireNonNull(contentRevision);
    }

    /** Shared persisted provenance invariant relative to the authoritative revision watermark. */
    public boolean hasValidRevisions(Revision ceiling) {
        long current = revision.value();
        long geometry = geometryRevision.value();
        long content = contentRevision.value();
        return geometry > 0 && current <= ceiling.value()
                && geometry != content && current == Math.max(geometry, content);
    }
}
