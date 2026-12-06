package io.github.f000nkkk.livingrealms.foundation.persistence.repository;

import java.util.Map;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;

/** Immutable membership for pinned readers; values are immutable by caller contract. */
public final class RepositorySnapshot<ID, T> {

    private final Revision revision;
    private final Map<ID, VersionedEntity<ID, T>> entities;

    RepositorySnapshot(Revision revision, Map<ID, VersionedEntity<ID, T>> entities) {
        this.revision = requireNonNull(revision);
        this.entities = Map.copyOf(entities);
    }

    public Revision revision() {
        return revision;
    }

    public Option<VersionedEntity<ID, T>> find(ID id) {
        return fromNullable(entities.get(requireNonNull(id)));
    }

    public int size() {
        return entities.size();
    }

    Map<ID, VersionedEntity<ID, T>> entities() {
        return entities;
    }
}
