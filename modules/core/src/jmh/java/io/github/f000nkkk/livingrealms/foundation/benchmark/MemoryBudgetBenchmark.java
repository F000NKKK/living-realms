package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class MemoryBudgetBenchmark {

    private static final long CAPACITY_BYTES = 1L << 20;
    private static final long REQUEST_BYTES = 4096;
    private final MemoryBudget budget = new MemoryBudget(CAPACITY_BYTES);

    @Benchmark
    public long reserveAndRelease() {
        try (var token = budget.reserve(REQUEST_BYTES).unwrapOrElse(error -> {
            throw new AssertionError(error);
        })) {
            return token.bytes();
        }
    }
}
