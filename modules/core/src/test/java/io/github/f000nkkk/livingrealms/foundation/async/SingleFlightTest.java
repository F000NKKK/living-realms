package io.github.f000nkkk.livingrealms.foundation.async;

import java.util.concurrent.CompletionException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.f000nkkk.livingrealms.foundation.types.Result;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static org.junit.jupiter.api.Assertions.*;

final class SingleFlightTest {

    @Test
    void refusesConcurrentAdmissionAndDrainsOnlyOnce() throws Exception {
        var flight = new SingleFlight<Result<Integer, String>>();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var calls = new AtomicInteger();
        assertFalse(flight.isOccupied());
        assertTrue(flight.poll().isNone());
        assertTrue(flight.await().isNone());
        try {
            assertTrue(flight.submit(() -> {
                assertTrue(Thread.currentThread().isVirtual());
                calls.incrementAndGet();
                entered.countDown();
                try {
                    assertTrue(release.await(5, TimeUnit.SECONDS));
                } catch (InterruptedException failure) {
                    throw new AssertionError(failure);
                }
                return ok(7);
            }));
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertTrue(flight.isOccupied());
            assertTrue(flight.poll().isNone());
            assertFalse(flight.submit(() -> { calls.incrementAndGet(); return ok(99); }));
        } finally {
            release.countDown();
        }
        assertTrue(flight.await().isSomeAnd(result -> result.isOkAnd(value -> value == 7)));
        assertEquals(1, calls.get());
        assertFalse(flight.isOccupied());
        assertTrue(flight.poll().isNone());
        assertTrue(flight.submit(() -> err("io")));
        assertTrue(flight.await().isSomeAnd(result -> result.isErrAnd("io"::equals)));
        assertTrue(flight.await().isNone());
    }

    @Test
    void requiredAdmissionCannotSilentlyLoseTheOperationOrReplacePendingWork() {
        var flight = new SingleFlight<Integer>();
        flight.submitRequired(() -> 7);
        // Even a completed result occupies the slot until the owner observes it.
        assertThrows(IllegalStateException.class, () -> flight.submitRequired(() -> fail("Must not execute")));
        assertTrue(flight.await().isSomeAnd(value -> value == 7));
        flight.submitRequired(() -> 13);
        assertTrue(flight.await().isSomeAnd(value -> value == 13));
        assertFalse(flight.isOccupied());
    }

    @Test
    void pollConsumesCompletedOutcomeAndExceptionalCompletionFreesSlot() throws Exception {
        var flight = new SingleFlight<Integer>();
        assertTrue(flight.submit(() -> 11));
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        var result = flight.poll();
        while (result.isNone() && System.nanoTime() < deadline) {
            Thread.yield();
            result = flight.poll();
        }
        assertTrue(result.isSomeAnd(value -> value == 11));
        assertFalse(flight.isOccupied());
        assertTrue(flight.poll().isNone());
        assertTrue(flight.submit(() -> { throw new IllegalArgumentException("fixture"); }));
        var failure = assertThrows(CompletionException.class, flight::await);
        assertInstanceOf(IllegalArgumentException.class, failure.getCause());
        assertFalse(flight.isOccupied());
        assertTrue(flight.submit(() -> null));
        assertInstanceOf(NullPointerException.class, assertThrows(CompletionException.class, flight::await).getCause());
        assertFalse(flight.isOccupied());
        assertThrows(NullPointerException.class, () -> flight.submit(null));
        assertTrue(flight.submit(() -> 13));
        assertTrue(flight.await().isSomeAnd(value -> value == 13));
    }

    @Test
    void executorRejectionLeavesSlotEmptyAndAllowsFreshAdmission() throws InterruptedException {
        var queued = new java.util.concurrent.atomic.AtomicReference<Runnable>();
        var rejection = new java.util.concurrent.RejectedExecutionException("fixture");
        var first = new java.util.concurrent.atomic.AtomicBoolean(true);
        var flight = new SingleFlight<Integer>(task -> {
            if (first.getAndSet(false)) {
                throw rejection;
            }
            queued.set(task);
        });
        assertThrows(NullPointerException.class, () -> new SingleFlight<Integer>(null));
        assertSame(rejection, assertThrows(java.util.concurrent.RejectedExecutionException.class,
                () -> flight.submit(() -> 7)));
        assertFalse(flight.isOccupied());
        assertTrue(flight.submit(() -> 13));
        assertTrue(flight.poll().isNone());
        Thread.startVirtualThread(queued.get()).join(java.time.Duration.ofSeconds(5));
        assertTrue(flight.await().isSomeAnd(value -> value == 13));
        assertFalse(flight.isOccupied());
    }

    @Test
    void foreignThreadCannotObserveOrAdmit() throws Exception {
        var flight = new SingleFlight<Integer>();
        var worker = new FutureTask<>(() -> {
            assertThrows(IllegalStateException.class, () -> flight.submit(() -> 1));
            assertThrows(IllegalStateException.class, flight::poll);
            assertThrows(IllegalStateException.class, flight::await);
            assertThrows(IllegalStateException.class, flight::isOccupied);
            return true;
        });
        new Thread(worker).start();
        assertTrue(worker.get(5, TimeUnit.SECONDS));
        assertFalse(flight.isOccupied());
    }
}
