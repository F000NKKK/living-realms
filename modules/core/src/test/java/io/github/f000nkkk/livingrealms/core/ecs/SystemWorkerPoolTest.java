package io.github.f000nkkk.livingrealms.core.ecs;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class SystemWorkerPoolTest {

    private static final int TIMEOUT_SECONDS = 10;

    @Test
    void rejectsInvalidLimits() {
        assertThrows(IllegalArgumentException.class, () -> new SystemWorkerPool(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new SystemWorkerPool(1, 0));
        assertThrows(IllegalArgumentException.class, () -> new SystemWorkerPool(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> new SystemWorkerPool(1, -1));
    }

    @Test
    void saturationRejectsWithoutRunningOnTheSubmittingThreadAndShutdownDrains() throws Exception {
        var pool = new SystemWorkerPool(2, 1);
        var started = new CountDownLatch(2);
        var release = new CountDownLatch(1);
        var owner = Thread.currentThread();
        var first = blockedTask(started, release);
        var second = blockedTask(started, release);
        var queued = new FutureTask<>(Thread::currentThread);
        try {
            pool.execute(first);
            pool.execute(second);
            assertTrue(started.await(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            pool.execute(queued);
            assertFalse(queued.isDone());
            assertThrows(RejectedExecutionException.class,
                    () -> pool.execute(() -> { throw new AssertionError("Rejected task ran"); }));
            assertThrows(NullPointerException.class, () -> pool.execute(null));
            pool.shutdown();
            assertFalse(pool.isTerminated());
            assertFalse(pool.awaitTermination(0, TimeUnit.NANOSECONDS));
            assertThrows(RejectedExecutionException.class, () -> pool.execute(() -> {}));
            release.countDown();
            var firstThread = first.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            var secondThread = second.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            var queuedThread = queued.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            assertNotSame(owner, firstThread);
            assertNotSame(owner, secondThread);
            assertNotSame(firstThread, secondThread);
            assertTrue(firstThread.getName().startsWith("living-realms-ecs-"));
            assertTrue(secondThread.getName().startsWith("living-realms-ecs-"));
            assertTrue(queuedThread == firstThread || queuedThread == secondThread);
            assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertTrue(pool.isTerminated());
        } finally {
            release.countDown();
            pool.shutdown();
            assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
    }

    @Test
    void taskFailureDoesNotPreventLaterAcceptedWork() throws Exception {
        var pool = new SystemWorkerPool(1, 2);
        try {
            var failed = new FutureTask<Integer>(() -> { throw new IllegalStateException("Injected failure"); });
            var next = new FutureTask<>(() -> 42);
            pool.execute(failed);
            pool.execute(next);
            var error = assertThrows(java.util.concurrent.ExecutionException.class,
                    () -> failed.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            assertTrue(error.getCause() instanceof IllegalStateException);
            assertEquals(42, next.get(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        } finally {
            pool.shutdown();
            assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
    }

    private static FutureTask<Thread> blockedTask(CountDownLatch started, CountDownLatch release) {
        return new FutureTask<>(() -> {
            started.countDown();
            if (!release.await(TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                throw new AssertionError("Test release timed out");
            }
            return Thread.currentThread();
        });
    }
}
