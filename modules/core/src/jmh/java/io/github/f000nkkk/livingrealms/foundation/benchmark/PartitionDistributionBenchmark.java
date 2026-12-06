package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.List;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.core.ecs.PartitionWorkDistributor;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Param;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.TearDown;

/** Owner-side dispatch baseline, deliberately excluding worker execution and snapshot copying. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class PartitionDistributionBenchmark {

    private static final int SINGLE_ATTEMPT = 1;

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    @Param({"1", "16", "64", "256", "1024"})
    public int partitions;

    private PartitionBenchmarkFixture fixture;

    @Setup
    public void setup() {
        fixture = new PartitionBenchmarkFixture(backend, partitions, null);
    }

    @Benchmark
    public List<PartitionWorkDistributor.Dispatch> singleAttempt() {
        return fixture.registry().dispatchBackground(fixture.offers(), SINGLE_ATTEMPT);
    }

    @Benchmark
    public List<PartitionWorkDistributor.Dispatch> fullSweep() {
        return fixture.registry().dispatchBackground(fixture.offers(), partitions);
    }

    @TearDown
    public void close() {
        fixture.close();
    }
}
