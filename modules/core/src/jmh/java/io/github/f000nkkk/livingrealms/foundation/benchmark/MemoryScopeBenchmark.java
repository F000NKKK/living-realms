package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class MemoryScopeBenchmark {

    private static final int LENGTH = 1024;
    private final MemoryBudget budget = new MemoryBudget((long) LENGTH * Integer.BYTES);

    @Benchmark
    public int scopedAllocation() {
        try (var scope = new MemoryScope(budget)) {
            var column = scope.allocateIntArray(LENGTH).unwrapOrElse(error -> {
                throw new AssertionError(error);
            });
            column.set(0, LENGTH);
            return column.get(0);
        }
    }
}
