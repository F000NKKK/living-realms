package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.PrimitiveLongIntHashMap;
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
public class PrimitiveHashMapBenchmark {

    private static final int SLOTS = 1 << 17;
    private static final int ENTRIES = 90_000;
    private static final int BYTES = SLOTS * (Long.BYTES + Integer.BYTES + Byte.BYTES);

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    private MemoryScope scope;
    private PrimitiveLongIntHashMap map;

    @Setup
    public void setup() {
        scope = new MemoryScope(new MemoryBudget(BYTES), backend);
        var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
        map = PrimitiveLongIntHashMap.allocate(arena, SLOTS).unwrapOrElse(error -> { throw new AssertionError(error); });
        for (int i = 0; i < ENTRIES; i++) {
            if (!map.tryPut(i, i)) {
                throw new IllegalStateException();
            }
        }
    }

    @TearDown
    public void close() {
        scope.close();
    }

    @Benchmark
    public long lookup() {
        long sum = 0;
        for (int i = 0; i < ENTRIES; i++) {
            sum += map.get(i);
        }
        return sum;
    }

    @Benchmark
    public int removeAndReinsert() {
        int count = 0;
        for (int i = 0; i < ENTRIES; i++) {
            if (map.remove(i) && map.tryPut(i, i)) {
                count++;
            }
        }
        return count;
    }
}
