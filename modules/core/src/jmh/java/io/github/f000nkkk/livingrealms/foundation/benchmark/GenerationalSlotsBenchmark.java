package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;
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
public class GenerationalSlotsBenchmark {

    private static final int CAPACITY = 100_000;
    private static final int BYTES = CAPACITY * 9;
    private static final int OPERATIONS = 100_000;

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    private MemoryScope scope;
    private GenerationalSlots slots;

    @Setup
    public void setup() {
        scope = new MemoryScope(new MemoryBudget(BYTES), backend);
        var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
        slots = GenerationalSlots.allocate(arena, CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @TearDown
    public void close() {
        scope.close();
    }

    @Benchmark
    public long acquireAndRelease() {
        long checksum = 0;
        for (int i = 0; i < OPERATIONS; i++) {
            long handle = slots.tryAcquire();
            if (handle == GenerationalSlots.NO_HANDLE || !slots.release(handle)) {
                throw new IllegalStateException();
            }
            checksum ^= handle;
        }
        return checksum;
    }
}
