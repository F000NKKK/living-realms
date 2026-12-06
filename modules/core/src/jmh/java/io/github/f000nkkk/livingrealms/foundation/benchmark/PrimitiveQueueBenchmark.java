package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.PrimitiveIntQueue;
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
public class PrimitiveQueueBenchmark {

    private static final int CAPACITY = 1024;
    private static final int OPERATIONS = 100_000;

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    private MemoryScope scope;
    private PrimitiveIntQueue queue;

    @Setup
    public void setup() {
        int bytes = CAPACITY * Integer.BYTES;
        scope = new MemoryScope(new MemoryBudget(bytes), backend);
        var arena = scope.allocateArena(bytes).unwrapOrElse(error -> { throw new AssertionError(error); });
        queue = PrimitiveIntQueue.allocate(arena, CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
        for (int i = 0; i < CAPACITY / 2; i++) {
            queue.tryOffer(i);
        }
    }

    @TearDown
    public void close() {
        scope.close();
    }

    @Benchmark
    public long circulate() {
        long sum = 0;
        for (int i = 0; i < OPERATIONS; i++) {
            sum += queue.remove();
            if (!queue.tryOffer(i)) {
                throw new IllegalStateException();
            }
        }
        return sum;
    }
}
