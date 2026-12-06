package io.github.f000nkkk.livingrealms.foundation.async;

import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.foundation.types.None;
import io.github.f000nkkk.livingrealms.foundation.types.Option;


/** Non-blocking composition over a caller-owned stage. Executors are supplied explicitly. */
public final class AsyncOption<T> {

    private final CompletionStage<Option<T>> stage;

    private AsyncOption(CompletionStage<Option<T>> stage) {
        this.stage = Objects.requireNonNull(stage, "stage")
                .thenApply(value -> Objects.requireNonNull(value, "value"));
    }

    public static <T> AsyncOption<T> from(CompletionStage<Option<T>> stage) {
        return new AsyncOption<>(stage);
    }

    /** Returns an observation stage; cancelling it does not cancel the underlying work. */
    public CompletionStage<Option<T>> stage() {
        return stage.thenApply(Function.identity());
    }

    public <U> AsyncOption<U> mapAsync(
            Function<? super T, ? extends U> mapper, Executor executor) {
        Objects.requireNonNull(mapper, "mapper");
        Objects.requireNonNull(executor, "executor");
        return from(stage.thenApplyAsync(value -> value.map(mapper), executor));
    }

    public <U> AsyncOption<U> andThenAsync(
            Function<? super T, ? extends CompletionStage<Option<U>>> mapper,
            Executor executor) {
        Objects.requireNonNull(mapper, "mapper");
        Objects.requireNonNull(executor, "executor");
        return from(stage.thenComposeAsync(value -> value.match(
                item -> Objects.requireNonNull(mapper.apply(item), "continuation"),
                () -> CompletableFuture.completedFuture(None.<U>instance())), executor));
    }

    public <U> CompletionStage<U> matchAsync(
            Function<? super T, ? extends U> onSome,
            Supplier<? extends U> onNone, Executor executor) {
        Objects.requireNonNull(onSome, "onSome");
        Objects.requireNonNull(onNone, "onNone");
        Objects.requireNonNull(executor, "executor");
        return stage.thenApplyAsync(value -> value.match(onSome, onNone), executor);
    }
}
