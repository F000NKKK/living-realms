package io.github.f000nkkk.livingrealms.foundation.persistence.repository;

import io.github.f000nkkk.livingrealms.foundation.errors.ErrorDescriptor;

import static java.util.Objects.requireNonNull;

public record DuplicateEntity<ID>(ID id) implements RepositoryError<ID> {

    public DuplicateEntity {
        requireNonNull(id);
    }

    @Override
    public ErrorDescriptor descriptor() {
        return RepositoryErrors.DUPLICATE;
    }
}
