package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.PrimitiveSparseSet;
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
public class PrimitiveSparseSetBenchmark {

    private static final int UNIVERSE = 100_000;
    private static final int CAPACITY = UNIVERSE / 2;
    private static final int BYTES = (UNIVERSE + CAPACITY) * Integer.BYTES;

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    private MemoryScope scope;
    private PrimitiveSparseSet set;

    @Setup
    public void setup() {
        scope = new MemoryScope(new MemoryBudget(BYTES), backend);
        var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
        set = PrimitiveSparseSet.allocate(arena, UNIVERSE, CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @TearDown
    public void close() {
        scope.close();
    }

    @Benchmark
    public long populateIterateRemove() {
        for (int i = 0; i < UNIVERSE; i += 2) {
            set.tryAdd(i);
        }
        long sum = 0;
        for (int i = 0; i < CAPACITY; i++) {
            sum += set.entityAt(i);
        }
        for (int i = 0; i < UNIVERSE; i += 2) {
            set.remove(i);
        }
        return sum;
    }
}
