package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import io.github.f000nkkk.livingrealms.foundation.async.AsyncResult;
import io.github.f000nkkk.livingrealms.foundation.errors.StructuredError;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;

/** Direct typed invocation. No global bus, implicit executor or automatic retry. */
public final class Queries {

    private Queries() {
    }

    public static <C extends Query<R, E>, R, E extends StructuredError> Result<R, E> execute(
            QueryHandler<C, R, E> handler, C query, QueryContext context) {
        requireNonNull(handler);
        requireNonNull(query);
        requireNonNull(context);
        return requireNonNull(handler.handle(query, context));
    }

    /** The caller must select an executor appropriate for the pinned read snapshot. */
    public static <C extends Query<R, E>, R, E extends StructuredError> AsyncResult<R, E> submit(
            QueryHandler<C, R, E> handler, C query, QueryContext context, Executor executor) {
        requireNonNull(handler);
        requireNonNull(query);
        requireNonNull(context);
        requireNonNull(executor);
        return AsyncResult.from(CompletableFuture.supplyAsync(() -> execute(handler, query, context), executor));
    }

    /** Initiates the asynchronous handler on the supplied lane, then observes its completion. */
    public static <C extends Query<R, E>, R, E extends StructuredError> AsyncResult<R, E> executeAsync(
            AsyncQueryHandler<C, R, E> handler, C query, QueryContext context, Executor executor) {
        requireNonNull(handler);
        requireNonNull(query);
        requireNonNull(context);
        requireNonNull(executor);
        return AsyncResult.from(CompletableFuture.completedFuture(query)
                .thenComposeAsync(value -> requireNonNull(handler.handle(value, context)), executor));
    }
}
