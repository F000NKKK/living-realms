package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.ParallelIntTask;
import io.github.f000nkkk.livingrealms.core.ecs.ParallelTaskKey;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRef;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionWorkDistributor;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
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

/** Owner-side dispatch baseline, deliberately excluding worker execution and snapshot copying. */
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.NANOSECONDS)
@State(Scope.Thread)
public class PartitionDistributionBenchmark {

    private static final int DIRECTORY_BYTES_PER_PARTITION = 64;
    private static final int STORE_BYTES = 512;
    private static final int STORE_LIMIT = 1024;
    private static final int ENTITY_CAPACITY = 1;
    private static final int GLOBAL_JOB_CAPACITY = 1;
    private static final int SINGLE_ATTEMPT = 1;
    private static final long SEED = 20261206L;
    private static final NamespacedId SYSTEM = new NamespacedId("benchmark", "distribution");

    @Param({"HEAP", "NATIVE"})
    public MemoryBackend backend;

    @Param({"1", "16"})
    public int partitions;

    private MemoryBudget memory;
    private MemoryScope scope;
    private PartitionRegistry registry;
    private List<PartitionWorkDistributor.Offer> offers;

    @Setup
    public void setup() {
        int directoryBytes = Math.multiplyExact(partitions, DIRECTORY_BYTES_PER_PARTITION);
        memory = new MemoryBudget(directoryBytes + (long) partitions * STORE_LIMIT);
        scope = new MemoryScope(memory, backend);
        var arena = scope.allocateArena(directoryBytes)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        registry = PartitionRegistry.allocate(arena, partitions, GLOBAL_JOB_CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
        var prepared = new ArrayList<PartitionWorkDistributor.Offer>(partitions);
        for (int index = 0; index < partitions; index++) {
            var name = new NamespacedId("benchmark", "partition_" + index);
            var ref = registry.register(name).unwrapOrElse(error -> { throw new AssertionError(error); });
            registry.openStorage(ref, memory, backend, STORE_BYTES, ENTITY_CAPACITY, catalog, STORE_LIMIT)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var key = new ParallelTaskKey(0, SYSTEM, index);
            var task = new ParallelIntTask(key, Revision.INITIAL, (length, read) -> 0);
            prepared.add(new PartitionWorkDistributor.Offer(ref, task));
        }
        Collections.shuffle(prepared, new Random(SEED));
        offers = List.copyOf(prepared);
    }

    /** Includes offer normalization, registry-wide reap scan and one typed rejection. */
    @Benchmark
    public List<PartitionWorkDistributor.Dispatch> singleAttempt() {
        return registry.dispatchBackground(offers, SINGLE_ATTEMPT);
    }

    /** Includes normalization, reap scan and one typed rejection per offered partition. */
    @Benchmark
    public List<PartitionWorkDistributor.Dispatch> fullSweep() {
        return registry.dispatchBackground(offers, partitions);
    }

    @TearDown
    public void close() {
        for (PartitionRef ref : registry.snapshot()) {
            if (!registry.closeStorage(ref) || !registry.unregister(ref)) {
                throw new IllegalStateException("Benchmark partition cleanup failed");
            }
        }
        scope.close();
        if (memory.reservedBytes() != 0) {
            throw new IllegalStateException("Benchmark leaked LRMS reservations");
        }
    }
}
