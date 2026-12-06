package io.github.f000nkkk.livingrealms.foundation.async;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static java.util.Objects.requireNonNull;

/** Non-blocking composition over a caller-owned stage. Executors are supplied explicitly. */
public final class AsyncResult<T, E> {

    private final CompletionStage<Result<T, E>> stage;

    private AsyncResult(CompletionStage<Result<T, E>> stage) {
        this.stage = requireNonNull(stage)
                .thenApply(value -> requireNonNull(value));
    }

    public static <T, E> AsyncResult<T, E> from(CompletionStage<Result<T, E>> stage) {
        return new AsyncResult<>(stage);
    }

    /** Returns an observation stage; cancelling it does not cancel the underlying work. */
    public CompletionStage<Result<T, E>> stage() {
        return stage.thenApply(Function.identity());
    }

    public <U> AsyncResult<U, E> mapAsync(
            Function<? super T, ? extends U> mapper, Executor executor) {
        requireNonNull(mapper);
        requireNonNull(executor);
        return from(stage.thenApplyAsync(value -> value.map(mapper), executor));
    }

    public <U> AsyncResult<U, E> andThenAsync(
            Function<? super T, ? extends CompletionStage<Result<U, E>>> mapper,
            Executor executor) {
        requireNonNull(mapper);
        requireNonNull(executor);
        return from(stage.thenComposeAsync(value -> value.match(
                item -> requireNonNull(mapper.apply(item)),
                error -> CompletableFuture.completedFuture(new Err<U, E>(error))), executor));
    }

    public <F> AsyncResult<T, F> mapErrAsync(
            Function<? super E, ? extends F> mapper, Executor executor) {
        requireNonNull(mapper);
        requireNonNull(executor);
        return from(stage.thenApplyAsync(value -> value.mapErr(mapper), executor));
    }

    public <U> CompletionStage<U> matchAsync(
            Function<? super T, ? extends U> onOk,
            Function<? super E, ? extends U> onErr, Executor executor) {
        requireNonNull(onOk);
        requireNonNull(onErr);
        requireNonNull(executor);
        return stage.thenApplyAsync(value -> value.match(onOk, onErr), executor);
    }
}
