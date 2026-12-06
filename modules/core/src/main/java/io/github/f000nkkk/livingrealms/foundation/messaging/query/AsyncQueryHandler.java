package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import java.util.concurrent.CompletionStage;

import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

/** Nonblocking handler contract; expected failures complete normally as Err. */
@FunctionalInterface
public interface AsyncQueryHandler<C extends Query<R, E>, R, E extends StructuredError> {

    CompletionStage<Result<R, E>> handle(C query, QueryContext context);
}
