package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutionException;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

final class SharedIntSnapshotTest {

    private static final int LENGTH = 4;
    private static final int BYTES = LENGTH * Integer.BYTES;

    @Test
    void retirementPreservesReadersAndBudgetUntilQuiescence() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            try (var sourceScope = new MemoryScope(new MemoryBudget(BYTES), backend)) {
                var source = sourceScope.allocateIntArray(LENGTH)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                source.set(0, Integer.MIN_VALUE);
                source.set(3, Integer.MAX_VALUE);
                var snapshot = SharedIntSnapshot.copyOf(budget, backend, source)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(LENGTH, snapshot.length());
                assertEquals(BYTES, snapshot.byteSize());
                assertEquals(SharedSnapshotState.OPEN, snapshot.state());
                assertFalse(snapshot.tryReclaim());
                var a = snapshot.tryBorrow().unwrapOrElse(() -> { throw new AssertionError(); });
                var b = snapshot.tryBorrow().unwrapOrElse(() -> { throw new AssertionError(); });
                assertEquals(2, snapshot.readerCount());
                assertEquals(LENGTH, a.length());
                assertFalse(a.isClosed());
                source.set(0, 7);
                assertEquals(Integer.MIN_VALUE, a.get(0));
                assertEquals(Integer.MAX_VALUE, b.get(3));
                assertThrows(IndexOutOfBoundsException.class, () -> a.get(-1));
                assertThrows(IndexOutOfBoundsException.class, () -> b.get(LENGTH));
                snapshot.retire();
                snapshot.retire();
                assertEquals(SharedSnapshotState.RETIRED, snapshot.state());
                assertTrue(snapshot.tryBorrow().isNone());
                assertFalse(snapshot.tryReclaim());
                a.close();
                a.close();
                assertTrue(a.isClosed());
                assertThrows(IllegalStateException.class, () -> a.get(0));
                assertEquals(1, snapshot.readerCount());
                assertFalse(snapshot.tryReclaim());
                assertEquals(BYTES, budget.reservedBytes());
                assertEquals(Integer.MAX_VALUE, b.get(3));
                b.close();
                assertEquals(0, snapshot.readerCount());
                assertEquals(BYTES, budget.reservedBytes());
                assertTrue(snapshot.tryReclaim());
                assertTrue(snapshot.tryReclaim());
                snapshot.retire();
                assertEquals(SharedSnapshotState.RECLAIMED, snapshot.state());
                assertEquals(0, budget.reservedBytes());
                assertTrue(snapshot.tryBorrow().isNone());
            }
        }
    }

    @Test
    void failedCopyRollsBackReservationForBothBackends() {
        var budget = new MemoryBudget(BYTES);
        var sourceScope = new MemoryScope(new MemoryBudget(BYTES));
        var source = sourceScope.allocateIntArray(LENGTH)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        assertThrows(NullPointerException.class, () -> SharedIntSnapshot.copyOf(null, MemoryBackend.HEAP, source));
        assertThrows(NullPointerException.class, () -> SharedIntSnapshot.copyOf(budget, null, source));
        assertThrows(NullPointerException.class, () -> SharedIntSnapshot.copyOf(budget, MemoryBackend.HEAP, null));
        assertEquals(err(new MemoryBudgetExceeded(BYTES, 0)),
                SharedIntSnapshot.copyOf(new MemoryBudget(0), MemoryBackend.NATIVE, source));
        sourceScope.close();
        for (var backend : MemoryBackend.values()) {
            assertThrows(IllegalStateException.class, () -> SharedIntSnapshot.copyOf(budget, backend, source));
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void workersReadRetiredSnapshotAndOwnerReclaimsAfterLastClose() throws Exception {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            SharedIntSnapshot snapshot;
            try (var scope = new MemoryScope(new MemoryBudget(BYTES))) {
                var source = scope.allocateIntArray(LENGTH)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                source.set(2, 42);
                snapshot = SharedIntSnapshot.copyOf(budget, backend, source)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
            }
            var pool = Executors.newFixedThreadPool(3);
            var ready = new CountDownLatch(2);
            var proceed = new CountDownLatch(1);
            try {
                var tasks = new ArrayList<Future<Integer>>();
                for (int i = 0; i < 2; i++) {
                    tasks.add(pool.submit(() -> {
                        try (var lease = snapshot.tryBorrow().unwrapOrElse(() -> { throw new AssertionError(); })) {
                            ready.countDown();
                            if (!proceed.await(5, TimeUnit.SECONDS)) {
                                throw new AssertionError("Worker timeout");
                            }
                            return lease.get(2);
                        }
                    }));
                }
                assertTrue(ready.await(5, TimeUnit.SECONDS));
                var wrong = pool.submit(snapshot::retire);
                assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                        () -> wrong.get(5, TimeUnit.SECONDS)).getCause());
                var wrongReclaim = pool.submit(snapshot::tryReclaim);
                assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                        () -> wrongReclaim.get(5, TimeUnit.SECONDS)).getCause());
                snapshot.retire();
                assertFalse(snapshot.tryReclaim());
                assertEquals(2, snapshot.readerCount());
                proceed.countDown();
                for (var task : tasks) {
                    assertEquals(42, task.get(5, TimeUnit.SECONDS).intValue());
                }
                assertTrue(snapshot.tryReclaim());
                assertEquals(0, budget.reservedBytes());
            } finally {
                proceed.countDown();
                pool.shutdownNow();
            }
        }
    }
}
