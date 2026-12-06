package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.List;
import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalComponentStorage;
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
public class DenseFloatKernelBenchmark {

    private static final int CAPACITY = 100_000;
    private static final int BYTES = CAPACITY * 32;

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    private MemoryScope scope;
    private GenerationalComponentStorage storage;

    @Setup
    public void setup() {
        scope = new MemoryScope(new MemoryBudget(BYTES), backend);
        var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
        storage = GenerationalComponentStorage.allocate(arena, CAPACITY,
                List.of(ArenaColumnType.FLOAT, ArenaColumnType.FLOAT))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        for (int i = 0; i < CAPACITY; i++) {
            long handle = storage.tryAcquire();
            if (handle == GenerationalSlots.NO_HANDLE) {
                throw new IllegalStateException();
            }
            storage.setFloat(handle, 1, i * 0.001f);
        }
    }

    @TearDown
    public void close() {
        scope.close();
    }

    @Benchmark
    public double integrateAndSum() {
        storage.addScaledFloat(0, 1, 0.05f);
        return storage.sumFloat(0);
    }
}
