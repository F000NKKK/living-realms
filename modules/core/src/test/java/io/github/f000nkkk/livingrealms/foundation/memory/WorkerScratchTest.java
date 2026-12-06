package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

final class WorkerScratchTest {

    private static final int CAPACITY = 128;

    @Test
    void reusesOneReservationAndInvalidatesViewsAfterSuccessAndFailure() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(CAPACITY);
            try (var worker = WorkerScratch.open(budget, backend, CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); })) {
                assertEquals(CAPACITY, worker.capacityBytes());
                var old = worker.run(a -> a.allocate(CAPACITY, 1)
                        .unwrapOrElse(error -> { throw new AssertionError(error); }));
                assertThrows(IllegalStateException.class, () -> old.get(0));
                var failure = new IllegalArgumentException();
                assertSame(failure, assertThrows(IllegalArgumentException.class, () -> worker.run(a -> {
                    assertEquals(0, a.usedBytes());
                    assertEquals(0, a.tryAllocateOffset(CAPACITY, 1));
                    assertThrows(IllegalStateException.class, () -> worker.run(b -> 0));
                    assertThrows(IllegalStateException.class, worker::close);
                    throw failure;
                })));
                assertEquals(0, worker.run(LinearAllocator::usedBytes).intValue());
                assertEquals(CAPACITY, budget.reservedBytes());
                assertThrows(NullPointerException.class, () -> worker.run(null));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void failedPublicationReleasesWorkerReservation() {
        var budget = new MemoryBudget(CAPACITY);
        var failure = new IllegalStateException();
        assertSame(failure, assertThrows(IllegalStateException.class, () -> WorkerScratch.open(
                budget, MemoryBackend.NATIVE, CAPACITY, (scope, allocator) -> { throw failure; })));
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void workerOwnsLifecycleAndRejectsForeignThread() throws Exception {
        var budget = new MemoryBudget(CAPACITY);
        assertEquals(err(new MemoryBudgetExceeded(CAPACITY + 1, CAPACITY)),
                WorkerScratch.open(budget, MemoryBackend.NATIVE, CAPACITY + 1));
        assertEquals(err(new InvalidMemorySize(0)), WorkerScratch.open(budget, MemoryBackend.HEAP, 0));
        var worker = WorkerScratch.open(budget, MemoryBackend.HEAP, CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var pool = Executors.newSingleThreadExecutor();
        try {
            var foreignRun = pool.submit(() -> worker.run(a -> 1));
            var foreignClose = pool.submit(worker::close);
            assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                    () -> foreignRun.get(5, TimeUnit.SECONDS)).getCause());
            assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                    () -> foreignClose.get(5, TimeUnit.SECONDS)).getCause());
        } finally {
            pool.shutdownNow();
            worker.close();
        }
        worker.close();
        assertThrows(IllegalStateException.class, () -> worker.run(a -> 0));
        assertEquals(0, budget.reservedBytes());
    }
}
