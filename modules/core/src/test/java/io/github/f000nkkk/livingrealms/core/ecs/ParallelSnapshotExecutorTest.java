package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.memory.IntSnapshotPublisher;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ParallelSnapshotExecutorTest {

    private static final ParallelTaskKey KEY = new ParallelTaskKey(1,
            new NamespacedId("livingrealms", "sum"), 0);
    private static final Revision NEXT = new Revision(1);
    private static final int TIMEOUT = 10;
    private static final int LENGTH = 2;
    private static final int BYTES = LENGTH * Integer.BYTES;

    private static ParallelIntTask forbidden(Revision revision) {
        return new ParallelIntTask(KEY, revision, (length, read) -> {
            throw new AssertionError("Unexpected kernel execution");
        });
    }

    @Test
    void queuedTasksDoNotPinSnapshotsAndWorkerChecksRevisionAtExecution() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(3L * BYTES);
            var pool = new SystemWorkerPool(1, 3);
            var started = new CountDownLatch(1);
            var release = new CountDownLatch(1);
            try (var scope = new MemoryScope(budget, backend)) {
                var source = scope.allocateIntArray(LENGTH)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var publisher = new IntSnapshotPublisher(budget, backend, 1);
                var executor = new ParallelSnapshotExecutor(publisher, pool);
                try {
                    assertTrue(executor.submit(forbidden(Revision.INITIAL)).get(TIMEOUT, TimeUnit.SECONDS).isNone());
                    assertTrue(publisher.publish(Revision.INITIAL, source).isOk());
                    var blocker = new FutureTask<Void>(() -> {
                        started.countDown();
                        if (!release.await(TIMEOUT, TimeUnit.SECONDS)) {
                            throw new AssertionError("Test release timed out");
                        }
                        return null;
                    });
                    pool.execute(blocker);
                    assertTrue(started.await(TIMEOUT, TimeUnit.SECONDS));
                    var stale = executor.submit(forbidden(Revision.INITIAL));
                    var cancelled = executor.submit(forbidden(NEXT));
                    assertTrue(cancelled.cancel(false));
                    var worker = new AtomicReference<Thread>();
                    var next = executor.submit(new ParallelIntTask(KEY, NEXT, (length, read) -> {
                        worker.set(Thread.currentThread());
                        assertEquals(LENGTH, length);
                        return (long) read.applyAsInt(0) + read.applyAsInt(1);
                    }));
                    assertFalse(next.isDone());
                    assertThrows(RejectedExecutionException.class, () -> executor.submit(forbidden(NEXT)));
                    source.set(0, 40);
                    source.set(1, 2);
                    assertTrue(publisher.publish(NEXT, source).isOk());
                    assertEquals(1, publisher.reclaimReady());
                    assertEquals(2L * BYTES, budget.reservedBytes());
                    release.countDown();
                    blocker.get(TIMEOUT, TimeUnit.SECONDS);
                    assertTrue(stale.get(TIMEOUT, TimeUnit.SECONDS).isNone());
                    assertThrows(CancellationException.class, cancelled::get);
                    assertEquals(new ParallelIntResult(KEY, NEXT, 42),
                            next.get(TIMEOUT, TimeUnit.SECONDS).unwrapOrElse(() -> { throw new AssertionError(); }));
                    assertNotSame(Thread.currentThread(), worker.get());
                    var failure = new IllegalStateException("Injected worker failure");
                    var failed = executor.submit(new ParallelIntTask(KEY, NEXT, (length, read) -> { throw failure; }));
                    assertSame(failure, assertThrows(ExecutionException.class,
                            () -> failed.get(TIMEOUT, TimeUnit.SECONDS)).getCause());
                    publisher.retire();
                    assertTrue(executor.submit(forbidden(NEXT)).get(TIMEOUT, TimeUnit.SECONDS).isNone());
                } finally {
                    release.countDown();
                    pool.shutdown();
                    assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
                    publisher.retire();
                    publisher.reclaimReady();
                }
                assertTrue(publisher.isDrained());
                assertEquals(BYTES, budget.reservedBytes());
                assertThrows(RejectedExecutionException.class, () -> executor.submit(forbidden(NEXT)));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void rejectsMissingDependenciesAndTasks() throws InterruptedException {
        var pool = new SystemWorkerPool(1, 1);
        var publisher = new IntSnapshotPublisher(new MemoryBudget(BYTES), MemoryBackend.HEAP, 1);
        try {
            assertThrows(NullPointerException.class, () -> new ParallelSnapshotExecutor(null, pool));
            assertThrows(NullPointerException.class, () -> new ParallelSnapshotExecutor(publisher, null));
            var executor = new ParallelSnapshotExecutor(publisher, pool);
            assertThrows(NullPointerException.class, () -> executor.submit(null));
        } finally {
            pool.shutdown();
            assertTrue(pool.awaitTermination(TIMEOUT, TimeUnit.SECONDS));
            publisher.retire();
            assertTrue(publisher.isDrained());
        }
    }
}
