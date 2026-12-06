package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.concurrent.Executors;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

final class PrimitiveIntListTest {

    private static final int CAPACITY = 4;
    private static final long BYTES = (long) CAPACITY * Integer.BYTES;

    @Test
    void orderedAndUnorderedOperationsReuseFixedStorage() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            var scope = new MemoryScope(budget, backend);
            var arena = scope.allocateArena((int) BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var list = PrimitiveIntList.allocate(arena, CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(CAPACITY, list.capacity());
            assertEquals(BYTES, list.byteSize());
            assertEquals(0, list.size());
            assertTrue(list.isEmpty());
            assertThrows(IndexOutOfBoundsException.class, list::removeLast);
            assertTrue(list.tryAdd(10));
            assertTrue(list.tryAdd(30));
            assertTrue(list.tryInsert(1, 20));
            assertTrue(list.tryInsert(3, 40));
            assertFalse(list.isEmpty());
            assertEquals(4, list.size());
            assertFalse(list.tryAdd(50));
            assertFalse(list.tryInsert(0, 50));
            for (int i = 0; i < CAPACITY; i++) {
                assertEquals(10 * (i + 1), list.get(i));
            }
            list.set(1, 21);
            assertEquals(21, list.removeAt(1));
            assertEquals(3, list.size());
            assertEquals(30, list.get(1));
            assertEquals(40, list.get(2));
            assertEquals(10, list.swapRemove(0));
            assertEquals(2, list.size());
            assertEquals(40, list.get(0));
            assertEquals(30, list.removeLast());
            assertEquals(1, list.size());
            assertEquals(40, list.removeAt(0));
            assertTrue(list.isEmpty());
            assertTrue(list.tryInsert(0, Integer.MIN_VALUE));
            assertEquals(Integer.MIN_VALUE, list.get(0));
            assertThrows(IndexOutOfBoundsException.class, () -> list.get(1));
            assertThrows(IndexOutOfBoundsException.class, () -> list.set(-1, 0));
            assertThrows(IndexOutOfBoundsException.class, () -> list.tryInsert(-1, 0));
            assertThrows(IndexOutOfBoundsException.class, () -> list.tryInsert(2, 0));
            assertThrows(IndexOutOfBoundsException.class, () -> list.swapRemove(1));
            list.clear();
            assertTrue(list.isEmpty());
            assertTrue(list.tryAdd(Integer.MAX_VALUE));
            assertEquals(Integer.MAX_VALUE, list.get(0));
            assertEquals(BYTES, budget.reservedBytes());
            scope.close();
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, list::size);
            assertThrows(IllegalStateException.class, list::clear);
            assertThrows(IllegalStateException.class, () -> list.tryAdd(1));
        }
    }

    @Test
    void allocationFailuresAndForeignAccessAreRejected() throws Exception {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES), MemoryBackend.HEAP)) {
            var arena = scope.allocateArena((int) BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertThrows(NullPointerException.class, () -> PrimitiveIntList.allocate(null, CAPACITY));
            assertEquals(err(new InvalidScratchRequest(0, Integer.BYTES)),
                    PrimitiveIntList.allocate(arena, 0));
            assertEquals(err(new ScratchCapacityExceeded((CAPACITY + 1) * Integer.BYTES,
                    Integer.BYTES, (int) BYTES)), PrimitiveIntList.allocate(arena, CAPACITY + 1));
            assertEquals(0, arena.usedBytes());
            var list = PrimitiveIntList.allocate(arena, CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            var pool = Executors.newSingleThreadExecutor();
            try {
                var future = pool.submit(() -> list.tryAdd(1));
                assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                        () -> future.get(5, TimeUnit.SECONDS)).getCause());
            } finally {
                pool.shutdownNow();
            }
            assertTrue(list.isEmpty());
        }
    }
    @Test
    void fullCollectionCannotBypassLifetimeCheck() {
        var scope = new MemoryScope(new MemoryBudget(Integer.BYTES), MemoryBackend.HEAP);
        var arena = scope.allocateArena(Integer.BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
        var collection = PrimitiveIntList.allocate(arena, 1).unwrapOrElse(error -> { throw new AssertionError(error); });
        assertTrue(collection.tryAdd(1));
        scope.close();
        assertThrows(IllegalStateException.class, () -> collection.tryAdd(2));
        assertThrows(IllegalStateException.class, () -> collection.tryInsert(0, 2));
    }

}
