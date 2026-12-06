package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.Future;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class MemoryBudgetTest {

    private static final long CAPACITY = 1024;
    private static final int WORKERS = 8;
    private static final int REQUESTS = 32;
    private static final int TIMEOUT_SECONDS = 5;

    private static MemoryReservation acquire(MemoryBudget budget, long bytes) {
        return budget.reserve(bytes).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void accountsCapacityPeakAndIdempotentRelease() {
        var budget = new MemoryBudget(CAPACITY);
        assertEquals(CAPACITY, budget.capacityBytes());
        assertEquals(0, budget.reservedBytes());
        assertEquals(CAPACITY, budget.availableBytes());
        assertEquals(0, budget.peakBytes());
        try (var first = acquire(budget, CAPACITY / 2)) {
            assertFalse(first.isClosed());
            assertEquals(CAPACITY / 2, first.bytes());
            try (var second = acquire(budget, CAPACITY / 2)) {
                assertEquals(CAPACITY, budget.reservedBytes());
                assertEquals(0, budget.availableBytes());
                assertEquals(CAPACITY, budget.peakBytes());
                assertEquals(err(new MemoryBudgetExceeded(1, 0)), budget.reserve(1));
            }
            assertEquals(CAPACITY / 2, budget.reservedBytes());
        }
        assertEquals(0, budget.reservedBytes());
        var token = acquire(budget, 1);
        token.close();
        token.close();
        assertTrue(token.isClosed());
        assertEquals(0, budget.reservedBytes());
        assertEquals(CAPACITY, budget.peakBytes());
    }

    @Test
    void snapshotsIncludeDescendantReservationsAndAncestorPressure() {
        var root = new MemoryBudget(CAPACITY);
        var child = root.child(CAPACITY / 2);
        var sibling = root.child(CAPACITY);
        assertEquals(new MemoryBudgetSnapshot(CAPACITY, 0, CAPACITY, 0, 0), root.snapshot());
        try (var a = acquire(child, 128); var b = acquire(sibling, 768)) {
            assertEquals(new MemoryBudgetSnapshot(CAPACITY, 896, 128, 896, 2), root.snapshot());
            assertEquals(new MemoryBudgetSnapshot(512, 128, 128, 128, 1), child.snapshot());
            assertTrue(child.reserve(129).isErr());
            assertEquals(new MemoryBudgetSnapshot(CAPACITY, 896, 128, 896, 2), root.snapshot());
            a.close();
            a.close();
            assertEquals(new MemoryBudgetSnapshot(512, 0, 256, 128, 0), child.snapshot());
            assertEquals(new MemoryBudgetSnapshot(CAPACITY, 768, 256, 896, 1), root.snapshot());
        }
        assertEquals(new MemoryBudgetSnapshot(CAPACITY, 0, CAPACITY, 896, 0), root.snapshot());
        assertEquals(new MemoryBudgetSnapshot(512, 0, 512, 128, 0), child.snapshot());
    }

    @Test
    void rejectsInvalidSizesAndNeverOverflows() {
        assertThrows(IllegalArgumentException.class, () -> new MemoryBudget(-1));
        var empty = new MemoryBudget(0);
        assertEquals(err(new MemoryBudgetExceeded(1, 0)), empty.reserve(1));
        var budget = new MemoryBudget(Long.MAX_VALUE);
        for (long invalid : new long[]{Long.MIN_VALUE, -1, 0}) {
            var error = new InvalidMemorySize(invalid);
            assertEquals(err(error), budget.reserve(invalid));
            assertEquals(invalid, error.requestedBytes());
            assertSame(MemoryErrors.INVALID_SIZE, error.descriptor());
        }
        try (var full = acquire(budget, Long.MAX_VALUE)) {
            assertEquals(Long.MAX_VALUE, budget.reservedBytes());
            var error = new MemoryBudgetExceeded(Long.MAX_VALUE, 0);
            assertEquals(err(error), budget.reserve(Long.MAX_VALUE));
            assertEquals(Long.MAX_VALUE, error.requestedBytes());
            assertEquals(0, error.availableBytes());
            assertSame(MemoryErrors.BUDGET_EXCEEDED, error.descriptor());
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void exceptionInOwnedScopeReleasesAccounting() {
        var budget = new MemoryBudget(CAPACITY);
        assertThrows(IllegalStateException.class, () -> {
            try (var token = acquire(budget, CAPACITY)) {
                throw new IllegalStateException();
            }
        });
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    @Timeout(20)
    void concurrentAdmissionAndReleaseRespectCapacity() throws Exception {
        var budget = new MemoryBudget(WORKERS);
        var pool = Executors.newFixedThreadPool(WORKERS);
        var start = new CountDownLatch(1);
        try {
            var futures = new ArrayList<Future<Result<MemoryReservation, MemoryError>>>();
            for (int i = 0; i < REQUESTS; i++) {
                futures.add(pool.submit(() -> {
                    start.await();
                    return budget.reserve(1);
                }));
            }
            start.countDown();
            var tokens = new ArrayList<MemoryReservation>();
            for (var future : futures) {
                future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS).inspect(tokens::add);
            }
            assertEquals(WORKERS, tokens.size());
            assertEquals(WORKERS, budget.reservedBytes());
            assertEquals(WORKERS, budget.snapshot().activeReservations());
            var releases = new ArrayList<Future<?>>();
            for (var token : tokens) {
                releases.add(pool.submit(token::close));
                releases.add(pool.submit(token::close));
            }
            for (var future : releases) {
                future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            }
            assertEquals(0, budget.reservedBytes());
            assertEquals(WORKERS, budget.peakBytes());
            assertEquals(0, budget.snapshot().activeReservations());
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
    }
}
