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
@State(Scope.Benchmark)
public class HierarchicalBudgetBenchmark {

    private static final long CAPACITY = 1L << 30;
    private static final long REQUEST = 4096;
    private final MemoryBudget root = new MemoryBudget(CAPACITY);
    private final MemoryBudget job = root.child(CAPACITY).child(CAPACITY);

    @Benchmark
    public long reserveAndRelease() {
        try (var token = job.reserve(REQUEST).unwrapOrElse(error -> { throw new AssertionError(error); })) {
            return token.bytes();
        }
    }
}
