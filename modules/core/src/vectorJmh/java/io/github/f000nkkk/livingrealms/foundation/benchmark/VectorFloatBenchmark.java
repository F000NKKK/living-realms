package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.List;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalComponentStorage;
import io.github.f000nkkk.livingrealms.foundation.memory.GenerationalSlots;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.VectorFloatKernels;
import io.github.f000nkkk.livingrealms.foundation.memory.FloatKernels;
import io.github.f000nkkk.livingrealms.foundation.diagnostics.JvmCapabilities;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import org.openjdk.jmh.annotations.*;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class VectorFloatBenchmark {

    private static final int BYTES_PER_ROW = 32;

    public enum Kernel { SCALAR, VECTOR }

    @Param({"SCALAR", "VECTOR"})
    public Kernel kernel;

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    @Param({"100", "1000", "10000", "100000"})
    public int entities;

    private MemoryBudget budget;
    private MemoryScope scope;
    private GenerationalComponentStorage storage;
    private long last;
    private FloatKernels selected;

    @Setup
    public void setup() {
        selected = FloatKernels.select(FloatKernels.Mode.valueOf(kernel.name()),
                JvmCapabilities.capture(), some(VectorFloatKernels.provider()))
                .unwrapOrElse(error -> { throw new IllegalStateException("Kernel unavailable: " + error); });
        int bytes = Math.multiplyExact(entities, BYTES_PER_ROW);
        budget = new MemoryBudget(bytes);
        scope = new MemoryScope(budget, backend);
        var arena = scope.allocateArena(bytes).unwrapOrElse(error -> { throw new AssertionError(error); });
        storage = GenerationalComponentStorage.allocate(arena, entities,
                List.of(ArenaColumnType.FLOAT, ArenaColumnType.FLOAT))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        for (int i = 0; i < entities; i++) {
            last = storage.tryAcquire();
            if (last == GenerationalSlots.NO_HANDLE) {
                throw new IllegalStateException("Fixture exhausted");
            }
            storage.setFloat(last, 1, (i % 17) * 0.001f);
        }
    }

    @Benchmark
    public float add() {
        selected.add(storage, 0, 0.001f);
        return storage.getFloat(last, 0);
    }

    @Benchmark
    public float integrate() {
        selected.addScaled(storage, 0, 1, 0.05f);
        return storage.getFloat(last, 0);
    }

    @TearDown
    public void close() {
        scope.close();
        if (budget.reservedBytes() != 0 || budget.snapshot().activeReservations() != 0) {
            throw new IllegalStateException("Benchmark leaked reservations");
        }
    }
}
