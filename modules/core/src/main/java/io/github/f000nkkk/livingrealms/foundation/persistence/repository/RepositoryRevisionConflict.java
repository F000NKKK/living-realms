package io.github.f000nkkk.livingrealms.foundation.persistence.repository;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

public record RepositoryRevisionConflict<ID>(ID id, Revision expected, Revision actual) implements RepositoryError<ID> {

    public RepositoryRevisionConflict {
        requireNonNull(id);
        requireNonNull(expected);
        requireNonNull(actual);
    }

    @Override
    public ErrorDescriptor descriptor() {
        return RepositoryErrors.REVISION_CONFLICT;
    }
}
