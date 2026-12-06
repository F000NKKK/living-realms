package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlab;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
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
public class GenerationalSlabBenchmark {

    private static final int CAPACITY = 100_000;
    private static final int RECORD_BYTES = 32;
    private static final int BYTES = CAPACITY * (9 + RECORD_BYTES);

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    private MemoryScope scope;
    private GenerationalSlab slab;

    @Setup
    public void setup() {
        scope = new MemoryScope(new MemoryBudget(BYTES), backend);
        var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
        slab = GenerationalSlab.allocate(arena, CAPACITY, RECORD_BYTES)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @TearDown
    public void close() {
        scope.close();
    }

    @Benchmark
    public long typedCopyAndFill() {
        long a = slab.tryAcquire();
        long b = slab.tryAcquire();
        long sum = 0;
        for (int i = 0; i < CAPACITY; i++) {
            slab.setLong(a, 1, i);
            slab.copy(a, 0, b, 0, RECORD_BYTES);
            sum += slab.getLong(b, 1);
            slab.fill(a, 0, RECORD_BYTES, (byte) 0);
        }
        slab.release(a);
        slab.release(b);
        return sum;
    }

    @Benchmark
    public long acquireWriteRelease() {
        long sum = 0;
        for (int i = 0; i < CAPACITY; i++) {
            long handle = slab.tryAcquire();
            if (handle == GenerationalSlots.NO_HANDLE) {
                throw new IllegalStateException();
            }
            slab.setByte(handle, RECORD_BYTES - 1, (byte) i);
            sum += slab.getByte(handle, RECORD_BYTES - 1);
            if (!slab.release(handle)) {
                throw new IllegalStateException();
            }
        }
        return sum;
    }
}
