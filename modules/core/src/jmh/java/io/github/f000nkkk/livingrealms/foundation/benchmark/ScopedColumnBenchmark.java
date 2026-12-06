package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.TearDown;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class ScopedColumnBenchmark {

    private static final int LENGTH = 100_000;
    private static final long BYTES = (long) LENGTH * Integer.BYTES;

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    private MemoryScope scope;
    private IntColumn column;

    @Setup
    public void setup() {
        scope = new MemoryScope(new MemoryBudget(BYTES), backend);
        column = scope.allocateIntArray(LENGTH).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @TearDown
    public void close() {
        scope.close();
    }

    @Benchmark
    public long update() {
        long sum = 0;
        for (int i = 0; i < LENGTH; i++) {
            int value = column.get(i) + 1;
            column.set(i, value);
            sum += value;
        }
        return sum;
    }
}
