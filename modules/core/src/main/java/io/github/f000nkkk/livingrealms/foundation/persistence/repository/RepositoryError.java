package io.github.f000nkkk.livingrealms.foundation.persistence.repository;

import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;

public sealed interface RepositoryError<ID> extends StructuredError
        permits DuplicateEntity, EntityNotFound, RepositoryRevisionConflict, RepositoryRevisionExhausted {
}
