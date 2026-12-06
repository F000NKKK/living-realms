package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

/** Handler owns validation, authorization and read-only projection semantics. */
@FunctionalInterface
public interface QueryHandler<C extends Query<R, E>, R, E extends StructuredError> {

    Result<R, E> handle(C query, QueryContext context);
}
