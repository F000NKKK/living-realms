package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class HierarchicalBudgetTest {

    private static final long CAPACITY = 1024;
    private static final int WORKERS = 8;
    private static final int TIMEOUT_SECONDS = 5;

    private static MemoryReservation acquire(MemoryBudget budget, long bytes) {
        return budget.reserve(bytes).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void chargesAllAncestorsAndEnforcesSiblingCompetition() {
        var root = new MemoryBudget(CAPACITY);
        var world = root.child(768);
        var job = world.child(512);
        var sibling = root.child(CAPACITY);
        assertEquals(512, job.availableBytes());
        assertEquals(0, root.reservedBytes());
        try (var a = acquire(job, 512); var b = acquire(sibling, 512)) {
            assertEquals(CAPACITY, root.reservedBytes());
            assertEquals(512, world.reservedBytes());
            assertEquals(512, job.reservedBytes());
            assertEquals(512, sibling.reservedBytes());
            assertEquals(0, world.availableBytes());
            assertEquals(err(new MemoryBudgetExceeded(1, 0)), world.reserve(1));
            assertEquals(err(new MemoryBudgetExceeded(1, 0)), sibling.reserve(1));
            assertEquals(CAPACITY, root.peakBytes());
            assertEquals(512, world.peakBytes());
        }
        assertEquals(0, root.reservedBytes());
        assertEquals(0, world.reservedBytes());
        assertEquals(0, job.reservedBytes());
        assertEquals(0, sibling.reservedBytes());
        assertEquals(512, job.availableBytes());
    }

    @Test
    void localAndAncestorLimitsAreIndependentAndFailuresAtomic() {
        var root = new MemoryBudget(CAPACITY);
        var world = root.child(128);
        var job = world.child(CAPACITY);
        assertEquals(CAPACITY, job.capacityBytes());
        assertEquals(128, job.availableBytes());
        assertEquals(err(new MemoryBudgetExceeded(129, 128)), job.reserve(129));
        assertEquals(err(new InvalidMemorySize(0)), job.reserve(0));
        assertEquals(0, root.peakBytes());
        assertEquals(0, world.peakBytes());
        assertEquals(0, job.peakBytes());
        try (var token = acquire(root, 1000)) {
            assertEquals(24, job.availableBytes());
            assertEquals(err(new MemoryBudgetExceeded(25, 24)), job.reserve(25));
            assertEquals(1000, root.reservedBytes());
            assertEquals(0, world.reservedBytes());
            assertEquals(0, job.reservedBytes());
        }
        assertEquals(128, job.availableBytes());
        assertThrows(IllegalArgumentException.class, () -> root.child(-1));
        assertEquals(0, root.child(0).availableBytes());
    }

    @Test
    void maximumLongCapacityCannotOverflowAcrossTree() {
        var root = new MemoryBudget(Long.MAX_VALUE);
        var child = root.child(Long.MAX_VALUE);
        var token = acquire(child, Long.MAX_VALUE);
        assertEquals(Long.MAX_VALUE, root.reservedBytes());
        assertEquals(Long.MAX_VALUE, child.reservedBytes());
        assertEquals(err(new MemoryBudgetExceeded(1, 0)), root.reserve(1));
        token.close();
        token.close();
        assertEquals(0, root.reservedBytes());
        assertEquals(0, child.reservedBytes());
    }

    @Test
    void scopedStorageUsesNestedCeilingsAndReleasesAncestors() {
        var budget = new MemoryBudget(64);
        var scope = new MemoryScope(budget, MemoryBackend.HEAP);
        var child = scope.child(16);
        assertEquals(MemoryBackend.HEAP, child.backend());
        assertTrue(child.allocateIntArray(4).isOk());
        assertEquals(err(new MemoryBudgetExceeded(4, 0)), child.allocateIntArray(1));
        assertEquals(16, budget.reservedBytes());
        assertTrue(scope.allocateScratch(48).isOk());
        assertEquals(64, budget.reservedBytes());
        child.close();
        assertEquals(48, budget.reservedBytes());
        scope.close();
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> scope.child(16));
    }

    @Test
    @Timeout(20)
    void competingChildrenCannotOversubscribeRoot() throws Exception {
        var root = new MemoryBudget(WORKERS);
        var a = root.child(WORKERS);
        var b = root.child(WORKERS);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(WORKERS);
        try {
            var futures = new ArrayList<Future<Result<MemoryReservation, MemoryError>>>();
            for (int i = 0; i < WORKERS * 4; i++) {
                var selected = i % 2 == 0 ? a : b;
                futures.add(pool.submit(() -> {
                    start.await();
                    return selected.reserve(1);
                }));
            }
            start.countDown();
            var tokens = new ArrayList<MemoryReservation>();
            for (var future : futures) {
                future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS).inspect(tokens::add);
            }
            assertEquals(WORKERS, tokens.size());
            assertEquals(WORKERS, root.reservedBytes());
            assertEquals(WORKERS, a.reservedBytes() + b.reservedBytes());
            var releases = new ArrayList<Future<?>>();
            for (var token : tokens) {
                releases.add(pool.submit(token::close));
                releases.add(pool.submit(token::close));
            }
            for (var future : releases) {
                future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS);
            }
            for (var budget : List.of(root, a, b)) {
                assertEquals(0, budget.reservedBytes());
            }
            assertEquals(WORKERS, root.peakBytes());
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
        }
    }
}
