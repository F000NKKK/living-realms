package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.IntSnapshotPublisher;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end owner tick, structural playback and detached compute/merge against a serial model. */
final class SystemExecutionValidationTest {

    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final NamespacedId TAG = new NamespacedId("livingrealms", "tag");
    private static final NamespacedId UPDATE = new NamespacedId("livingrealms", "update");
    private static final NamespacedId CLASSIFY = new NamespacedId("livingrealms", "classify");
    private static final NamespacedId OBSERVE = new NamespacedId("livingrealms", "observe");
    private static final NamespacedId REDUCE = new NamespacedId("livingrealms", "reduce");
    private static final int ENTITY_COUNT = 16;
    private static final int PARTITIONS = 2;
    private static final int PARTITION_SIZE = ENTITY_COUNT / PARTITIONS;
    private static final int ROUNDS = 32;
    private static final int STORE_BYTES = 16384;
    private static final int COMMAND_BYTES = 1024;
    private static final int SNAPSHOT_BYTES = ENTITY_COUNT * Integer.BYTES;
    private static final long BUDGET_BYTES = STORE_BYTES + COMMAND_BYTES + 3L * SNAPSHOT_BYTES;
    private static final int TIMEOUT_SECONDS = 10;
    private static final int DATA_ORDINAL = 0;
    private static final int TAG_ORDINAL = 1;
    private static final int VALUE_FIELD = 0;
    private static final int FAIL_TICK = 11;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        builder.register(new ComponentSchema(TAG, 1, List.of()));
        return builder.build(Revision.INITIAL);
    }

    private static void reap(ParallelJobTracker tracker) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (tracker.activeCount() != 0 && System.nanoTime() - deadline < 0) {
            tracker.reapQuiescent();
            if (tracker.activeCount() != 0) {
                LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
            }
        }
        assertEquals(0, tracker.activeCount());
    }

    @Test
    void scheduledTicksAndDetachedResultsAgreeWithIndependentSerialState() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var catalog = catalog();
            var empty = ArchetypeSignature.of(catalog, List.of());
            var data = ArchetypeSignature.of(catalog, List.of(DATA));
            var tag = ArchetypeSignature.of(catalog, List.of(TAG));
            var update = new SystemDescriptor(UPDATE, new SystemAccess(empty, data), Set.of());
            var classify = new SystemDescriptor(CLASSIFY, new SystemAccess(data, empty), Set.of(UPDATE));
            var observe = new SystemDescriptor(OBSERVE, new SystemAccess(data, empty), Set.of(UPDATE));
            var plan = SystemExecutionPlan.build(SystemDependencyGraph.build(catalog,
                    List.of(observe, classify, update)));
            assertEquals(List.of(List.of(update), List.of(classify, observe)), plan.waves());
            var budget = new MemoryBudget(BUDGET_BYTES);
            var pool = new SystemWorkerPool(PARTITIONS, PARTITIONS);
            try (var scope = new MemoryScope(budget, backend);
                    var store = EcsStorage.open(budget, backend, STORE_BYTES, ENTITY_COUNT, catalog)
                            .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                var arena = scope.allocateArena(COMMAND_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var commands = store.allocateCommandBuffer(arena, ENTITY_COUNT)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var source = scope.allocateIntArray(ENTITY_COUNT)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var publisher = new IntSnapshotPublisher(budget, backend, 1);
                var tracker = new ParallelJobTracker(new ParallelSnapshotExecutor(publisher, pool), PARTITIONS);
                try {
                    var all = store.prepareQuery(new QuerySpecification(data, empty, empty));
                    var tagged = store.prepareQuery(new QuerySpecification(tag, empty, empty));
                    long[] handles = new long[ENTITY_COUNT];
                    int[] model = new int[ENTITY_COUNT];
                    boolean[] membership = new boolean[ENTITY_COUNT];
                    for (int i = 0; i < ENTITY_COUNT; i++) {
                        handles[i] = store.tryCreateLocal(new ArchetypeLayout(data), ENTITY_COUNT)
                                .unwrapOrElse(error -> { throw new AssertionError(error); });
                        model[i] = i - ENTITY_COUNT / 2;
                        store.setInt(handles[i], DATA_ORDINAL, VALUE_FIELD, model[i]);
                    }
                    var observed = new AtomicInteger();
                    var failure = new IllegalStateException("Injected classification failure");
                    var executor = new SequentialSystemExecutor(store, plan, Map.of(
                            UPDATE, (tick, current) -> all.forEachChunk(chunk -> {
                                for (int row = 0; row < chunk.size(); row++) {
                                    int value = chunk.getInt(row, DATA_ORDINAL, VALUE_FIELD);
                                    chunk.setInt(row, DATA_ORDINAL, VALUE_FIELD, value + 1);
                                }
                            }),
                            CLASSIFY, (tick, current) -> {
                                for (long handle : handles) {
                                    int value = current.getInt(handle, DATA_ORDINAL, VALUE_FIELD);
                                    boolean desired = (value & 1) == 0;
                                    if (desired != current.hasComponent(handle, TAG_ORDINAL)) {
                                        assertTrue(desired
                                                ? commands.tryAdd(handle, TAG_ORDINAL, ENTITY_COUNT)
                                                : commands.tryRemove(handle, TAG_ORDINAL, ENTITY_COUNT));
                                    }
                                }
                                assertThrows(IllegalStateException.class,
                                        () -> current.setInt(handles[0], DATA_ORDINAL, VALUE_FIELD, 0));
                                if (tick == FAIL_TICK) {
                                    throw failure;
                                }
                            },
                            OBSERVE, (tick, current) -> {
                                observed.incrementAndGet();
                                int count = 0;
                                for (boolean member : membership) {
                                    if (member) {
                                        count++;
                                    }
                                }
                                assertEquals(count, tagged.count());
                                assertThrows(IllegalStateException.class, () -> commands.flush(1));
                            }));
                    int successes = 0;
                    for (int round = 0; round < ROUNDS; round++) {
                        int changed = 0;
                        for (int i = 0; i < ENTITY_COUNT; i++) {
                            model[i]++;
                            if (membership[i] != ((model[i] & 1) == 0)) {
                                changed++;
                            }
                        }
                        if (round == FAIL_TICK) {
                            int tick = round;
                            assertSame(failure, assertThrows(IllegalStateException.class,
                                    () -> executor.runTickWithCommands(tick, commands)));
                        } else {
                            assertEquals(new SystemTickReport(3, new StructuralCommandReport(changed, 0, 0, 0)),
                                    executor.runTickWithCommands(round, commands));
                            successes++;
                            for (int i = 0; i < ENTITY_COUNT; i++) {
                                membership[i] = (model[i] & 1) == 0;
                            }
                        }
                        assertEquals(successes, observed.get());
                        assertEquals(0, commands.size());
                        assertEquals(ENTITY_COUNT, all.count());
                        int expectedTagged = 0;
                        for (int i = 0; i < ENTITY_COUNT; i++) {
                            assertEquals(model[i], store.getInt(handles[i], DATA_ORDINAL, VALUE_FIELD));
                            assertEquals(membership[i], store.hasComponent(handles[i], TAG_ORDINAL));
                            if (membership[i]) {
                                expectedTagged++;
                            }
                            source.set(i, store.getInt(handles[i], DATA_ORDINAL, VALUE_FIELD));
                        }
                        assertEquals(expectedTagged, tagged.count());
                        var revision = new Revision(round);
                        assertTrue(publisher.publish(revision, source).isOk());
                        assertEquals(round == 0 ? 0 : 1, publisher.reclaimReady());
                        var keys = new ArrayList<ParallelTaskKey>();
                        var jobs = new ArrayList<ParallelSnapshotJob>();
                        long[] sums = new long[PARTITIONS];
                        for (int partition = 0; partition < PARTITIONS; partition++) {
                            var key = new ParallelTaskKey(round, REDUCE, partition);
                            keys.add(key);
                            int start = partition * PARTITION_SIZE;
                            int end = start + PARTITION_SIZE;
                            for (int i = start; i < end; i++) {
                                sums[partition] += model[i];
                            }
                            jobs.add(tracker.trySubmit(new ParallelIntTask(key, revision, (length, read) -> {
                                assertEquals(ENTITY_COUNT, length);
                                long sum = 0;
                                for (int i = start; i < end; i++) {
                                    sum += read.applyAsInt(i);
                                }
                                return sum;
                            })).unwrapOrElse(error -> { throw new AssertionError(error); }));
                        }
                        var batch = new ParallelResultBatch(publisher, revision, round, keys.reversed());
                        for (var job : jobs.reversed()) {
                            var result = job.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                                    .unwrapOrElse(() -> { throw new AssertionError(); });
                            assertEquals(sums[result.key().partition()], result.value());
                            assertEquals(ParallelResultAdmission.ACCEPTED, batch.admit(result));
                        }
                        reap(tracker);
                        assertEquals(ParallelMergeStatus.MERGED, batch.merge(results -> {
                            assertEquals(keys, results.stream().map(ParallelIntResult::key).toList());
                            for (var result : results) {
                                int index = result.key().partition() * PARTITION_SIZE;
                                // A bounded reduction influences the next tick without risking integer overflow.
                                int delta = (int) Math.floorMod(result.value(), 3L);
                                store.setInt(handles[index], DATA_ORDINAL, VALUE_FIELD,
                                        store.getInt(handles[index], DATA_ORDINAL, VALUE_FIELD) + delta);
                            }
                        }));
                        for (int partition = 0; partition < PARTITIONS; partition++) {
                            int index = partition * PARTITION_SIZE;
                            model[index] += (int) Math.floorMod(sums[partition], 3L);
                        }
                        for (int i = 0; i < ENTITY_COUNT; i++) {
                            assertEquals(model[i], store.getInt(handles[i], DATA_ORDINAL, VALUE_FIELD));
                        }
                        assertEquals(ParallelMergeStatus.ALREADY_MERGED, batch.merge(results -> {
                            throw new AssertionError("Replayed merge");
                        }));
                        assertEquals(STORE_BYTES + COMMAND_BYTES + 2L * SNAPSHOT_BYTES, budget.reservedBytes());
                    }
                    assertEquals(ROUNDS - 1, successes);
                    for (long handle : handles) {
                        assertTrue(store.destroyLocal(handle));
                        assertFalse(store.isLiveLocal(handle));
                    }
                    assertEquals(0, all.count());
                    assertEquals(0, tagged.count());
                } finally {
                    tracker.stop();
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    tracker.reapQuiescent();
                    publisher.retire();
                    publisher.reclaimReady();
                }
                assertTrue(tracker.isDrained());
                assertTrue(publisher.isDrained());
                assertEquals(STORE_BYTES + COMMAND_BYTES + SNAPSHOT_BYTES, budget.reservedBytes());
            } finally {
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
