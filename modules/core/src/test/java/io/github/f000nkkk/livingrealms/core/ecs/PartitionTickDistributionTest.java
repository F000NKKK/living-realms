package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.IntColumn;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.SnapshotPublishStatus;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Owner-local partition ticks and detached admission against an independent serial oracle. */
final class PartitionTickDistributionTest {

    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final NamespacedId UPDATE = new NamespacedId("livingrealms", "update");
    private static final NamespacedId REDUCE = new NamespacedId("livingrealms", "reduce");
    private static final List<NamespacedId> NAMES = List.of(
            new NamespacedId("livingrealms", "a"),
            new NamespacedId("livingrealms", "b"),
            new NamespacedId("livingrealms", "c"));
    private static final int PARTITIONS = 3;
    private static final int JOB_CAPACITY = 2;
    private static final int ENTITY_COUNT = 8;
    private static final int DIRECTORY_BYTES = 128;
    private static final int STORE_BYTES = 2048;
    private static final int STORE_LIMIT = 8192;
    private static final int SNAPSHOT_BYTES = ENTITY_COUNT * Integer.BYTES;
    private static final int DATA_ORDINAL = 0;
    private static final int VALUE_FIELD = 0;
    private static final int ROUNDS = 18;
    private static final int TIMEOUT_SECONDS = 10;
    private static final long SEED = 20261206L;

    private record Fixture(PartitionRef ref, EcsStorage store, PartitionBackground background,
            SequentialSystemExecutor executor, long[] handles) {}

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        return builder.build(Revision.INITIAL);
    }

    private static Fixture open(PartitionRegistry registry, MemoryBudget memory,
            MemoryBackend backend, ComponentTypeRegistry catalog, SystemWorkerPool pool, int partition) {
        var ref = registry.register(NAMES.get(partition))
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var store = registry.openStorage(ref, memory, backend, STORE_BYTES, ENTITY_COUNT, catalog, STORE_LIMIT)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var empty = ArchetypeSignature.of(catalog, List.of());
        var data = ArchetypeSignature.of(catalog, List.of(DATA));
        var layout = new ArchetypeLayout(data);
        var handles = new long[ENTITY_COUNT];
        for (int row = 0; row < ENTITY_COUNT; row++) {
            handles[row] = store.tryCreateLocal(layout, ENTITY_COUNT)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            store.setInt(handles[row], DATA_ORDINAL, VALUE_FIELD, initialValue(partition, row));
        }
        var query = store.prepareQuery(new QuerySpecification(data, empty, empty));
        var descriptor = new SystemDescriptor(UPDATE, new SystemAccess(data, data), Set.of());
        var plan = SystemExecutionPlan.build(SystemDependencyGraph.build(catalog, List.of(descriptor)));
        var executor = new SequentialSystemExecutor(store, plan, Map.of(UPDATE, (tick, current) ->
                query.forEachChunk(chunk -> {
                    for (int row = 0; row < chunk.size(); row++) {
                        int value = chunk.getInt(row, DATA_ORDINAL, VALUE_FIELD);
                        chunk.setInt(row, DATA_ORDINAL, VALUE_FIELD, value + partition + 1);
                    }
                })));
        var background = registry.openBackground(ref, memory, backend, 1, pool, JOB_CAPACITY);
        return new Fixture(ref, store, background, executor, handles);
    }

    private static int initialValue(int partition, int row) {
        return partition * ENTITY_COUNT + row;
    }

    private static void publish(Fixture fixture, Revision revision, IntColumn source) {
        for (int row = 0; row < ENTITY_COUNT; row++) {
            source.set(row, fixture.store().getInt(fixture.handles()[row], DATA_ORDINAL, VALUE_FIELD));
        }
        assertEquals(ok(SnapshotPublishStatus.PUBLISHED), fixture.background().publisher().publish(revision, source));
        assertEquals(revision.value() == 0 ? 0 : 1, fixture.background().publisher().reclaimReady());
    }

    private static long sum(int length, java.util.function.IntUnaryOperator read) {
        assertEquals(ENTITY_COUNT, length);
        long value = 0;
        for (int row = 0; row < length; row++) {
            value += read.applyAsInt(row);
        }
        return value;
    }

    private static void awaitExit(ParallelSnapshotJob job) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (!job.isQuiescent() && System.nanoTime() - deadline < 0) {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        assertTrue(job.isQuiescent());
    }

    @Test
    void allPartitionsTickWhileRotatingSnapshotWorkMatchesSerialModel() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var random = new Random(SEED);
            var memory = new MemoryBudget(DIRECTORY_BYTES + PARTITIONS * STORE_LIMIT
                    + (PARTITIONS + 2L) * SNAPSHOT_BYTES);
            var pool = new SystemWorkerPool(JOB_CAPACITY, JOB_CAPACITY);
            try (var scope = new MemoryScope(memory, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var source = scope.allocateIntArray(ENTITY_COUNT)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, PARTITIONS, JOB_CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var fixtures = new ArrayList<Fixture>();
                var model = new int[PARTITIONS][ENTITY_COUNT];
                var admitted = new int[PARTITIONS];
                try {
                    var catalog = catalog();
                    for (int partition = 0; partition < PARTITIONS; partition++) {
                        fixtures.add(open(registry, memory, backend, catalog, pool, partition));
                        for (int row = 0; row < ENTITY_COUNT; row++) {
                            model[partition][row] = initialValue(partition, row);
                        }
                    }
                    long baseline = memory.reservedBytes();
                    for (int round = 0; round < ROUNDS; round++) {
                        var revision = new Revision(round);
                        var expected = new long[PARTITIONS];
                        var offers = new ArrayList<PartitionWorkDistributor.Offer>();
                        for (int partition = 0; partition < PARTITIONS; partition++) {
                            var fixture = fixtures.get(partition);
                            assertEquals(1, fixture.executor().runTick(round));
                            for (int row = 0; row < ENTITY_COUNT; row++) {
                                model[partition][row] += partition + 1;
                                assertEquals(model[partition][row],
                                        fixture.store().getInt(fixture.handles()[row], DATA_ORDINAL, VALUE_FIELD));
                                expected[partition] += model[partition][row];
                            }
                            publish(fixture, revision, source);
                            var key = new ParallelTaskKey(round, REDUCE, partition);
                            offers.add(new PartitionWorkDistributor.Offer(fixture.ref(),
                                    new ParallelIntTask(key, revision, PartitionTickDistributionTest::sum)));
                        }
                        assertEquals(baseline + PARTITIONS * SNAPSHOT_BYTES, memory.reservedBytes());
                        Collections.shuffle(offers, random);
                        var dispatched = registry.dispatchBackground(offers, JOB_CAPACITY);
                        assertEquals(JOB_CAPACITY, dispatched.size());
                        assertEquals(JOB_CAPACITY, registry.backgroundActiveCount());
                        var jobs = new ArrayList<ParallelSnapshotJob>();
                        for (int index = 0; index < JOB_CAPACITY; index++) {
                            int partition = (round * JOB_CAPACITY + index) % PARTITIONS;
                            var dispatch = dispatched.get(index);
                            assertEquals(fixtures.get(partition).ref(), dispatch.offer().partition());
                            admitted[partition]++;
                            jobs.add(dispatch.outcome().unwrapOrElse(error -> { throw new AssertionError(error); }));
                        }
                        for (var job : jobs.reversed()) {
                            var result = job.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                                    .unwrapOrElse(() -> { throw new AssertionError(); });
                            assertEquals(job.key(), result.key());
                            assertEquals(revision, result.revision());
                            assertEquals(expected[result.key().partition()], result.value());
                            awaitExit(job);
                        }
                        assertEquals(JOB_CAPACITY, registry.backgroundActiveCount());
                        assertEquals(JOB_CAPACITY, registry.reapBackgroundJobs());
                        assertEquals(0, registry.backgroundActiveCount());
                        assertEquals(baseline + PARTITIONS * SNAPSHOT_BYTES, memory.reservedBytes());
                    }
                    for (int count : admitted) {
                        assertEquals(ROUNDS * JOB_CAPACITY / PARTITIONS, count);
                    }
                } finally {
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    for (var fixture : fixtures) {
                        assertTrue(registry.beginDrain(fixture.ref()));
                        assertTrue(registry.pollDrain(fixture.ref()));
                        for (long handle : fixture.handles()) {
                            assertTrue(fixture.store().destroyLocal(handle));
                        }
                        assertTrue(registry.closeStorage(fixture.ref()));
                        assertTrue(registry.unregister(fixture.ref()));
                    }
                }
                assertEquals(0, registry.backgroundActiveCount());
                assertEquals(DIRECTORY_BYTES + SNAPSHOT_BYTES, memory.reservedBytes());
            } finally {
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            assertEquals(0, memory.reservedBytes());
        }
    }
}
