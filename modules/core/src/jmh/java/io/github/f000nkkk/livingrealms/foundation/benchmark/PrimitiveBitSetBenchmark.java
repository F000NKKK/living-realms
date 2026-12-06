package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.PrimitiveBitSet;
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
public class PrimitiveBitSetBenchmark {

    private static final int SIZE = 100_000;
    private static final int CAPACITY = 32 * 1024;

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    private MemoryScope scope;
    private PrimitiveBitSet a;
    private PrimitiveBitSet b;

    @Setup
    public void setup() {
        scope = new MemoryScope(new MemoryBudget(CAPACITY), backend);
        var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
        a = PrimitiveBitSet.allocate(arena, SIZE).unwrapOrElse(error -> { throw new AssertionError(error); });
        b = PrimitiveBitSet.allocate(arena, SIZE).unwrapOrElse(error -> { throw new AssertionError(error); });
        for (int i = 0; i < SIZE; i += 3) {
            b.set(i);
        }
    }

    @TearDown
    public void close() {
        scope.close();
    }

    @Benchmark
    public int xorAndCount() {
        a.xor(b);
        return a.cardinality();
    }
}
