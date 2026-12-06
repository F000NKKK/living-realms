package io.github.f000nkkk.livingrealms.foundation.persistence.repository;

import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

/** Small composable read port; domain repositories define their own selection contracts. */
@FunctionalInterface
public interface RepositoryReader<ID, T, E extends StructuredError> {

    Result<Option<VersionedEntity<ID, T>>, E> find(ID id);
}
