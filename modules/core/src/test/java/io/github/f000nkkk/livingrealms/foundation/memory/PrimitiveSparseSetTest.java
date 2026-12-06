package io.github.f000nkkk.livingrealms.foundation.memory;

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

final class PrimitiveSparseSetTest {

    private static final int UNIVERSE = 16;
    private static final int CAPACITY = 4;
    private static final int BYTES = (UNIVERSE + CAPACITY) * Integer.BYTES;

    private static PrimitiveSparseSet allocate(ArenaStorage arena) {
        return PrimitiveSparseSet.allocate(arena, UNIVERSE, CAPACITY)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void denseIndicesAndSwapRemovalRemainConsistent() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            var scope = new MemoryScope(budget, backend);
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var set = allocate(arena);
            assertEquals(UNIVERSE, set.universeSize());
            assertEquals(CAPACITY, set.capacity());
            assertEquals(BYTES, set.byteSize());
            assertEquals(0, set.size());
            assertEquals(PrimitiveSparseSet.ABSENT, set.indexOf(0));
            assertFalse(set.contains(15));
            assertEquals(PrimitiveSparseSet.ABSENT, set.remove(0));
            assertEquals(0, set.tryAdd(0));
            assertEquals(1, set.tryAdd(15));
            assertEquals(2, set.tryAdd(7));
            assertEquals(3, set.tryAdd(4));
            assertEquals(CAPACITY, set.size());
            assertEquals(1, set.tryAdd(15));
            assertEquals(PrimitiveSparseSet.ABSENT, set.tryAdd(8));
            assertEquals(1, set.remove(15));
            assertEquals(3, set.size());
            assertEquals(4, set.entityAt(1));
            assertEquals(1, set.indexOf(4));
            assertFalse(set.contains(15));
            assertTrue(set.contains(0));
            assertEquals(0, set.indexOf(0));
            assertEquals(2, set.remove(7));
            assertEquals(2, set.size());
            assertEquals(2, set.tryAdd(15));
            assertEquals(15, set.entityAt(2));
            assertEquals(2, set.indexOf(15));
            set.clear();
            assertEquals(0, set.size());
            for (int entity = 0; entity < UNIVERSE; entity++) {
                assertFalse(set.contains(entity));
            }
            assertEquals(0, set.tryAdd(7));
            assertEquals(1, set.tryAdd(0));
            assertEquals(1, set.indexOf(0));
            assertFalse(set.contains(4));
            assertThrows(IndexOutOfBoundsException.class, () -> set.entityAt(2));
            assertThrows(IndexOutOfBoundsException.class, () -> set.entityAt(-1));
            assertThrows(IndexOutOfBoundsException.class, () -> set.tryAdd(UNIVERSE));
            assertThrows(IndexOutOfBoundsException.class, () -> set.indexOf(-1));
            assertEquals(BYTES, budget.reservedBytes());
            scope.close();
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, set::size);
            assertThrows(IllegalStateException.class, set::clear);
            assertThrows(IllegalStateException.class, () -> set.contains(0));
            assertThrows(IllegalStateException.class, () -> set.tryAdd(1));
            assertThrows(IllegalStateException.class, () -> set.remove(0));
        }
    }

    @Test
    void invalidAndFailedLayoutsAreAtomic() {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES - 1))) {
            var arena = scope.allocateArena(BYTES - 1).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertThrows(NullPointerException.class, () -> PrimitiveSparseSet.allocate(null, UNIVERSE, CAPACITY));
            assertEquals(err(new InvalidScratchRequest(0, Integer.BYTES)),
                    PrimitiveSparseSet.allocate(arena, 0, CAPACITY));
            assertEquals(err(new InvalidScratchRequest(0, Integer.BYTES)),
                    PrimitiveSparseSet.allocate(arena, UNIVERSE, 0));
            assertEquals(err(new InvalidScratchRequest(UNIVERSE + 1, Integer.BYTES)),
                    PrimitiveSparseSet.allocate(arena, UNIVERSE, UNIVERSE + 1));
            assertEquals(err(new ScratchCapacityExceeded(CAPACITY * Integer.BYTES, Integer.BYTES,
                    CAPACITY * Integer.BYTES - 1)), PrimitiveSparseSet.allocate(arena, UNIVERSE, CAPACITY));
            assertEquals(0, arena.usedBytes());
        }
        try (var scope = new MemoryScope(new MemoryBudget(2 * Integer.BYTES))) {
            var arena = scope.allocateArena(2 * Integer.BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var singleton = PrimitiveSparseSet.allocate(arena, 1, 1)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(0, singleton.tryAdd(0));
            assertEquals(0, singleton.remove(0));
            assertFalse(singleton.contains(0));
            assertEquals(0, singleton.tryAdd(0));
        }
    }

    @Test
    void foreignThreadCannotChangeDenseSet() throws Exception {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES), MemoryBackend.HEAP)) {
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var set = allocate(arena);
            assertEquals(0, set.tryAdd(3));
            var pool = Executors.newSingleThreadExecutor();
            try {
                for (Runnable operation : java.util.List.<Runnable>of(
                        () -> set.tryAdd(2), () -> set.remove(3), set::clear, set::size)) {
                    var future = pool.submit(operation);
                    assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                            () -> future.get(5, TimeUnit.SECONDS)).getCause());
                }
            } finally {
                pool.shutdownNow();
            }
            assertEquals(1, set.size());
            assertEquals(3, set.entityAt(0));
        }
    }
}
