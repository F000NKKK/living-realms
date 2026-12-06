package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;

/** Baseline full sweep through qualified local ECS handles, excluding setup. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class EcsScaleBenchmark {

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    @Param({"100", "1000", "10000", "100000"})
    public int entities;

    private EcsBenchmarkFixture fixture;

    @Setup
    public void setup() {
        fixture = new EcsBenchmarkFixture(backend, entities);
    }

    @Benchmark
    public long localReadSweep() {
        return fixture.readChecksum();
    }

    @TearDown
    public void close() {
        fixture.close();
    }
}
