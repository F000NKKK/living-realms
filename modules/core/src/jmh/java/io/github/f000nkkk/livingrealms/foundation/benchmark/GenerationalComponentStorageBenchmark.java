package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.List;
import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalComponentStorage;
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
public class GenerationalComponentStorageBenchmark {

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
                List.of(ArenaColumnType.FLOAT, ArenaColumnType.FLOAT, ArenaColumnType.FLOAT))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @TearDown
    public void close() {
        scope.close();
    }

    @Benchmark
    public float acquireUpdateRelease() {
        float sum = 0;
        for (int i = 0; i < CAPACITY; i++) {
            long handle = storage.tryAcquire();
            storage.setFloat(handle, 0, i);
            storage.setFloat(handle, 1, i * 0.5f);
            storage.setFloat(handle, 2, i * 0.25f);
            sum += storage.getFloat(handle, 0);
            storage.release(handle);
        }
        return sum;
    }
}
