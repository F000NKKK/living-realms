package io.github.f000nkkk.livingrealms.foundation.memory;

import java.lang.foreign.Arena;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class LinearAllocatorTest {

    private static final int CAPACITY = 128;
    private static final int TIMEOUT_SECONDS = 5;

    private static LinearAllocator scratch(MemoryScope scope) {
        return scope.allocateScratch(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static ScratchBlock block(LinearAllocator allocator, int bytes, int alignment) {
        return allocator.allocate(bytes, alignment).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void alignedBlocksNeverOverlapAndResetInvalidatesOldViews() {
        var budget = new MemoryBudget(CAPACITY);
        var scope = new MemoryScope(budget, MemoryBackend.HEAP);
        var allocator = scratch(scope);
        assertEquals(CAPACITY, allocator.capacityBytes());
        assertEquals(0, allocator.usedBytes());
        assertEquals(CAPACITY, budget.reservedBytes());
        var a = block(allocator, 3, 1);
        var b = block(allocator, 8, 8);
        var c = block(allocator, 64, LinearAllocator.MAX_ALIGNMENT);
        assertEquals(0, a.offset());
        assertEquals(8, b.offset());
        assertEquals(64, c.offset());
        assertEquals(64, c.length());
        assertEquals(CAPACITY, allocator.usedBytes());
        a.set(0, (byte) 11);
        b.set(0, (byte) 22);
        c.set(63, (byte) 33);
        assertEquals((byte) 11, a.get(0));
        assertEquals((byte) 22, b.get(0));
        assertEquals((byte) 33, c.get(63));
        assertThrows(IndexOutOfBoundsException.class, () -> a.get(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> a.get(a.length()));
        assertThrows(IndexOutOfBoundsException.class, () -> a.set(a.length(), (byte) 0));
        assertEquals(err(new ScratchCapacityExceeded(1, 1, 0)), allocator.allocate(1, 1));
        allocator.reset();
        assertEquals(0, allocator.usedBytes());
        assertThrows(IllegalStateException.class, () -> a.get(0));
        assertThrows(IllegalStateException.class, () -> a.set(0, (byte) 0));
        var fresh = block(allocator, CAPACITY, 1);
        assertEquals(0, fresh.offset());
        fresh.set(0, (byte) 44);
        assertEquals((byte) 44, fresh.get(0));
        assertEquals(CAPACITY, budget.reservedBytes());
        scope.close();
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> fresh.get(0));
        assertThrows(IllegalStateException.class, allocator::reset);
        assertThrows(IllegalStateException.class, allocator::usedBytes);
        assertThrows(IllegalStateException.class, () -> allocator.allocate(1, 1));
    }

    @Test
    void invalidRequestsAndPaddingFailuresDoNotAdvanceCursor() {
        try (var scope = new MemoryScope(new MemoryBudget(CAPACITY))) {
            var allocator = scratch(scope);
            for (int[] invalid : new int[][]{{0, 1}, {-1, 1}, {1, 0}, {1, -1}, {1, 3},
                    {1, LinearAllocator.MAX_ALIGNMENT * 2}}) {
                var error = new InvalidScratchRequest(invalid[0], invalid[1]);
                assertEquals(err(error), allocator.allocate(invalid[0], invalid[1]));
                assertEquals(invalid[0], error.bytes());
                assertEquals(invalid[1], error.alignment());
                assertSame(MemoryErrors.INVALID_SCRATCH_REQUEST, error.descriptor());
                assertEquals(0, allocator.usedBytes());
            }
            block(allocator, 65, 1);
            var error = new ScratchCapacityExceeded(1, 64, 63);
            assertEquals(err(error), allocator.allocate(1, 64));
            assertEquals(1, error.bytes());
            assertEquals(64, error.alignment());
            assertEquals(63, error.remainingBytes());
            assertSame(MemoryErrors.SCRATCH_CAPACITY_EXCEEDED, error.descriptor());
            assertEquals(65, allocator.usedBytes());
            assertTrue(allocator.allocate(63, 1).isOk());
            assertEquals(CAPACITY, allocator.usedBytes());
        }
    }

    @Test
    void reservationAndArenaRollbackOnInjectedFailures() {
        var budget = new MemoryBudget(CAPACITY);
        try (var scope = new MemoryScope(budget)) {
            assertEquals(err(new InvalidMemorySize(0)), scope.allocateScratch(0));
            assertEquals(err(new MemoryBudgetExceeded(CAPACITY + 1, CAPACITY)), scope.allocateScratch(CAPACITY + 1));
            var defect = new IllegalStateException();
            var captured = new AtomicReference<Arena>();
            assertSame(defect, assertThrows(IllegalStateException.class, () -> scope.allocateScratch(CAPACITY,
                    count -> new LinearAllocator(count, (arena, bytes) -> {
                        captured.set(arena);
                        throw defect;
                    }))));
            assertFalse(captured.get().scope().isAlive());
            assertEquals(0, budget.reservedBytes());
            assertThrows(NullPointerException.class, () -> scope.allocateScratch(CAPACITY, count -> null));
            assertEquals(0, budget.reservedBytes());
            assertThrows(NullPointerException.class, () -> scope.allocateScratch(CAPACITY, null));
            scratch(scope);
        }
        assertEquals(0, budget.reservedBytes());
    }

    @Test
    void registrationFailureClosesAllocationBeforeReturningBudget() {
        var budget = new MemoryBudget(CAPACITY);
        var scope = new MemoryScope(budget);
        var allocator = new LinearAllocator(CAPACITY);
        assertThrows(IllegalStateException.class, () -> scope.allocateScratch(CAPACITY, count -> {
            scope.close();
            return allocator;
        }));
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalStateException.class, allocator::usedBytes);
        assertThrows(IllegalStateException.class, () -> scope.allocateScratch(CAPACITY));
    }

    @Test
    void cleanupFailureIsSuppressedAndRetainsAccounting() {
        var budget = new MemoryBudget(CAPACITY);
        var scope = new MemoryScope(budget);
        var allocator = new LinearAllocator(CAPACITY);
        allocator.closeOwned();
        var error = assertThrows(IllegalStateException.class, () -> scope.allocateScratch(CAPACITY, count -> {
            scope.close();
            return allocator;
        }));
        assertEquals(1, error.getSuppressed().length);
        assertEquals(CAPACITY, budget.reservedBytes());
    }

    @Test
    void scratchIsConfinedToOwnerThread() throws Exception {
        try (var scope = new MemoryScope(new MemoryBudget(CAPACITY))) {
            var allocator = scratch(scope);
            var block = block(allocator, 1, 1);
            var pool = Executors.newSingleThreadExecutor();
            try {
                var future = pool.submit(() -> block.get(0));
                assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                        () -> future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).getCause());
                var reset = pool.submit(allocator::reset);
                assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                        () -> reset.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).getCause());
                assertEquals(1, allocator.usedBytes());
            } finally {
                pool.shutdownNow();
                assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
        }
    }
}
