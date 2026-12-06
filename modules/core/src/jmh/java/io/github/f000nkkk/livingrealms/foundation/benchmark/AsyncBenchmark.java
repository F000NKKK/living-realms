package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.async.AsyncOption;
import io.github.f000nkkk.livingrealms.foundation.async.AsyncResult;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class AsyncBenchmark {

    private final CompletableFuture<Result<Integer, String>> result = CompletableFuture.completedFuture(ok(42));
    private final CompletableFuture<Option<Integer>> option = CompletableFuture.completedFuture(some(42));

    @Benchmark
    public Object composeResult() {
        return AsyncResult.from(result).mapAsync(x -> x + 1, Runnable::run)
                .stage().toCompletableFuture().join();
    }

    @Benchmark
    public Object composeOption() {
        return AsyncOption.from(option).mapAsync(x -> x + 1, Runnable::run)
                .stage().toCompletableFuture().join();
    }
}
