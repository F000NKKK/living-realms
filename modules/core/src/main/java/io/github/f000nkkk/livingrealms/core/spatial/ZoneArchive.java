package io.github.f000nkkk.livingrealms.core.spatial;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

/** Immutable authoritative save data; the spatial index is never serialized. */
public record ZoneArchive(Revision revision, List<SpatialZone> zones) {
    public ZoneArchive {
        requireNonNull(revision);
        zones = List.copyOf(zones);
    }
}
