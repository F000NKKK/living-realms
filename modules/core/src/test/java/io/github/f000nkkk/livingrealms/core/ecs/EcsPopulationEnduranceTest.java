package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import io.github.f000nkkk.livingrealms.foundation.diagnostics.JvmMemorySnapshot;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.SnapshotPublishStatus;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Bounded endurance test: real owner ticks, routing, publications and detached reductions. */
final class EcsPopulationEnduranceTest {

    private static final String PROFILE_CYCLES = "livingrealms.profile.ecsCycles";
    private static final int MAX_PROFILE_CYCLES = 10;
    private static final int PARTITIONS = 4;
    private static final int POPULATION = 100_000;
    private static final int PER_PARTITION = POPULATION / PARTITIONS;
    private static final int CAPACITY = PER_PARTITION + 1;
    private static final int CHUNK_CAPACITY = 256;
    private static final int REGISTRY_BYTES_PER_ENTITY = 64;
    private static final int REGISTRY_BYTES = CAPACITY * REGISTRY_BYTES_PER_ENTITY;
    private static final int DIRECTORY_BYTES = 256;
    private static final int TICKS = 200;
    private static final int CHECK_INTERVAL = 10;
    private static final int WORKERS = 4;
    private static final int TIMEOUT_SECONDS = 10;
    private static final int VALUE_ORDINAL = 0;
    private static final int VALUE_FIELD = 0;
    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final NamespacedId UPDATE = new NamespacedId("livingrealms", "update");
    private static final NamespacedId REDUCE = new NamespacedId("livingrealms", "reduce");

    private record Citizen(int id, EntityRef ref) {}
    private record Partition(PartitionRef ref, EcsStorage store, PartitionBackground background,
            SequentialSystemExecutor executor, Citizen[] citizens) {}

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        return builder.build(Revision.INITIAL);
    }

    private static Partition open(PartitionRegistry registry, MemoryBudget memory,
            MemoryBackend backend, ComponentTypeRegistry catalog, ArchetypeLayout layout,
            SystemWorkerPool pool, int index, long storeLimit) {
        var ref = registry.register(new NamespacedId("livingrealms", "p" + index))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var store = registry.openStorage(ref, memory, backend, REGISTRY_BYTES, CAPACITY, catalog, storeLimit)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var data = layout.signature();
        var empty = ArchetypeSignature.of(catalog, List.of());
        var query = store.prepareQuery(new QuerySpecification(data, empty, empty));
        var descriptor = new SystemDescriptor(UPDATE, new SystemAccess(data, data), Set.of());
        var plan = SystemExecutionPlan.build(SystemDependencyGraph.build(catalog, List.of(descriptor)));
        var executor = new SequentialSystemExecutor(store, plan, Map.of(UPDATE, (tick, current) ->
                query.forEachChunk(chunk -> {
                    int rows = chunk.size();
                    for (int row = 0; row < rows; row++) {
                        chunk.setInt(row, VALUE_ORDINAL, VALUE_FIELD,
                                chunk.getInt(row, VALUE_ORDINAL, VALUE_FIELD) + 1);
                    }
                })));
        var citizens = new Citizen[PER_PARTITION];
        for (int i = 0; i < citizens.length; i++) {
            int id = index * PER_PARTITION + i;
            long handle = store.tryCreateLocal(layout, CHUNK_CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            store.setInt(handle, VALUE_ORDINAL, VALUE_FIELD, id);
            citizens[i] = new Citizen(id, store.referenceLocal(handle)
                    .unwrapOrElse(() -> { throw new AssertionError(); }));
        }
        return new Partition(ref, store, registry.openBackground(ref, memory, backend, 1, pool, 1),
                executor, citizens);
    }

    private static void exchange(PartitionRegistry registry, Partition first, Partition second, int index) {
        var a = first.citizens()[index];
        var b = second.citizens()[index];
        var movedA = registry.migrate(a.ref(), second.ref(), CHUNK_CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var movedB = registry.migrate(b.ref(), first.ref(), CHUNK_CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        assertTrue(registry.route(a.ref()).isNone());
        assertTrue(registry.route(b.ref()).isNone());
        first.citizens()[index] = new Citizen(b.id(), movedB);
        second.citizens()[index] = new Citizen(a.id(), movedA);
    }

    private static void awaitExit(ParallelSnapshotJob job) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (!job.isQuiescent() && System.nanoTime() - deadline < 0) {
            LockSupport.parkNanos(1);
        }
        assertTrue(job.isQuiescent());
    }

    private static void captureAndVerify(PartitionRegistry registry, List<Partition> partitions,
            IntColumn source, int tick) throws Exception {
        var revision = new Revision(tick);
        var offers = new ArrayList<PartitionWorkDistributor.Offer>(PARTITIONS);
        var batches = new ParallelResultBatch[PARTITIONS];
        var expected = new long[PARTITIONS];
        for (int part = 0; part < PARTITIONS; part++) {
            var partition = partitions.get(part);
            assertEquals(PER_PARTITION, partition.store().size());
            for (int row = 0; row < PER_PARTITION; row++) {
                var citizen = partition.citizens()[row];
                assertTrue(registry.route(citizen.ref()).isSomeAnd(partition.ref()::equals));
                int value = partition.store().getInt(citizen.ref().handle(), VALUE_ORDINAL, VALUE_FIELD);
                assertEquals(citizen.id() + tick, value);
                expected[part] += citizen.id() + tick;
                source.set(row, value);
            }
            var publisher = partition.background().publisher();
            assertEquals(SnapshotPublishStatus.PUBLISHED,
                    publisher.publish(revision, source).unwrapOrElse(error -> { throw new AssertionError(error); }));
            publisher.reclaimReady();
            var key = new ParallelTaskKey(tick, REDUCE, part);
            batches[part] = new ParallelResultBatch(publisher, revision, tick, List.of(key));
            var task = new ParallelIntTask(key, revision, (length, read) -> {
                long sum = 0;
                for (int i = 0; i < length; i++) {
                    sum += read.applyAsInt(i);
                }
                return sum;
            });
            offers.add(new PartitionWorkDistributor.Offer(partition.ref(), task));
        }
        var dispatched = registry.dispatchBackground(offers, PARTITIONS);
        assertEquals(PARTITIONS, dispatched.size());
        assertEquals(PARTITIONS, registry.backgroundActiveCount());
        var actual = new long[PARTITIONS];
        for (var dispatch : dispatched) {
            var job = dispatch.outcome().unwrapOrElse(error -> { throw new AssertionError(error); });
            job.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            awaitExit(job);
            int index = job.key().partition();
            assertEquals(ParallelResultAdmission.ACCEPTED, batches[index].admitJob(job));
            assertEquals(ParallelMergeStatus.MERGED, batches[index].merge(values ->
                    actual[index] = values.getFirst().value()));
            assertEquals(expected[index], actual[index]);
        }
        assertEquals(PARTITIONS, registry.reapBackgroundJobs());
        assertEquals(0, registry.backgroundActiveCount());
        long sum = 0;
        for (long value : actual) {
            sum += value;
        }
        assertEquals((long) POPULATION * (POPULATION - 1) / 2 + (long) POPULATION * tick, sum);
    }

    @Test
    void hundredThousandEntitiesRemainConsistentThroughRepeatedTicksAndMigrations() throws Exception {
        int cycles = Integer.getInteger(PROFILE_CYCLES, 1);
        assertTrue(cycles >= 1 && cycles <= MAX_PROFILE_CYCLES);
        boolean profiling = System.getProperty(PROFILE_CYCLES) != null;
        for (var backend : MemoryBackend.values()) {
            for (int cycle = 1; cycle <= cycles; cycle++) {
                runCycle(backend, cycle, profiling);
            }
        }
    }

    private static void runCycle(MemoryBackend backend, int cycle, boolean profiling) throws Exception {
        var catalog = catalog();
        var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA)));
        long chunkBytes = (CAPACITY / CHUNK_CAPACITY) * layout.endOffset(0, CHUNK_CAPACITY)
                + layout.endOffset(0, CAPACITY % CHUNK_CAPACITY);
        long storeLimit = REGISTRY_BYTES + chunkBytes;
        long snapshotBytes = (long) PER_PARTITION * Integer.BYTES;
        var memory = new MemoryBudget(DIRECTORY_BYTES + PARTITIONS * storeLimit
                + (PARTITIONS + 2L) * snapshotBytes);
        checkpoint(profiling, backend, cycle, "baseline", memory);
        var pool = new SystemWorkerPool(WORKERS, PARTITIONS);
        try (var scope = new MemoryScope(memory, backend)) {
            var arena = scope.allocateArena(DIRECTORY_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var source = scope.allocateIntArray(PER_PARTITION)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var registry = PartitionRegistry.allocate(arena, PARTITIONS, PARTITIONS)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var partitions = new ArrayList<Partition>(PARTITIONS);
            try {
                for (int part = 0; part < PARTITIONS; part++) {
                    partitions.add(open(registry, memory, backend, catalog, layout, pool, part, storeLimit));
                }
                captureAndVerify(registry, partitions, source, 0);
                long steady = DIRECTORY_BYTES + PARTITIONS * storeLimit + (PARTITIONS + 1L) * snapshotBytes;
                assertEquals(steady, memory.reservedBytes());
                checkpoint(profiling, backend, cycle, "populated", memory);
                for (int tick = 1; tick <= TICKS; tick++) {
                    for (var partition : partitions) {
                        assertEquals(1, partition.executor().runTick(tick));
                    }
                    int first = tick % PARTITIONS;
                    int second = (first + 1) % PARTITIONS;
                    exchange(registry, partitions.get(first), partitions.get(second), tick % PER_PARTITION);
                    if (tick % CHECK_INTERVAL == 0) {
                        captureAndVerify(registry, partitions, source, tick);
                    }
                    assertEquals(steady, memory.reservedBytes());
                    assertEquals(0, registry.backgroundActiveCount());
                }
                checkpoint(profiling, backend, cycle, "after-workload", memory);
            } finally {
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                var empty = ArchetypeSignature.of(catalog, List.of());
                var query = new QuerySpecification(layout.signature(), empty, empty);
                for (var ref : registry.snapshot()) {
                    registry.storage(ref).match(store -> {
                        long[] live = new long[store.size()];
                        assertEquals(live.length, store.copyMatchingHandles(query, live, 0));
                        for (long handle : live) {
                            assertTrue(store.destroyLocal(handle));
                        }
                        assertTrue(registry.beginDrain(ref));
                        assertTrue(registry.pollDrain(ref));
                        assertTrue(registry.closeStorage(ref));
                        return true;
                    }, () -> false);
                    assertTrue(registry.unregister(ref));
                }
            }
            assertEquals(0, registry.backgroundActiveCount());
            assertEquals(DIRECTORY_BYTES + snapshotBytes, memory.reservedBytes());
            checkpoint(profiling, backend, cycle, "drained", memory);
        } finally {
            pool.shutdown();
            assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
        assertEquals(0, memory.reservedBytes());
        assertEquals(0, memory.snapshot().activeReservations());
        checkpoint(profiling, backend, cycle, "released", memory);
    }

    private static void checkpoint(boolean enabled, MemoryBackend backend, int cycle, String phase,
            MemoryBudget memory) {
        if (!enabled) {
            return;
        }
        var budget = memory.snapshot();
        var jvm = JvmMemorySnapshot.capture();
        System.out.printf("ecs-profile backend=%s cycle=%d phase=%s reserved=%d tokens=%d peak=%d heapUsed=%d nonHeapUsed=%d%n",
                backend, cycle, phase, budget.reservedBytes(), budget.activeReservations(), budget.peakBytes(),
                jvm.heap().getUsed(), jvm.nonHeap().getUsed());
        System.out.flush();
    }
}
