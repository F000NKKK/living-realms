package io.github.f000nkkk.livingrealms.core.ecs;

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

final class PartitionBackgroundTest {

    private static final NamespacedId NAME = new NamespacedId("livingrealms", "partition");
    private static final int DIRECTORY_BYTES = 128;
    private static final int STORE_BYTES = 512;
    private static final int TOTAL = 1024;
    private static final int CAPACITY = 4;
    private static final int TIMEOUT = 10;
    private static final int VALUE = 42;

    private static EcsStorage open(PartitionRegistry registry, PartitionRef ref,
            MemoryBudget budget, MemoryBackend backend, ComponentTypeRegistry catalog) {
        return registry.openStorage(ref, budget, backend, STORE_BYTES, CAPACITY, catalog, TOTAL)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void shutdownWaitsForActualWorkerExitAndIndependentLeaseWithoutStoppingSharedPool() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(DIRECTORY_BYTES + TOTAL + 2L * Integer.BYTES);
            var catalog = new ComponentTypeRegistry.Builder().build(Revision.INITIAL);
            var pool = new SystemWorkerPool(1, 2);
            var started = new CountDownLatch(1);
            var interrupted = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(DIRECTORY_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var source = scope.allocateIntArray(1)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                source.set(0, VALUE);
                var registry = PartitionRegistry.allocate(arena, 1)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var ref = registry.register(NAME).unwrapOrElse(error -> { throw new AssertionError(error); });
                assertFalse(registry.pollDrain(ref));
                assertThrows(IllegalArgumentException.class,
                        () -> registry.openBackground(ref, budget, backend, 1, pool, 2));
                var store = open(registry, ref, budget, backend, catalog);
                assertFalse(registry.pollDrain(ref));
                assertThrows(IllegalArgumentException.class,
                        () -> registry.openBackground(ref, budget, backend, 1, pool, 0));
                var background = registry.openBackground(ref, budget, backend, 1, pool, 2);
                var publisher = background.publisher();
                var jobs = background.jobs();
                assertThrows(IllegalStateException.class,
                        () -> registry.openBackground(ref, budget, backend, 1, pool, 2));
                assertThrows(IllegalStateException.class, () -> registry.closeStorage(ref));
                assertEquals(ok(SnapshotPublishStatus.PUBLISHED), publisher.publish(Revision.INITIAL, source));
                try (var lease = publisher.tryBorrow().unwrapOrElse(() -> { throw new AssertionError(); })) {
                    var task = new ParallelIntTask(new ParallelTaskKey(1, NAME, 0), Revision.INITIAL,
                            (length, read) -> {
                                started.countDown();
                                try {
                                    release.await();
                                } catch (InterruptedException cancelled) {
                                    interrupted.countDown();
                                    try {
                                        release.await();
                                    } catch (InterruptedException unexpected) {
                                        throw new AssertionError(unexpected);
                                    }
                                }
                                assertEquals(VALUE, read.applyAsInt(0));
                                return VALUE;
                            });
                    var job = jobs.trySubmit(task).unwrapOrElse(error -> { throw new AssertionError(error); });
                    assertTrue(started.await(TIMEOUT, TimeUnit.SECONDS));
                    long held = budget.reservedBytes();
                    assertTrue(registry.beginDrain(ref));
                    assertTrue(interrupted.await(TIMEOUT, TimeUnit.SECONDS));
                    assertTrue(job.future().isCancelled());
                    assertFalse(job.isQuiescent());
                    assertEquals(err(ParallelJobRejection.CLOSED), jobs.trySubmit(task));
                    assertEquals(ok(SnapshotPublishStatus.CLOSED), publisher.publish(new Revision(1), source));
                    assertTrue(publisher.tryBorrow().isNone());
                    assertFalse(registry.pollDrain(ref));
                    assertThrows(IllegalStateException.class, () -> registry.closeStorage(ref));
                    assertEquals(held, budget.reservedBytes());
                    assertThrows(IllegalStateException.class,
                            () -> registry.openBackground(ref, budget, backend, 1, pool, 2));
                    release.countDown();
                    var marker = new FutureTask<>(() -> VALUE);
                    pool.execute(marker);
                    assertEquals(VALUE, marker.get(TIMEOUT, TimeUnit.SECONDS));
                    assertTrue(job.isQuiescent());
                    assertFalse(registry.pollDrain(ref));
                    assertEquals(0, jobs.activeCount());
                    assertEquals(held, budget.reservedBytes());
                    assertThrows(IllegalStateException.class, () -> registry.closeStorage(ref));
                } finally {
                    release.countDown();
                }
                assertTrue(registry.pollDrain(ref));
                assertTrue(registry.pollDrain(ref));
                assertTrue(publisher.isDrained());
                assertTrue(registry.closeStorage(ref));
                assertFalse(registry.pollDrain(ref));
                assertEquals(DIRECTORY_BYTES + Integer.BYTES, budget.reservedBytes());
                open(registry, ref, budget, backend, catalog);
                assertTrue(registry.beginDrain(ref));
                assertTrue(registry.pollDrain(ref));
                assertTrue(registry.closeStorage(ref));
                assertTrue(registry.unregister(ref));
                assertFalse(registry.pollDrain(ref));
                assertThrows(NullPointerException.class, () -> registry.pollDrain(null));
                assertThrows(NullPointerException.class,
                        () -> registry.openBackground(null, budget, backend, 1, pool, 2));
                assertFalse(pool.isTerminated());
            } finally {
                release.countDown();
                pool.shutdown();
                assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
