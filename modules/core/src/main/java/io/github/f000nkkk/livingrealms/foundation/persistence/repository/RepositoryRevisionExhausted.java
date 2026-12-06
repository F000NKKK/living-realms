package io.github.f000nkkk.livingrealms.foundation.persistence.repository;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;

import static java.util.Objects.requireNonNull;

public record RepositoryRevisionExhausted<ID>(Revision revision) implements RepositoryError<ID> {

    public RepositoryRevisionExhausted {
        requireNonNull(revision);
    }

    @Override
    public ErrorDescriptor descriptor() {
        return RepositoryErrors.REVISION_EXHAUSTED;
    }
}
