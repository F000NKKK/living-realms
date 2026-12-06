package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ParallelJobBudgetTest {

    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final int DIRECTORY_BYTES = 128;
    private static final int STORE_BYTES = 512;
    private static final int TOTAL = 1024;
    private static final int CAPACITY = 3;
    private static final int TIMEOUT = 10;

    private static ParallelIntTask task(long tick) {
        return new ParallelIntTask(new ParallelTaskKey(tick, A, 0), Revision.INITIAL, (length, read) -> 0);
    }

    private static void open(PartitionRegistry registry, PartitionRef ref, MemoryBudget budget,
            MemoryBackend backend, ComponentTypeRegistry catalog) {
        registry.openStorage(ref, budget, backend, STORE_BYTES, CAPACITY, catalog, TOTAL)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void validatesAccountingAndOwner() throws InterruptedException {
        assertThrows(IllegalArgumentException.class, () -> new ParallelJobBudget(0));
        var budget = new ParallelJobBudget(2);
        assertEquals(2, budget.capacity());
        assertEquals(0, budget.activeCount());
        assertThrows(IllegalArgumentException.class, () -> budget.release(-1));
        assertThrows(IllegalArgumentException.class, () -> budget.release(1));
        assertTrue(budget.tryAcquire());
        assertTrue(budget.tryAcquire());
        assertFalse(budget.tryAcquire());
        assertEquals(2, budget.activeCount());
        budget.release(0);
        assertEquals(2, budget.activeCount());
        budget.release(1);
        assertEquals(1, budget.activeCount());
        assertTrue(budget.tryAcquire());
        budget.release(2);
        assertEquals(0, budget.activeCount());
        for (Runnable operation : List.<Runnable>of(budget::capacity, budget::activeCount,
                budget::tryAcquire, () -> budget.release(0))) {
            var failure = new AtomicReference<Throwable>();
            var thread = new Thread(() -> {
                try {
                    operation.run();
                } catch (Throwable thrown) {
                    failure.set(thrown);
                }
            });
            thread.start();
            thread.join();
            assertInstanceOf(WrongThreadException.class, failure.get());
        }
    }

    @Test
    void sharesCeilingAcrossDirectAndDistributedAdmissionUntilActualExitAndReap() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var memory = new MemoryBudget(DIRECTORY_BYTES + 2L * TOTAL);
            var pool = new SystemWorkerPool(1, CAPACITY);
            var started = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            try (var scope = new MemoryScope(memory, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertThrows(IllegalArgumentException.class, () -> PartitionRegistry.allocate(arena, 2, 0));
                var registry = PartitionRegistry.allocate(arena, 2, 1)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(1, registry.backgroundCapacity());
                assertEquals(0, registry.backgroundActiveCount());
                assertEquals(0, registry.reapBackgroundJobs());
                var a = registry.register(A).unwrapOrElse(error -> { throw new AssertionError(error); });
                var b = registry.register(B).unwrapOrElse(error -> { throw new AssertionError(error); });
                var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
                open(registry, a, memory, backend, catalog);
                open(registry, b, memory, backend, catalog);
                var first = registry.openBackground(a, memory, backend, 1, pool, 2).jobs();
                assertEquals(0, registry.reapBackgroundJobs());
                var second = registry.openBackground(b, memory, backend, 1, pool, 2).jobs();
                pool.execute(() -> {
                    started.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException failure) {
                        throw new AssertionError(failure);
                    }
                });
                assertTrue(started.await(TIMEOUT, TimeUnit.SECONDS));
                var initial = task(0);
                var job = first.trySubmit(initial).unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(1, registry.backgroundActiveCount());
                assertEquals(err(ParallelJobRejection.DUPLICATE), first.trySubmit(initial));
                assertEquals(err(ParallelJobRejection.GLOBAL_FULL), second.trySubmit(task(1)));
                var offer = new PartitionWorkDistributor.Offer(b, task(2));
                assertEquals(err(ParallelJobRejection.GLOBAL_FULL),
                        registry.dispatchBackground(List.of(offer), 1).getFirst().outcome());
                assertTrue(job.cancel());
                assertFalse(job.isQuiescent());
                assertEquals(0, registry.reapBackgroundJobs());
                assertEquals(1, registry.backgroundActiveCount());
                assertEquals(err(ParallelJobRejection.GLOBAL_FULL), second.trySubmit(task(1)));
                assertTrue(registry.beginDrain(a));
                assertFalse(registry.pollDrain(a));
                release.countDown();
                var marker = new FutureTask<>(() -> 0);
                pool.execute(marker);
                marker.get(TIMEOUT, TimeUnit.SECONDS);
                assertTrue(job.isQuiescent());
                assertEquals(1, registry.backgroundActiveCount());
                // A is not offered; the dispatcher still reaps it before admitting B.
                var accepted = registry.dispatchBackground(List.of(offer), 1).getFirst().outcome()
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(1, registry.backgroundActiveCount());
                assertEquals(0, first.activeCount());
                assertTrue(registry.pollDrain(a));
                assertTrue(registry.closeStorage(a));
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
                assertTrue(accepted.isQuiescent());
                assertEquals(1, registry.reapBackgroundJobs());
                assertEquals(0, registry.backgroundActiveCount());
                assertEquals(err(ParallelJobRejection.WORKER_REJECTED), second.trySubmit(task(3)));
                assertEquals(0, registry.backgroundActiveCount());
                assertTrue(registry.beginDrain(b));
                assertTrue(registry.pollDrain(b));
                assertTrue(registry.closeStorage(b));
                assertEquals(DIRECTORY_BYTES, memory.reservedBytes());
            } finally {
                release.countDown();
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
            }
            assertEquals(0, memory.reservedBytes());
        }
    }
}
