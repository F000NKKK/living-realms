package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.IntSnapshotPublisher;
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

final class ParallelJobTrackerTest {

    private static final int TIMEOUT = 10;
    private static final int BYTES = Integer.BYTES;
    private static final Revision NEXT = new Revision(1);
    private static final NamespacedId SYSTEM = new NamespacedId("livingrealms", "worker");

    private static ParallelIntTask task(int partition, Revision revision, IntSnapshotKernel kernel) {
        return new ParallelIntTask(new ParallelTaskKey(1, SYSTEM, partition), revision, kernel);
    }

    private static ParallelSnapshotJob submit(ParallelJobTracker tracker, ParallelIntTask task) {
        return tracker.trySubmit(task).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void cancellationRetainsSlotAndSnapshotUntilActualExit() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(3L * BYTES);
            var pool = new SystemWorkerPool(1, 2);
            var started = new CountDownLatch(1);
            var interrupted = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            try (var scope = new MemoryScope(budget, backend)) {
                var source = scope.allocateIntArray(1).unwrapOrElse(error -> { throw new AssertionError(error); });
                source.set(0, 42);
                var publisher = new IntSnapshotPublisher(budget, backend, 1);
                var tracker = new ParallelJobTracker(new ParallelSnapshotExecutor(publisher, pool), 2);
                try {
                    assertTrue(publisher.publish(Revision.INITIAL, source).isOk());
                    var oldTask = task(0, Revision.INITIAL, (length, read) -> {
                        started.countDown();
                        try {
                            release.await();
                        } catch (InterruptedException cancellation) {
                            interrupted.countDown();
                            try {
                                release.await();
                            } catch (InterruptedException unexpected) {
                                throw new AssertionError(unexpected);
                            }
                        }
                        assertEquals(42, read.applyAsInt(0));
                        return 42;
                    });
                    var old = submit(tracker, oldTask);
                    assertTrue(started.await(TIMEOUT, TimeUnit.SECONDS));
                    var newTask = task(1, NEXT, (length, read) -> read.applyAsInt(0));
                    var queued = submit(tracker, newTask);
                    assertEquals(oldTask.key(), old.key());
                    assertEquals(Revision.INITIAL, old.revision());
                    assertEquals(err(ParallelJobRejection.DUPLICATE), tracker.trySubmit(oldTask));
                    assertEquals(err(ParallelJobRejection.FULL),
                            tracker.trySubmit(task(2, NEXT, (length, read) -> 0)));
                    assertTrue(publisher.publish(NEXT, source).isOk());
                    assertEquals(1, tracker.cancelObsolete(NEXT));
                    assertTrue(interrupted.await(TIMEOUT, TimeUnit.SECONDS));
                    assertEquals(0, tracker.cancelObsolete(NEXT));
                    assertTrue(old.future().isCancelled());
                    assertThrows(CancellationException.class, old.future()::get);
                    assertFalse(old.isQuiescent());
                    assertEquals(0, tracker.reapQuiescent());
                    assertEquals(2, tracker.activeCount());
                    assertEquals(0, publisher.reclaimReady());
                    assertFalse(tracker.isDrained());
                    tracker.stop();
                    assertTrue(queued.future().isCancelled());
                    assertFalse(queued.isQuiescent());
                    assertEquals(err(ParallelJobRejection.CLOSED), tracker.trySubmit(newTask));
                    assertFalse(tracker.isDrained());
                    release.countDown();
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
                    assertTrue(old.isQuiescent());
                    assertTrue(queued.isQuiescent());
                    assertEquals(2, tracker.reapQuiescent());
                    assertEquals(0, tracker.activeCount());
                    assertTrue(tracker.isDrained());
                    assertEquals(1, publisher.reclaimReady());
                } finally {
                    release.countDown();
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
                    publisher.retire();
                    publisher.reclaimReady();
                }
                assertTrue(publisher.isDrained());
                assertEquals(BYTES, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void normalCompletionFreesSlotAndRejectedAdmissionDoesNotLeakIt() throws Exception {
        var pool = new SystemWorkerPool(1, 1);
        var publisher = new IntSnapshotPublisher(new MemoryBudget(BYTES), MemoryBackend.HEAP, 1);
        var executor = new ParallelSnapshotExecutor(publisher, pool);
        var tracker = new ParallelJobTracker(executor, 1);
        var task = task(0, NEXT, (length, read) -> 0);
        try {
            var job = submit(tracker, task);
            assertTrue(job.future().get(TIMEOUT, TimeUnit.SECONDS).isNone());
            var marker = new FutureTask<>(() -> 0);
            pool.execute(marker);
            marker.get(TIMEOUT, TimeUnit.SECONDS);
            assertTrue(job.isQuiescent());
            assertEquals(1, tracker.reapQuiescent());
            assertFalse(tracker.isDrained());
            pool.shutdown();
            assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
            assertEquals(err(ParallelJobRejection.WORKER_REJECTED), tracker.trySubmit(task));
            assertEquals(0, tracker.activeCount());
            tracker.stop();
            assertTrue(tracker.isDrained());
        } finally {
            pool.shutdown();
            assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
            publisher.retire();
        }
    }

    @Test
    void validatesConfigurationAndOwner() throws InterruptedException {
        var pool = new SystemWorkerPool(1, 1);
        var publisher = new IntSnapshotPublisher(new MemoryBudget(BYTES), MemoryBackend.HEAP, 1);
        var executor = new ParallelSnapshotExecutor(publisher, pool);
        try {
            assertThrows(NullPointerException.class, () -> new ParallelJobTracker(null, 1));
            assertThrows(IllegalArgumentException.class, () -> new ParallelJobTracker(executor, 0));
            var tracker = new ParallelJobTracker(executor, 1);
            var task = task(0, NEXT, (length, read) -> 0);
            assertThrows(NullPointerException.class, () -> tracker.trySubmit(null));
            assertThrows(NullPointerException.class, () -> tracker.cancelObsolete(null));
            for (Runnable operation : List.<Runnable>of(() -> tracker.trySubmit(task),
                    () -> tracker.cancelObsolete(NEXT), tracker::stop, tracker::reapQuiescent,
                    tracker::activeCount, tracker::isDrained)) {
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
        } finally {
            pool.shutdown();
            assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
            publisher.retire();
        }
    }
}
