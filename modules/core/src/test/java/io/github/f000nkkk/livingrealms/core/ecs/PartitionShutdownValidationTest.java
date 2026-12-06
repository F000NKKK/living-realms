package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import io.github.f000nkkk.livingrealms.foundation.memory.SnapshotPublishStatus;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Mixed queued, running and externally leased work must drain independently. */
final class PartitionShutdownValidationTest {

    private static final int PARTITIONS = 3;
    private static final int DIRECTORY_BYTES = 256;
    private static final int STORE_BYTES = 512;
    private static final int STORE_LIMIT = 1024;
    private static final int JOB_CAPACITY = 2;
    private static final int TIMEOUT = 10;
    private static final NamespacedId SYSTEM = new NamespacedId("livingrealms", "shutdown");

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(TIMEOUT, TimeUnit.SECONDS));
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new AssertionError(failure);
        }
    }

    private static void barrier(SystemWorkerPool pool) throws Exception {
        var marker = new FutureTask<>(() -> 0);
        pool.execute(marker);
        marker.get(TIMEOUT, TimeUnit.SECONDS);
    }

    @Test
    void drainingTwoPartitionsDoesNotReleaseEarlyOrStopTheSurvivingPartition() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(DIRECTORY_BYTES + PARTITIONS * STORE_LIMIT
                    + (PARTITIONS + 1L) * Integer.BYTES);
            var pool = new SystemWorkerPool(1, JOB_CAPACITY);
            var started = new CountDownLatch(1);
            var interrupted = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var source = scope.allocateIntArray(1).unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, PARTITIONS, JOB_CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
                var refs = new ArrayList<PartitionRef>();
                var backgrounds = new ArrayList<PartitionBackground>();
                try {
                    for (int index = 0; index < PARTITIONS; index++) {
                        var ref = registry.register(new NamespacedId("livingrealms", "p" + index))
                                .unwrapOrElse(error -> { throw new AssertionError(error); });
                        refs.add(ref);
                        registry.openStorage(ref, budget, backend, STORE_BYTES, 1, catalog, STORE_LIMIT)
                                .unwrapOrElse(error -> { throw new AssertionError(error); });
                        var background = registry.openBackground(ref, budget, backend, 1, pool, JOB_CAPACITY);
                        backgrounds.add(background);
                        source.set(0, index + 1);
                        assertEquals(ok(SnapshotPublishStatus.PUBLISHED),
                                background.publisher().publish(Revision.INITIAL, source));
                    }
                    long baseline = DIRECTORY_BYTES + PARTITIONS * STORE_BYTES + (PARTITIONS + 1L) * Integer.BYTES;
                    assertEquals(baseline, budget.reservedBytes());
                    var slow = new ParallelIntTask(new ParallelTaskKey(0, SYSTEM, 0), Revision.INITIAL, (length, read) -> {
                        started.countDown();
                        try {
                            assertTrue(release.await(TIMEOUT, TimeUnit.SECONDS));
                        } catch (InterruptedException cancellation) {
                            interrupted.countDown();
                            await(release);
                        }
                        assertEquals(1, read.applyAsInt(0));
                        return read.applyAsInt(0);
                    });
                    var queued = new ParallelIntTask(new ParallelTaskKey(0, SYSTEM, 1), Revision.INITIAL,
                            (length, read) -> { throw new AssertionError("Cancelled kernel executed"); });
                    var survivor = new ParallelIntTask(new ParallelTaskKey(0, SYSTEM, 2), Revision.INITIAL,
                            (length, read) -> read.applyAsInt(0));
                    var a = refs.get(0);
                    var b = refs.get(1);
                    var c = refs.get(2);
                    var jobA = backgrounds.get(0).jobs().trySubmit(slow)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    await(started);
                    var jobB = backgrounds.get(1).jobs().trySubmit(queued)
                            .unwrapOrElse(error -> { throw new AssertionError(error); });
                    try (var lease = backgrounds.get(1).publisher().tryBorrow()
                            .unwrapOrElse(() -> { throw new AssertionError(); })) {
                        assertTrue(registry.beginDrain(a));
                        await(interrupted);
                        assertTrue(registry.beginDrain(b));
                        assertTrue(jobA.future().isCancelled());
                        assertTrue(jobB.future().isCancelled());
                        assertFalse(jobA.isQuiescent());
                        assertFalse(jobB.isQuiescent());
                        assertEquals(JOB_CAPACITY, registry.backgroundActiveCount());
                        assertEquals(err(ParallelJobRejection.GLOBAL_FULL), backgrounds.get(2).jobs().trySubmit(survivor));
                        assertFalse(registry.pollDrain(a));
                        assertFalse(registry.pollDrain(b));
                        assertThrows(IllegalStateException.class, () -> registry.closeStorage(a));
                        assertThrows(IllegalStateException.class, () -> registry.closeStorage(b));
                        assertEquals(baseline, budget.reservedBytes());

                        release.countDown();
                        barrier(pool);
                        assertTrue(jobA.isQuiescent());
                        assertTrue(jobB.isQuiescent());
                        assertEquals(2, registry.reapBackgroundJobs());
                        assertEquals(0, registry.backgroundActiveCount());
                        assertTrue(registry.pollDrain(a));
                        assertFalse(registry.pollDrain(b));
                        assertEquals(baseline - Integer.BYTES, budget.reservedBytes());
                        assertTrue(registry.closeStorage(a));
                        assertEquals(baseline - Integer.BYTES - STORE_BYTES, budget.reservedBytes());
                        assertEquals(2, lease.lease().get(0));
                        var jobC = registry.dispatchBackground(List.of(new PartitionWorkDistributor.Offer(c, survivor)), 1)
                                .getFirst().outcome().unwrapOrElse(error -> { throw new AssertionError(error); });
                        assertEquals(3L, jobC.future().get(TIMEOUT, TimeUnit.SECONDS)
                                .unwrapOrElse(() -> { throw new AssertionError(); }).value());
                        barrier(pool);
                        assertEquals(1, registry.reapBackgroundJobs());
                        assertEquals(0, registry.backgroundActiveCount());
                        assertFalse(registry.pollDrain(b));
                    }
                    assertTrue(registry.pollDrain(b));
                    assertTrue(registry.closeStorage(b));
                    assertEquals(DIRECTORY_BYTES + STORE_BYTES + 2L * Integer.BYTES, budget.reservedBytes());
                    assertFalse(pool.isTerminated());
                } finally {
                    release.countDown();
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
                    for (var ref : registry.snapshot()) {
                        if (registry.storage(ref).isSome()) {
                            assertTrue(registry.beginDrain(ref));
                            assertTrue(registry.pollDrain(ref));
                            assertTrue(registry.closeStorage(ref));
                        }
                        assertTrue(registry.unregister(ref));
                    }
                }
                assertEquals(0, registry.backgroundActiveCount());
                assertEquals(DIRECTORY_BYTES + Integer.BYTES, budget.reservedBytes());
            } finally {
                release.countDown();
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
