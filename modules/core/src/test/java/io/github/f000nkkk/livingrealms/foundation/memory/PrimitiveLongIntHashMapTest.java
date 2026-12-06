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

final class PrimitiveLongIntHashMapTest {

    private static final int SLOTS = 8;
    private static final int BYTES = SLOTS * (Long.BYTES + Integer.BYTES + Byte.BYTES);
    private static final int CAPACITY = 6;

    private static PrimitiveLongIntHashMap map(ArenaStorage arena) {
        return PrimitiveLongIntHashMap.allocate(arena, SLOTS)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void fullMapStillUpdatesAndReusesRemovedSlots() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            var scope = new MemoryScope(budget, backend);
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var map = map(arena);
            assertEquals(SLOTS, map.slotCount());
            assertEquals(CAPACITY, map.capacity());
            assertEquals(BYTES, map.byteSize());
            assertEquals(0, map.size());
            assertFalse(map.containsKey(0));
            assertEquals(-77, map.getOrDefault(0, -77));
            assertThrows(NoSuchElementException.class, () -> map.get(0));
            assertFalse(map.remove(0));
            long[] keys = {0, Long.MIN_VALUE, Long.MAX_VALUE, -1, 23, 45};
            for (int i = 0; i < keys.length; i++) {
                assertTrue(map.tryPut(keys[i], i + 100));
            }
            assertEquals(CAPACITY, map.size());
            assertFalse(map.tryPut(99, 99));
            assertTrue(map.tryPut(0, Integer.MIN_VALUE));
            assertEquals(Integer.MIN_VALUE, map.get(0));
            assertEquals(CAPACITY, map.size());
            for (int i = 1; i < keys.length; i++) {
                assertEquals(i + 100, map.get(keys[i]));
            }
            assertTrue(map.remove(Long.MIN_VALUE));
            assertFalse(map.remove(Long.MIN_VALUE));
            assertFalse(map.containsKey(Long.MIN_VALUE));
            assertTrue(map.tryPut(99, Integer.MAX_VALUE));
            assertEquals(Integer.MAX_VALUE, map.getOrDefault(99, -77));
            assertEquals(CAPACITY, map.size());
            map.clear();
            assertEquals(0, map.size());
            assertFalse(map.containsKey(99));
            assertTrue(map.tryPut(Long.MIN_VALUE, 0));
            assertTrue(map.containsKey(Long.MIN_VALUE));
            assertEquals(0, map.get(Long.MIN_VALUE));
            assertEquals(BYTES, budget.reservedBytes());
            scope.close();
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, map::size);
            assertThrows(IllegalStateException.class, () -> map.get(0));
            assertThrows(IllegalStateException.class, () -> map.tryPut(0, 0));
            assertThrows(IllegalStateException.class, map::clear);
        }
    }

    @Test
    void collisionsAndWrappedClustersSurviveEveryDeletion() {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES))) {
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var map = map(arena);
            // These fixed keys exercise both moving and leaving entries during deletion.
            for (int start = 0; start < 64; start++) {
                map.clear();
                for (int i = 0; i < CAPACITY; i++) {
                    assertTrue(map.tryPut(start + i, i + 100));
                }
                for (int removed = 0; removed < CAPACITY; removed++) {
                    assertTrue(map.remove(start + removed));
                    assertFalse(map.containsKey(start + removed));
                    for (int i = removed + 1; i < CAPACITY; i++) {
                        assertEquals(i + 100, map.get(start + i));
                    }
                }
                assertEquals(0, map.size());
            }
        }
    }

    @Test
    void invalidLayoutAndFailedBatchLeaveArenaUnchanged() {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES - 1))) {
            var arena = scope.allocateArena(BYTES - 1).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertThrows(NullPointerException.class, () -> PrimitiveLongIntHashMap.allocate(null, SLOTS));
            for (int invalid : new int[]{0, 1, 3, 1 << 28}) {
                assertEquals(err(new InvalidScratchRequest(invalid, Long.BYTES)),
                        PrimitiveLongIntHashMap.allocate(arena, invalid));
            }
            assertEquals(err(new ScratchCapacityExceeded(SLOTS, Byte.BYTES, SLOTS - 1)),
                    PrimitiveLongIntHashMap.allocate(arena, SLOTS));
            assertEquals(0, arena.usedBytes());
        }
        try (var scope = new MemoryScope(new MemoryBudget(26))) {
            var arena = scope.allocateArena(26).unwrapOrElse(error -> { throw new AssertionError(error); });
            var map = PrimitiveLongIntHashMap.allocate(arena, 2)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(1, map.capacity());
            assertTrue(map.tryPut(1, 7));
            assertFalse(map.tryPut(2, 8));
            assertTrue(map.remove(1));
            assertTrue(map.tryPut(2, 8));
            assertEquals(8, map.get(2));
        }
    }

    @Test
    void foreignThreadCannotMutateMap() throws Exception {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES), MemoryBackend.HEAP)) {
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var map = map(arena);
            assertTrue(map.tryPut(1, 10));
            var pool = Executors.newSingleThreadExecutor();
            try {
                for (Runnable operation : java.util.List.<Runnable>of(
                        () -> map.tryPut(1, 20), () -> map.remove(1), map::clear, map::size)) {
                    var future = pool.submit(operation);
                    assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                            () -> future.get(5, TimeUnit.SECONDS)).getCause());
                }
            } finally {
                pool.shutdownNow();
            }
            assertEquals(1, map.size());
            assertEquals(10, map.get(1));
        }
    }
}
