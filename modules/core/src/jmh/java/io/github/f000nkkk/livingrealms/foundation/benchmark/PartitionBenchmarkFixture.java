package io.github.f000nkkk.livingrealms.foundation.benchmark;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import io.github.f000nkkk.livingrealms.core.ecs.ComponentTypeRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.ParallelIntTask;
import io.github.f000nkkk.livingrealms.core.ecs.ParallelTaskKey;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionRegistry;
import io.github.f000nkkk.livingrealms.core.ecs.PartitionWorkDistributor;
import io.github.f000nkkk.livingrealms.core.ecs.SystemWorkerPool;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;

/** Trial-local owner fixture shared by dispatch and worker-admission benchmarks. */
final class PartitionBenchmarkFixture implements AutoCloseable {

    private static final int DIRECTORY_BYTES_PER_PARTITION = 64;
    private static final int STORE_BYTES = 512;
    private static final int STORE_LIMIT = 1024;
    private static final int ENTITY_CAPACITY = 1;
    private static final int GLOBAL_JOB_CAPACITY = 1;
    private static final int LOCAL_JOB_CAPACITY = 2;
    private static final int RETIREMENT_CAPACITY = 1;
    private static final long SEED = 20261206L;
    static final NamespacedId SYSTEM = new NamespacedId("benchmark", "distribution");

    private final MemoryBudget memory;
    private final MemoryScope scope;
    private final PartitionRegistry registry;
    private final List<PartitionWorkDistributor.Offer> offers;
    private final boolean backgroundAttached;

    PartitionBenchmarkFixture(MemoryBackend backend, int partitions, SystemWorkerPool pool) {
        int directoryBytes = Math.multiplyExact(partitions, DIRECTORY_BYTES_PER_PARTITION);
        memory = new MemoryBudget(directoryBytes + (long) partitions * STORE_LIMIT);
        scope = new MemoryScope(memory, backend);
        var arena = scope.allocateArena(directoryBytes)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        registry = PartitionRegistry.allocate(arena, partitions, GLOBAL_JOB_CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
        var prepared = new ArrayList<PartitionWorkDistributor.Offer>(partitions);
        backgroundAttached = pool != null;
        for (int index = 0; index < partitions; index++) {
            var name = new NamespacedId("benchmark", "partition_" + index);
            var ref = registry.register(name).unwrapOrElse(error -> { throw new AssertionError(error); });
            registry.openStorage(ref, memory, backend, STORE_BYTES, ENTITY_CAPACITY, catalog, STORE_LIMIT)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            if (backgroundAttached) {
                registry.openBackground(ref, memory, backend, RETIREMENT_CAPACITY, pool, LOCAL_JOB_CAPACITY);
            }
            var key = new ParallelTaskKey(0, SYSTEM, index);
            var task = new ParallelIntTask(key, Revision.INITIAL, (length, read) -> 0);
            prepared.add(new PartitionWorkDistributor.Offer(ref, task));
        }
        Collections.shuffle(prepared, new Random(SEED));
        offers = List.copyOf(prepared);
    }

    PartitionRegistry registry() {
        return registry;
    }

    List<PartitionWorkDistributor.Offer> offers() {
        return offers;
    }

    /** Caller must first release any worker gates and join the pool. */
    @Override
    public void close() {
        for (var ref : registry.snapshot()) {
            if (backgroundAttached && (!registry.beginDrain(ref) || !registry.pollDrain(ref))) {
                throw new IllegalStateException("Benchmark background cleanup failed");
            }
            if (!registry.closeStorage(ref) || !registry.unregister(ref)) {
                throw new IllegalStateException("Benchmark partition cleanup failed");
            }
        }
        if (registry.backgroundActiveCount() != 0) {
            throw new IllegalStateException("Benchmark leaked job slots");
        }
        scope.close();
        if (memory.reservedBytes() != 0) {
            throw new IllegalStateException("Benchmark leaked resources");
        }
    }
}
