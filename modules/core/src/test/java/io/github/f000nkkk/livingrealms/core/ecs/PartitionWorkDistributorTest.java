package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.concurrent.CountDownLatch;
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

final class PartitionWorkDistributorTest {

    private static final NamespacedId A = new NamespacedId("livingrealms", "a");
    private static final NamespacedId B = new NamespacedId("livingrealms", "b");
    private static final NamespacedId C = new NamespacedId("livingrealms", "c");
    private static final int CAPACITY = 3;
    private static final int DIRECTORY_BYTES = 128;
    private static final int STORE_BYTES = 512;
    private static final int TOTAL = 1024;
    private static final int TIMEOUT = 10;

    private static PartitionWorkDistributor.Offer offer(PartitionRef ref, long tick) {
        return new PartitionWorkDistributor.Offer(ref,
                new ParallelIntTask(new ParallelTaskKey(tick, A, 0), Revision.INITIAL, (length, read) -> 0));
    }

    private static PartitionRef register(PartitionRegistry registry, NamespacedId name) {
        return registry.register(name).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static void open(PartitionRegistry registry, PartitionRef ref, MemoryBudget budget,
            MemoryBackend backend, ComponentTypeRegistry catalog) {
        registry.openStorage(ref, budget, backend, STORE_BYTES, CAPACITY, catalog, TOTAL)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void rotatesAcrossOffersAndCountsRejectedAttemptsWithoutWaiting() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(DIRECTORY_BYTES + 2L * TOTAL);
            var pool = new SystemWorkerPool(1, CAPACITY);
            var release = new CountDownLatch(1);
            var started = new CountDownLatch(1);
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var registry = PartitionRegistry.allocate(arena, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var a = register(registry, A);
                var b = register(registry, B);
                var c = register(registry, C);
                var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
                open(registry, a, budget, backend, catalog);
                open(registry, b, budget, backend, catalog);
                var background = registry.openBackground(a, budget, backend, 1, pool, 1);
                var oa = offer(a, 0);
                var ob = offer(b, 0);
                var oc = offer(c, 0);
                var offers = List.of(oc, oa, ob);
                assertThrows(NullPointerException.class, () -> registry.dispatchBackground(null, 1));
                assertThrows(NullPointerException.class, () -> new PartitionWorkDistributor.Offer(null, oa.task()));
                assertThrows(NullPointerException.class, () -> new PartitionWorkDistributor.Offer(a, null));
                assertThrows(NullPointerException.class, () -> new PartitionWorkDistributor.Dispatch(null, err(ParallelJobRejection.FULL)));
                assertThrows(NullPointerException.class, () -> new PartitionWorkDistributor.Dispatch(oa, null));
                assertThrows(IllegalArgumentException.class, () -> registry.dispatchBackground(offers, -1));
                assertThrows(IllegalArgumentException.class, () -> registry.dispatchBackground(List.of(oa, ob, oc, oa), 1));
                assertThrows(IllegalArgumentException.class, () -> registry.dispatchBackground(List.of(oa, oa), 1));
                assertEquals(List.of(), registry.dispatchBackground(offers, 0));
                assertEquals(List.of(), registry.dispatchBackground(List.of(), 1));

                pool.execute(() -> {
                    started.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException failure) {
                        throw new AssertionError(failure);
                    }
                });
                assertTrue(started.await(TIMEOUT, TimeUnit.SECONDS));
                var first = registry.dispatchBackground(offers, 1);
                assertEquals(1, first.size());
                assertEquals(oa, first.getFirst().offer());
                assertTrue(first.getFirst().outcome().isOk());
                assertThrows(UnsupportedOperationException.class, () -> first.clear());
                assertEquals(1, background.jobs().activeCount());
                assertEquals(List.of(new PartitionWorkDistributor.Dispatch(ob,
                        err(ParallelJobRejection.PARTITION_UNAVAILABLE))),
                        registry.dispatchBackground(offers, 1));
                assertEquals(List.of(new PartitionWorkDistributor.Dispatch(oc,
                        err(ParallelJobRejection.PARTITION_UNAVAILABLE))),
                        registry.dispatchBackground(offers, 1));
                var next = offer(a, 1);
                assertEquals(List.of(new PartitionWorkDistributor.Dispatch(next, err(ParallelJobRejection.FULL))),
                        registry.dispatchBackground(List.of(next, ob, oc), 1));
                assertEquals(1, background.jobs().activeCount());
                assertTrue(registry.unregister(c));
                var replacement = register(registry, C);
                assertFalse(c.equals(replacement));
                assertEquals(List.of(
                        new PartitionWorkDistributor.Dispatch(ob, err(ParallelJobRejection.PARTITION_UNAVAILABLE)),
                        new PartitionWorkDistributor.Dispatch(oc, err(ParallelJobRejection.PARTITION_UNAVAILABLE))),
                        registry.dispatchBackground(List.of(oc, ob), CAPACITY));
                var second = registry.openBackground(b, budget, backend, 1, pool, 1);
                var batch = registry.dispatchBackground(List.of(ob, oa), CAPACITY);
                assertEquals(List.of(oa, ob), batch.stream().map(PartitionWorkDistributor.Dispatch::offer).toList());
                assertEquals(err(ParallelJobRejection.DUPLICATE), batch.getFirst().outcome());
                assertTrue(batch.getLast().outcome().isOk());
                assertEquals(1, second.jobs().activeCount());
                assertTrue(registry.beginDrain(a));
                assertEquals(List.of(new PartitionWorkDistributor.Dispatch(oa, err(ParallelJobRejection.CLOSED))),
                        registry.dispatchBackground(List.of(oa), 1));
                var failure = new AtomicReference<Throwable>();
                var thread = new Thread(() -> {
                    try {
                        registry.dispatchBackground(offers, 1);
                    } catch (Throwable thrown) {
                        failure.set(thrown);
                    }
                });
                thread.start();
                thread.join();
                assertInstanceOf(WrongThreadException.class, failure.get());
                release.countDown();
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
                assertEquals(List.of(new PartitionWorkDistributor.Dispatch(ob, err(ParallelJobRejection.WORKER_REJECTED))),
                        registry.dispatchBackground(List.of(ob), 1));
                assertEquals(0, second.jobs().activeCount());
                assertTrue(registry.beginDrain(b));
                assertTrue(registry.pollDrain(a));
                assertTrue(registry.pollDrain(b));
                assertTrue(registry.closeStorage(a));
                assertTrue(registry.closeStorage(b));
                assertEquals(DIRECTORY_BYTES, budget.reservedBytes());
            } finally {
                release.countDown();
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
