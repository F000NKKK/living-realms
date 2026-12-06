package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.foundation.memory.LinearAllocator;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import org.openjdk.jmh.annotations.Param;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.TearDown;

@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class LinearAllocatorBenchmark {

    private static final int CAPACITY = 4096;
    private static final int BLOCK_BYTES = 64;
    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    private MemoryScope scope;
    private LinearAllocator allocator;

    @Setup
    public void setup() {
        scope = new MemoryScope(new MemoryBudget(CAPACITY), backend);
        allocator = scope.allocateScratch(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @TearDown
    public void close() {
        scope.close();
    }

    @Benchmark
    public int primitiveBatchAndReset() {
        long generation = allocator.generation();
        int sum = 0;
        for (int i = 0; i < CAPACITY / BLOCK_BYTES; i++) {
            int offset = allocator.tryAllocateOffset(BLOCK_BYTES, BLOCK_BYTES);
            allocator.writeByte(generation, offset, (byte) i);
            sum += allocator.readByte(generation, offset);
        }
        allocator.reset();
        return sum;
    }

    @Benchmark
    public int allocateBatchAndReset() {
        int sum = 0;
        for (int i = 0; i < CAPACITY / BLOCK_BYTES; i++) {
            var block = allocator.allocate(BLOCK_BYTES, BLOCK_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            block.set(0, (byte) i);
            sum += block.get(0);
        }
        allocator.reset();
        return sum;
    }
}
