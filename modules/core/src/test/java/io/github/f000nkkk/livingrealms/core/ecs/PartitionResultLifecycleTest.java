package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.ArenaColumnType;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.SnapshotPublishStatus;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** End-to-end result ownership across successful migrations and replacement stores. */
final class PartitionResultLifecycleTest {

    private static final NamespacedId DATA = new NamespacedId("livingrealms", "data");
    private static final NamespacedId SYSTEM = new NamespacedId("livingrealms", "reduce");
    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final ParallelTaskKey KEY = new ParallelTaskKey(0, SYSTEM, 0);
    private static final int CAPACITY = 1;
    private static final int DIRECTORY_BYTES = 128;
    private static final int STORE_BYTES = 512;
    private static final int STORE_LIMIT = 4096;
    private static final int TIMEOUT_SECONDS = 10;
    private static final int VALUE = 17;
    private static final int PROPOSAL = 43;
    private static final int REPLACEMENT_VALUE = 91;

    private static ComponentTypeRegistry catalog() {
        var builder = new ComponentTypeRegistry.Builder();
        builder.register(new ComponentSchema(DATA, 1, List.of(
                new ComponentField(new NamespacedId("livingrealms", "value"), ArenaColumnType.INT))));
        return builder.build(Revision.INITIAL);
    }

    private static EcsStorage open(PartitionRegistry registry, PartitionRef ref,
            MemoryBudget memory, MemoryBackend backend, ComponentTypeRegistry catalog) {
        return registry.openStorage(ref, memory, backend, STORE_BYTES, CAPACITY, catalog, STORE_LIMIT)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static EntityRef create(EcsStorage store, ArchetypeLayout layout, int value) {
        long handle = store.tryCreateLocal(layout, CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        store.setInt(handle, 0, 0, value);
        return store.referenceLocal(handle).unwrapOrElse(() -> { throw new AssertionError(); });
    }

    private static EntityResultBatch batch(EcsStorage store, EntityRef ref) {
        return store.prepareEntityResultBatch(Revision.INITIAL, KEY.tick(), Map.of(KEY, ref));
    }

    private static void forbidden(List<EntityResultBatch.EntityResult> values) {
        throw new AssertionError("Unexpected result application");
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    private static void workerBarrier(SystemWorkerPool pool) throws Exception {
        var marker = new FutureTask<>(() -> 0);
        pool.execute(marker);
        marker.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
    }

    @Test
    void migratedTargetsAndReopenedPublishersNeverReceiveOldEntityResults() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var memory = new MemoryBudget(DIRECTORY_BYTES + 2L * STORE_LIMIT + 4L * Integer.BYTES);
            var pool = new SystemWorkerPool(1, 2);
            var started = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            var catalog = catalog();
            var layout = new ArchetypeLayout(ArchetypeSignature.of(catalog, List.of(DATA)));
            try (var scope = new MemoryScope(memory, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var source = scope.allocateIntArray(1)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, 2, 1)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var a = registry.register(A).unwrapOrElse(error -> { throw new AssertionError(error); });
                var b = registry.register(B).unwrapOrElse(error -> { throw new AssertionError(error); });
                var first = open(registry, a, memory, backend, catalog);
                var second = open(registry, b, memory, backend, catalog);
                var firstBackground = registry.openBackground(a, memory, backend, 1, pool, 1);
                var secondBackground = registry.openBackground(b, memory, backend, 1, pool, 1);
                var original = create(first, layout, VALUE);
                var occupied = create(second, layout, REPLACEMENT_VALUE);
                var live = original;
                var liveStore = first;
                boolean occupiedLive = true;
                try {
                    source.set(0, PROPOSAL);
                    assertEquals(ok(SnapshotPublishStatus.PUBLISHED),
                            firstBackground.publisher().publish(Revision.INITIAL, source));
                    source.set(0, REPLACEMENT_VALUE);
                    assertEquals(ok(SnapshotPublishStatus.PUBLISHED),
                            secondBackground.publisher().publish(Revision.INITIAL, source));
                    var oldBatch = batch(first, original);
                    var task = new ParallelIntTask(KEY, Revision.INITIAL, (length, read) -> {
                        started.countDown();
                        await(release);
                        return read.applyAsInt(0);
                    });
                    var job = registry.dispatchBackground(List.of(new PartitionWorkDistributor.Offer(a, task)), 1)
                            .getFirst().outcome().unwrapOrElse(error -> { throw new AssertionError(error); });
                    await(started);
                    assertEquals(ParallelResultAdmission.RESULT_UNAVAILABLE, oldBatch.admitJob(job));
                    // Failure to migrate cannot invalidate a live target.
                    assertEquals(err(PartitionMigrationError.DESTINATION_FULL),
                            registry.migrate(original, b, CAPACITY));
                    assertTrue(first.isLive(original));
                    assertTrue(second.destroyLocal(occupied.handle()));
                    occupiedLive = false;
                    live = registry.migrate(original, b, CAPACITY)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    liveStore = second;
                    assertTrue(registry.route(original).isNone());
                    assertEquals(b, registry.route(live).unwrapOrElse(() -> { throw new AssertionError(); }));
                    assertEquals(VALUE, second.getInt(live.handle(), 0, 0));
                    assertFalse(job.isQuiescent());
                    release.countDown();
                    assertTrue(job.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS).isSome());
                    workerBarrier(pool);
                    assertEquals(1, registry.reapBackgroundJobs());
                    assertEquals(0, registry.backgroundActiveCount());
                    assertEquals(ParallelResultAdmission.ACCEPTED, oldBatch.admitJob(job));
                    assertEquals(ParallelMergeStatus.TARGET_UNAVAILABLE, oldBatch.merge(PartitionResultLifecycleTest::forbidden));
                    var destinationBatch = batch(second, live);
                    assertEquals(ParallelResultAdmission.FOREIGN_PUBLISHER, destinationBatch.admitJob(job));
                    var destinationTask = new ParallelIntTask(KEY, Revision.INITIAL, (length, read) -> read.applyAsInt(0));
                    var destinationJob = secondBackground.jobs().trySubmit(destinationTask)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    assertTrue(destinationJob.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS).isSome());
                    workerBarrier(pool);
                    assertEquals(1, registry.reapBackgroundJobs());
                    assertEquals(ParallelResultAdmission.ACCEPTED, destinationBatch.admitJob(destinationJob));

                    // This time migrate after a valid result has already been admitted.
                    var previous = live;
                    live = registry.migrate(live, a, CAPACITY)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    liveStore = first;
                    assertEquals((int) original.handle(), (int) live.handle());
                    assertNotEquals(original, live);
                    assertTrue(registry.route(previous).isNone());
                    assertEquals(ParallelMergeStatus.TARGET_UNAVAILABLE,
                            destinationBatch.merge(PartitionResultLifecycleTest::forbidden));
                    assertEquals(ParallelMergeStatus.TARGET_UNAVAILABLE,
                            oldBatch.merge(PartitionResultLifecycleTest::forbidden));
                    assertEquals(VALUE, first.getInt(live.handle(), 0, 0));

                    // Retirement invalidates even a complete batch whose target was live at admission.
                    var next = new Revision(1);
                    source.set(0, VALUE);
                    assertEquals(ok(SnapshotPublishStatus.PUBLISHED),
                            firstBackground.publisher().publish(next, source));
                    assertEquals(1, firstBackground.publisher().reclaimReady());
                    var beforeClose = first.prepareEntityResultBatch(next, KEY.tick(), Map.of(KEY, live));
                    var currentJob = firstBackground.jobs().trySubmit(new ParallelIntTask(KEY, next,
                            (length, read) -> read.applyAsInt(0)))
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    assertTrue(currentJob.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS).isSome());
                    workerBarrier(pool);
                    assertEquals(ParallelResultAdmission.ACCEPTED, beforeClose.admitJob(currentJob));
                    assertTrue(registry.beginDrain(a));
                    assertEquals(ParallelMergeStatus.STALE_REVISION,
                            beforeClose.merge(PartitionResultLifecycleTest::forbidden));
                    assertTrue(registry.pollDrain(a));
                    assertTrue(first.destroyLocal(live.handle()));
                    live = null;
                    assertTrue(registry.closeStorage(a));
                    assertEquals(ParallelMergeStatus.STALE_REVISION,
                            beforeClose.merge(PartitionResultLifecycleTest::forbidden));

                    var reopened = open(registry, a, memory, backend, catalog);
                    liveStore = reopened;
                    var freshBackground = registry.openBackground(a, memory, backend, 1, pool, 1);
                    live = create(reopened, layout, REPLACEMENT_VALUE);
                    assertNotEquals(original.registryId(), live.registryId());
                    source.set(0, PROPOSAL);
                    assertEquals(ok(SnapshotPublishStatus.PUBLISHED),
                            freshBackground.publisher().publish(Revision.INITIAL, source));
                    var fresh = batch(reopened, live);
                    assertEquals(ParallelResultAdmission.FOREIGN_PUBLISHER, fresh.admitJob(job));
                    assertEquals(ParallelResultAdmission.FOREIGN_PUBLISHER, fresh.admitJob(currentJob));
                    assertEquals(ParallelMergeStatus.INCOMPLETE, fresh.merge(PartitionResultLifecycleTest::forbidden));
                    assertEquals(REPLACEMENT_VALUE, reopened.getInt(live.handle(), 0, 0));
                    var freshJob = freshBackground.jobs().trySubmit(destinationTask)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    assertTrue(freshJob.future().get(TIMEOUT_SECONDS, TimeUnit.SECONDS).isSome());
                    workerBarrier(pool);
                    assertEquals(ParallelResultAdmission.ACCEPTED, fresh.admitJob(freshJob));
                    var freshStore = reopened;
                    var freshRef = live;
                    assertEquals(ParallelMergeStatus.MERGED, fresh.merge(values -> {
                        assertEquals(freshRef, values.getFirst().entity());
                        freshStore.setInt(freshRef.handle(), 0, 0, (int) values.getFirst().result().value());
                    }));
                    assertEquals(PROPOSAL, reopened.getInt(live.handle(), 0, 0));
                    assertEquals(ParallelMergeStatus.ALREADY_MERGED, fresh.merge(PartitionResultLifecycleTest::forbidden));
                } finally {
                    release.countDown();
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
                    if (live != null) {
                        assertTrue(liveStore.destroyLocal(live.handle()));
                    }
                    if (occupiedLive) {
                        assertTrue(second.destroyLocal(occupied.handle()));
                    }
                    for (var ref : List.of(a, b)) {
                        if (registry.storage(ref).isSome()) {
                            assertTrue(registry.beginDrain(ref));
                            assertTrue(registry.pollDrain(ref));
                            assertTrue(registry.closeStorage(ref));
                        }
                        assertTrue(registry.unregister(ref));
                    }
                }
                assertEquals(0, registry.backgroundActiveCount());
                assertEquals(DIRECTORY_BYTES + Integer.BYTES, memory.reservedBytes());
            } finally {
                release.countDown();
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
            assertEquals(0, memory.reservedBytes());
        }
    }
}
