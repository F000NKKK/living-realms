package io.github.f000nkkk.livingrealms.foundation.async;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.function.Function;

import io.github.f000nkkk.livingrealms.foundation.types.Err;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

/** Non-blocking composition over a caller-owned stage. Executors are supplied explicitly. */
public final class AsyncResult<T, E> {

    private final CompletionStage<Result<T, E>> stage;

    private AsyncResult(CompletionStage<Result<T, E>> stage) {
        this.stage = Objects.requireNonNull(stage, "stage")
                .thenApply(value -> Objects.requireNonNull(value, "value"));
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
        Objects.requireNonNull(mapper, "mapper");
        Objects.requireNonNull(executor, "executor");
        return from(stage.thenApplyAsync(value -> value.map(mapper), executor));
    }

    public <U> AsyncResult<U, E> andThenAsync(
            Function<? super T, ? extends CompletionStage<Result<U, E>>> mapper,
            Executor executor) {
        Objects.requireNonNull(mapper, "mapper");
        Objects.requireNonNull(executor, "executor");
        return from(stage.thenComposeAsync(value -> value.match(
                item -> Objects.requireNonNull(mapper.apply(item), "continuation"),
                error -> CompletableFuture.completedFuture(new Err<U, E>(error))), executor));
    }

    public <F> AsyncResult<T, F> mapErrAsync(
            Function<? super E, ? extends F> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper");
        Objects.requireNonNull(executor, "executor");
        return from(stage.thenApplyAsync(value -> value.mapErr(mapper), executor));
    }

    public <U> CompletionStage<U> matchAsync(
            Function<? super T, ? extends U> onOk,
            Function<? super E, ? extends U> onErr, Executor executor) {
        Objects.requireNonNull(onOk, "onOk");
        Objects.requireNonNull(onErr, "onErr");
        Objects.requireNonNull(executor, "executor");
        return stage.thenApplyAsync(value -> value.match(onOk, onErr), executor);
    }
}
