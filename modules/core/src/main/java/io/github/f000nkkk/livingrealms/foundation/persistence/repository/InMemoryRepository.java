package io.github.f000nkkk.livingrealms.foundation.persistence.repository;

import java.util.HashMap;
import java.util.Map;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Reference store for small domains and tests, not the high-volume ECS storage implementation. */
public final class InMemoryRepository<ID, T> implements RepositoryReader<ID, T, RepositoryError<ID>> {

    private volatile RepositorySnapshot<ID, T> current;

    public InMemoryRepository() {
        this(new RepositorySnapshot<>(Revision.INITIAL, Map.of()));
    }

    InMemoryRepository(RepositorySnapshot<ID, T> initial) {
        current = requireNonNull(initial);
    }

    public RepositorySnapshot<ID, T> snapshot() {
        return current;
    }

    @Override
    public Result<Option<VersionedEntity<ID, T>>, RepositoryError<ID>> find(ID id) {
        return ok(current.find(id));
    }

    public synchronized Result<VersionedEntity<ID, T>, RepositoryError<ID>> create(ID id, T value) {
        requireNonNull(id);
        requireNonNull(value);
        if (current.find(id).isSome()) {
            return err(new DuplicateEntity<>(id));
        }
        return nextRevision().map(revision -> store(id, value, revision));
    }

    public synchronized Result<VersionedEntity<ID, T>, RepositoryError<ID>> replace(
            ID id, Revision expected, T value) {
        requireNonNull(value);
        return checkRevision(id, expected)
                .andThen(entity -> nextRevision().map(revision -> store(id, value, revision)));
    }

    public synchronized Result<Revision, RepositoryError<ID>> delete(ID id, Revision expected) {
        return checkRevision(id, expected).andThen(entity -> nextRevision().map(revision -> {
            var updated = new HashMap<>(current.entities());
            updated.remove(id);
            current = new RepositorySnapshot<>(revision, updated);
            return revision;
        }));
    }

    private Result<VersionedEntity<ID, T>, RepositoryError<ID>> checkRevision(ID id, Revision expected) {
        requireNonNull(expected);
        return current.find(id).match(
                entity -> entity.revision().equals(expected)
                        ? ok(entity) : err(new RepositoryRevisionConflict<>(id, expected, entity.revision())),
                () -> err(new EntityNotFound<>(id)));
    }

    private Result<Revision, RepositoryError<ID>> nextRevision() {
        return current.revision().next().mapErr(error -> new RepositoryRevisionExhausted<>(error.revision()));
    }

    private VersionedEntity<ID, T> store(ID id, T value, Revision revision) {
        var entity = new VersionedEntity<>(id, value, revision);
        var updated = new HashMap<>(current.entities());
        updated.put(id, entity);
        current = new RepositorySnapshot<>(revision, updated);
        return entity;
    }
}
