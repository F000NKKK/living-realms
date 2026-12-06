package io.github.f000nkkk.livingrealms.foundation.persistence.repository;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

/** Value must be immutable and its identity stable. */
public record VersionedEntity<ID, T>(ID id, T value, Revision revision) {

    public VersionedEntity {
        requireNonNull(id);
        requireNonNull(value);
        requireNonNull(revision);
    }
}
