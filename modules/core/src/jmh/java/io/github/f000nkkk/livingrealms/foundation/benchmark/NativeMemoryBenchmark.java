package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.memory.NativeIntArray;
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
public class NativeMemoryBenchmark {

    private static final int LENGTH = 100_000;
    private int[] heap;
    private NativeIntArray nativeColumn;

    @Setup
    public void setup() {
        heap = new int[LENGTH];
        nativeColumn = new NativeIntArray(LENGTH);
    }

    @TearDown
    public void close() {
        nativeColumn.close();
    }

    @Benchmark
    public long heapUpdate() {
        long sum = 0;
        for (int i = 0; i < LENGTH; i++) {
            int value = heap[i] + 1;
            heap[i] = value;
            sum += value;
        }
        return sum;
    }

    @Benchmark
    public long nativeUpdate() {
        long sum = 0;
        for (int i = 0; i < LENGTH; i++) {
            int value = nativeColumn.get(i) + 1;
            nativeColumn.set(i, value);
            sum += value;
        }
        return sum;
    }
}
