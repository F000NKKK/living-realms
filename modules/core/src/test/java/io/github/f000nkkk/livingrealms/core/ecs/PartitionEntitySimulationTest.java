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
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.SnapshotPublishStatus;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Full tick, publication, admission and entity merge compared with a scalar model. */
final class PartitionEntitySimulationTest {

    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final NamespacedId UPDATE = new NamespacedId("livingrealms", "update");
    private static final NamespacedId REDUCE = new NamespacedId("livingrealms", "reduce");
    private static final List<NamespacedId> NAMES = List.of(
            new NamespacedId("livingrealms", "a"),
            new NamespacedId("livingrealms", "b"),
            new NamespacedId("livingrealms", "c"));
    private static final int PARTITIONS = 3;
    private static final int JOB_CAPACITY = 2;
    private static final int ENTITY_CAPACITY = 2;
    private static final int DIRECTORY_BYTES = 128;
    private static final int STORE_BYTES = 1024;
    private static final int STORE_LIMIT = 8192;
    private static final int ROUNDS = 30;
    private static final int TIMEOUT_SECONDS = 10;
    private static final long SEED = 20261206L;

    private record Partition(PartitionRef ref, EcsStorage store, PartitionBackground background,
            SequentialSystemExecutor executor) {}

    private record Pending(int partition, int citizen, EntityResultBatch batch, long expected) {}

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        return builder.build(Revision.INITIAL);
    }

    private static Partition open(PartitionRegistry registry, MemoryBudget memory,
            MemoryBackend backend, ComponentTypeRegistry catalog, SystemWorkerPool pool, int index) {
        var ref = registry.register(NAMES.get(index)).unwrapOrElse(error -> { throw new AssertionError(error); });
        var store = registry.openStorage(ref, memory, backend, STORE_BYTES, ENTITY_CAPACITY, catalog, STORE_LIMIT)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var empty = ArchetypeSignature.of(catalog, List.of());
        var data = ArchetypeSignature.of(catalog, List.of(DATA));
        var query = store.prepareQuery(new QuerySpecification(data, empty, empty));
        var descriptor = new SystemDescriptor(UPDATE, new SystemAccess(data, data), Set.of());
        var plan = SystemExecutionPlan.build(SystemDependencyGraph.build(catalog, List.of(descriptor)));
        var executor = new SequentialSystemExecutor(store, plan, Map.of(UPDATE, (tick, current) ->
                query.forEachChunk(chunk -> {
                    for (int row = 0; row < chunk.size(); row++) {
                        chunk.setInt(row, 0, 0, chunk.getInt(row, 0, 0) + index + 1);
                    }
                })));
        return new Partition(ref, store, registry.openBackground(ref, memory, backend, 1, pool, JOB_CAPACITY),
                executor);
    }

    private static void forbidden(List<EntityResultBatch.EntityResult> values) {
        throw new AssertionError("Unexpected merge");
    }

    private static void awaitExit(ParallelSnapshotJob job) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
        while (!job.isQuiescent() && System.nanoTime() - deadline < 0) {
            LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(1));
        }
        assertTrue(job.isQuiescent());
    }

    private static void verify(PartitionRegistry registry, List<Partition> partitions,
            EntityRef[] refs, int[] locations, int[] model) {
        var sizes = new int[PARTITIONS];
        for (int citizen = 0; citizen < refs.length; citizen++) {
            var partition = partitions.get(locations[citizen]);
            assertEquals(partition.ref(), registry.route(refs[citizen])
                    .unwrapOrElse(() -> { throw new AssertionError(); }));
            assertEquals(model[citizen], partition.store().getInt(refs[citizen].handle(), 0, 0));
            sizes[locations[citizen]]++;
        }
        for (int index = 0; index < PARTITIONS; index++) {
            assertEquals(sizes[index], partitions.get(index).store().size());
        }
    }

    @Test
    void partitionTicksAndEntityResultsPreserveSerialStateThroughRepeatedMigrations() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var random = new Random(SEED);
            var memory = new MemoryBudget(DIRECTORY_BYTES + PARTITIONS * STORE_LIMIT
                    + (PARTITIONS + 2L) * Integer.BYTES);
            var pool = new SystemWorkerPool(JOB_CAPACITY, JOB_CAPACITY);
            try (var scope = new MemoryScope(memory, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var source = scope.allocateIntArray(1).unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, PARTITIONS, JOB_CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var catalog = catalog();
                var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA)));
                var partitions = new ArrayList<Partition>();
                var refs = new EntityRef[PARTITIONS];
                var locations = new int[PARTITIONS];
                var model = new int[PARTITIONS];
                int applied = 0;
                int rejected = 0;
                try {
                    for (int index = 0; index < PARTITIONS; index++) {
                        var partition = open(registry, memory, backend, catalog, pool, index);
                        partitions.add(partition);
                        long handle = partition.store().tryCreateLocal(layout, ENTITY_CAPACITY)
                                .unwrapOrElse(error -> { throw new AssertionError(error); });
                        refs[index] = partition.store().referenceLocal(handle)
                                .unwrapOrElse(() -> { throw new AssertionError(); });
                        locations[index] = index;
                        model[index] = index;
                        partition.store().setInt(handle, 0, 0, index);
                    }
                    verify(registry, partitions, refs, locations, model);
                    for (int round = 0; round < ROUNDS; round++) {
                        var revision = new Revision(2L * round);
                        var offers = new ArrayList<PartitionWorkDistributor.Offer>();
                        var pending = new ArrayList<Pending>();
                        for (int index = 0; index < PARTITIONS; index++) {
                            var partition = partitions.get(index);
                            assertEquals(1, partition.executor().runTick(round));
                            for (int citizen = 0; citizen < refs.length; citizen++) {
                                if (locations[citizen] == index) {
                                    model[citizen] += index + 1;
                                }
                            }
                            int target = -1;
                            for (int citizen = 0; citizen < refs.length; citizen++) {
                                if (locations[citizen] == index) {
                                    target = citizen;
                                    break;
                                }
                            }
                            if (target < 0) {
                                continue;
                            }
                            source.set(0, partition.store().getInt(refs[target].handle(), 0, 0));
                            assertEquals(ok(SnapshotPublishStatus.PUBLISHED),
                                    partition.background().publisher().publish(revision, source));
                            partition.background().publisher().reclaimReady();
                            var key = new ParallelTaskKey(round, REDUCE, index);
                            var batch = partition.store().prepareEntityResultBatch(revision, round,
                                    Map.of(key, refs[target]));
                            offers.add(new PartitionWorkDistributor.Offer(partition.ref(),
                                    new ParallelIntTask(key, revision, (length, read) -> read.applyAsInt(0) + 1L)));
                            pending.add(new Pending(index, target, batch, model[target] + 1L));
                        }
                        verify(registry, partitions, refs, locations, model);
                        Collections.shuffle(offers, random);
                        var dispatched = registry.dispatchBackground(offers, JOB_CAPACITY);
                        assertEquals(JOB_CAPACITY, dispatched.size());
                        assertEquals(JOB_CAPACITY, registry.backgroundActiveCount());
                        var selected = new ArrayList<Pending>();
                        for (var dispatch : dispatched.reversed()) {
                            var job = dispatch.outcome().unwrapOrElse(error -> { throw new AssertionError(error); });
                            var entry = pending.stream().filter(value -> value.partition() == job.key().partition())
                                    .findFirst().orElseThrow();
                            var result = job.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS)
                                    .unwrapOrElse(() -> { throw new AssertionError(); });
                            assertEquals(entry.expected(), result.value());
                            assertEquals(ParallelResultAdmission.ACCEPTED, entry.batch().admitJob(job));
                            assertEquals(ParallelResultAdmission.DUPLICATE, entry.batch().admitJob(job));
                            for (var other : pending) {
                                if (other != entry) {
                                    assertEquals(ParallelResultAdmission.FOREIGN_PUBLISHER, other.batch().admitJob(job));
                                }
                            }
                            awaitExit(job);
                            selected.add(entry);
                        }
                        assertEquals(JOB_CAPACITY, registry.reapBackgroundJobs());
                        assertEquals(0, registry.backgroundActiveCount());

                        var first = selected.getFirst();
                        var second = selected.getLast();
                        int mode = round % 3;
                        if (mode == 0) {
                            // Move a selected citizen after admission, then restore balanced occupancy
                            // by swapping another citizen back after all merge checks.
                            int citizen = first.citizen();
                            int from = locations[citizen];
                            int to = second.partition();
                            var old = refs[citizen];
                            refs[citizen] = registry.migrate(old, partitions.get(to).ref(), ENTITY_CAPACITY)
                                    .unwrapOrElse(error -> { throw new AssertionError(error); });
                            locations[citizen] = to;
                            assertTrue(registry.route(old).isNone());
                            assertEquals(ParallelMergeStatus.TARGET_UNAVAILABLE,
                                    first.batch().merge(PartitionEntitySimulationTest::forbidden));
                            rejected++;
                            // The other batch describes only its own still-live target.
                            apply(second, partitions, refs, model);
                            applied++;
                            int swap = second.citizen();
                            refs[swap] = registry.migrate(refs[swap], partitions.get(from).ref(), ENTITY_CAPACITY)
                                    .unwrapOrElse(error -> { throw new AssertionError(error); });
                            locations[swap] = from;
                        } else if (mode == 1) {
                            var partition = partitions.get(first.partition());
                            source.set(0, model[first.citizen()]);
                            assertEquals(ok(SnapshotPublishStatus.PUBLISHED),
                                    partition.background().publisher().publish(new Revision(revision.value() + 1), source));
                            assertEquals(1, partition.background().publisher().reclaimReady());
                            assertEquals(ParallelMergeStatus.STALE_REVISION,
                                    first.batch().merge(PartitionEntitySimulationTest::forbidden));
                            rejected++;
                            apply(second, partitions, refs, model);
                            applied++;
                        } else {
                            apply(first, partitions, refs, model);
                            apply(second, partitions, refs, model);
                            applied += 2;
                        }
                        verify(registry, partitions, refs, locations, model);
                    }
                    assertEquals(ROUNDS * JOB_CAPACITY - 2 * ROUNDS / 3, applied);
                    assertEquals(2 * ROUNDS / 3, rejected);
                } finally {
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    for (int citizen = 0; citizen < refs.length; citizen++) {
                        if (refs[citizen] != null) {
                            assertTrue(partitions.get(locations[citizen]).store().destroyLocal(refs[citizen].handle()));
                        }
                    }
                    for (var partition : partitions) {
                        assertTrue(registry.beginDrain(partition.ref()));
                        assertTrue(registry.pollDrain(partition.ref()));
                        assertTrue(registry.closeStorage(partition.ref()));
                        assertTrue(registry.unregister(partition.ref()));
                    }
                }
                assertEquals(0, registry.backgroundActiveCount());
                assertEquals(DIRECTORY_BYTES + Integer.BYTES, memory.reservedBytes());
            } finally {
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            assertEquals(0, memory.reservedBytes());
        }
    }

    private static void apply(Pending pending, List<Partition> partitions, EntityRef[] refs, int[] model) {
        assertEquals(ParallelMergeStatus.MERGED, pending.batch().merge(values -> {
            assertEquals(1, values.size());
            var result = values.getFirst();
            assertEquals(refs[pending.citizen()], result.entity());
            assertEquals(pending.expected(), result.result().value());
            partitions.get(pending.partition()).store().setInt(result.entity().handle(), 0, 0,
                    (int) result.result().value());
        }));
        model[pending.citizen()]++;
        assertEquals(ParallelMergeStatus.ALREADY_MERGED,
                pending.batch().merge(PartitionEntitySimulationTest::forbidden));
    }
}
