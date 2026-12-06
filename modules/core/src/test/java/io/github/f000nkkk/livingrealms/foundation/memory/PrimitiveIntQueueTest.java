package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.NoSuchElementException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

final class PrimitiveIntQueueTest {

    private static final int CAPACITY = 3;
    private static final int BYTES = CAPACITY * Integer.BYTES;

    @Test
    void fifoWraparoundAndFullRejectionPreserveValues() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            var scope = new MemoryScope(budget, backend);
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var queue = PrimitiveIntQueue.allocate(arena, CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(CAPACITY, queue.capacity());
            assertEquals(BYTES, queue.byteSize());
            assertEquals(0, queue.size());
            assertTrue(queue.isEmpty());
            assertFalse(queue.isFull());
            assertThrows(NoSuchElementException.class, queue::peek);
            assertThrows(NoSuchElementException.class, queue::remove);
            assertEquals(-77, queue.pollOr(-77));
            assertTrue(queue.tryOffer(Integer.MIN_VALUE));
            assertTrue(queue.tryOffer(20));
            assertTrue(queue.tryOffer(Integer.MAX_VALUE));
            assertTrue(queue.isFull());
            assertFalse(queue.isEmpty());
            assertFalse(queue.tryOffer(99));
            assertEquals(CAPACITY, queue.size());
            assertEquals(Integer.MIN_VALUE, queue.peek());
            assertEquals(CAPACITY, queue.size());
            assertEquals(Integer.MIN_VALUE, queue.remove());
            assertFalse(queue.isFull());
            assertTrue(queue.tryOffer(40));
            assertEquals(20, queue.pollOr(-77));
            assertEquals(Integer.MAX_VALUE, queue.remove());
            assertEquals(40, queue.remove());
            assertTrue(queue.isEmpty());
            assertTrue(queue.tryOffer(51));
            assertTrue(queue.tryOffer(52));
            queue.clear();
            assertEquals(0, queue.size());
            assertEquals(-77, queue.pollOr(-77));
            assertTrue(queue.tryOffer(61));
            assertTrue(queue.tryOffer(62));
            assertTrue(queue.tryOffer(63));
            assertEquals(61, queue.remove());
            assertEquals(62, queue.remove());
            assertEquals(63, queue.remove());
            assertEquals(BYTES, budget.reservedBytes());
            scope.close();
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, queue::size);
            assertThrows(IllegalStateException.class, queue::peek);
            assertThrows(IllegalStateException.class, queue::remove);
            assertThrows(IllegalStateException.class, queue::clear);
            assertThrows(IllegalStateException.class, () -> queue.pollOr(0));
            assertThrows(IllegalStateException.class, () -> queue.tryOffer(1));
        }
    }

    @Test
    void singletonRingAndInvalidAllocation() {
        try (var scope = new MemoryScope(new MemoryBudget(Integer.BYTES))) {
            var arena = scope.allocateArena(Integer.BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertThrows(NullPointerException.class, () -> PrimitiveIntQueue.allocate(null, 1));
            assertEquals(err(new InvalidScratchRequest(0, Integer.BYTES)), PrimitiveIntQueue.allocate(arena, 0));
            assertEquals(err(new ScratchCapacityExceeded(2 * Integer.BYTES, Integer.BYTES, Integer.BYTES)),
                    PrimitiveIntQueue.allocate(arena, 2));
            assertEquals(0, arena.usedBytes());
            var queue = PrimitiveIntQueue.allocate(arena, 1).unwrapOrElse(error -> { throw new AssertionError(error); });
            for (int i = 0; i < 10; i++) {
                assertTrue(queue.tryOffer(i));
                assertFalse(queue.tryOffer(i + 1));
                assertEquals(i, queue.remove());
                assertTrue(queue.isEmpty());
            }
        }
    }

    @Test
    void foreignThreadCannotChangeQueue() throws Exception {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES), MemoryBackend.HEAP)) {
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var queue = PrimitiveIntQueue.allocate(arena, CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertTrue(queue.tryOffer(17));
            var pool = Executors.newSingleThreadExecutor();
            try {
                for (Runnable operation : java.util.List.<Runnable>of(
                        () -> queue.tryOffer(18), queue::clear, queue::remove, queue::peek, queue::size,
                        () -> queue.pollOr(0))) {
                    var future = pool.submit(operation);
                    assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                            () -> future.get(5, TimeUnit.SECONDS)).getCause());
                }
            } finally {
                pool.shutdownNow();
            }
            assertEquals(1, queue.size());
            assertEquals(17, queue.remove());
        }
    }
    @Test
    void fullCollectionCannotBypassLifetimeCheck() {
        var scope = new MemoryScope(new MemoryBudget(Integer.BYTES), MemoryBackend.HEAP);
        var arena = scope.allocateArena(Integer.BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
        var collection = PrimitiveIntQueue.allocate(arena, 1).unwrapOrElse(error -> { throw new AssertionError(error); });
        assertTrue(collection.tryOffer(1));
        scope.close();
        assertThrows(IllegalStateException.class, () -> collection.tryOffer(2));
    }

}
