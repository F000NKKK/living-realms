package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

import io.github.f000nkkk.livingrealms.foundation.identity.Revision;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

final class SnapshotJobsTest {

    private static final int BYTES = Integer.BYTES;

    @Test
    void queuedCancellationAndRejectionNeverPinMemory() {
        var budget = new MemoryBudget(2 * BYTES);
        try (var scope = new MemoryScope(new MemoryBudget(BYTES))) {
            var source = scope.allocateIntArray(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            var publisher = new IntSnapshotPublisher(budget, MemoryBackend.NATIVE, 1);
            publisher.publish(Revision.INITIAL, source);
            var queued = new AtomicReference<Runnable>();
            var task = SnapshotJobs.submitLatest(publisher, queued::set, lease -> {
                throw new AssertionError("Cancelled work must not run");
            });
            assertTrue(task.cancel(false));
            queued.get().run();
            assertThrows(CancellationException.class, task::get);
            assertThrows(RejectedExecutionException.class, () -> SnapshotJobs.submitLatest(publisher, command -> {
                throw new RejectedExecutionException();
            }, lease -> 1));
            assertThrows(NullPointerException.class, () -> SnapshotJobs.submitLatest(null, Runnable::run, lease -> 1));
            assertThrows(NullPointerException.class, () -> SnapshotJobs.submitLatest(publisher, null, lease -> 1));
            assertThrows(NullPointerException.class, () -> SnapshotJobs.submitLatest(publisher, Runnable::run, null));
            publisher.retire();
            assertEquals(1, publisher.reclaimReady());
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void executionCapturesLatestRevisionAndClosesLeaseOnSuccessOrFailure() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(2 * BYTES);
            try (var scope = new MemoryScope(new MemoryBudget(BYTES))) {
                var source = scope.allocateIntArray(1).unwrapOrElse(error -> { throw new AssertionError(error); });
                var publisher = new IntSnapshotPublisher(budget, backend, 1);
                var absent = SnapshotJobs.submitLatest(publisher, Runnable::run, lease -> 1);
                assertTrue(absent.get().isNone());
                publisher.publish(Revision.INITIAL, source);
                var queued = new AtomicReference<Runnable>();
                var captured = new AtomicReference<VersionedIntLease>();
                var task = SnapshotJobs.submitLatest(publisher, queued::set, lease -> {
                    captured.set(lease);
                    assertEquals(new Revision(1), lease.revision());
                    return lease.lease().get(0);
                });
                source.set(0, 42);
                publisher.publish(new Revision(1), source);
                assertEquals(1, publisher.reclaimReady());
                queued.get().run();
                assertEquals(42, task.get().unwrapOrElse(() -> { throw new AssertionError(); }).intValue());
                assertTrue(captured.get().lease().isClosed());
                var failed = SnapshotJobs.submitLatest(publisher, Runnable::run, lease -> {
                    captured.set(lease);
                    throw new IllegalStateException("Injected worker failure");
                });
                assertInstanceOf(IllegalStateException.class, assertThrows(ExecutionException.class,
                        failed::get).getCause());
                assertTrue(captured.get().lease().isClosed());
                FutureTask<Option<Object>> nullResult = SnapshotJobs.submitLatest(publisher, Runnable::run, lease -> null);
                assertInstanceOf(NullPointerException.class, assertThrows(ExecutionException.class,
                        nullResult::get).getCause());
                publisher.retire();
                assertEquals(1, publisher.reclaimReady());
                assertTrue(publisher.isDrained());
                assertEquals(0, budget.reservedBytes());
            }
        }
    }

    @Test
    void cancellationOfRunningWorkerDoesNotProveQuiescence() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            try (var scope = new MemoryScope(new MemoryBudget(BYTES))) {
                var source = scope.allocateIntArray(1).unwrapOrElse(error -> { throw new AssertionError(error); });
                source.set(0, 73);
                var publisher = new IntSnapshotPublisher(budget, backend, 1);
                publisher.publish(Revision.INITIAL, source);
                var started = new CountDownLatch(1);
                var interrupted = new CountDownLatch(1);
                var finish = new CountDownLatch(1);
                var observed = new AtomicReference<Integer>();
                var pool = Executors.newSingleThreadExecutor();
                try {
                    var task = SnapshotJobs.submitLatest(publisher, pool, lease -> {
                        started.countDown();
                        try {
                            finish.await();
                        } catch (InterruptedException cancellation) {
                            interrupted.countDown();
                            try {
                                finish.await();
                            } catch (InterruptedException unexpected) {
                                throw new AssertionError(unexpected);
                            }
                        }
                        int value = lease.lease().get(0);
                        observed.set(value);
                        return value;
                    });
                    assertTrue(started.await(5, TimeUnit.SECONDS));
                    assertTrue(task.cancel(true));
                    assertTrue(interrupted.await(5, TimeUnit.SECONDS));
                    assertTrue(task.isDone());
                    assertThrows(CancellationException.class, task::get);
                    publisher.retire();
                    assertEquals(0, publisher.reclaimReady());
                    assertFalse(publisher.isDrained());
                    assertEquals(BYTES, budget.reservedBytes());
                    finish.countDown();
                    // A marker on the same single worker proves the callable has exited.
                    pool.submit(() -> {}).get(5, TimeUnit.SECONDS);
                    assertEquals(73, observed.get().intValue());
                    assertEquals(1, publisher.reclaimReady());
                    assertTrue(publisher.isDrained());
                    assertEquals(0, budget.reservedBytes());
                } finally {
                    finish.countDown();
                    pool.shutdownNow();
                }
            }
        }
    }
}
