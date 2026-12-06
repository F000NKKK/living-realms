package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ArenaStorageTest {

    private static final int CAPACITY = 64;
    private static final int TIMEOUT_SECONDS = 5;

    private static ArenaStorage arena(MemoryScope scope) {
        return scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    @Test
    void multipleTypesShareOneReservationAndDoNotOverlap() {
        var budget = new MemoryBudget(CAPACITY);
        var scope = new MemoryScope(budget);
        var storage = arena(scope);
        assertEquals(CAPACITY, storage.capacityBytes());
        assertEquals(0, storage.usedBytes());
        var ints = storage.allocateIntColumn(1).unwrapOrElse(error -> { throw new AssertionError(error); });
        var longs = storage.allocateLongColumn(1).unwrapOrElse(error -> { throw new AssertionError(error); });
        var floats = storage.allocateFloatColumn(2).unwrapOrElse(error -> { throw new AssertionError(error); });
        var doubles = storage.allocateDoubleColumn(2).unwrapOrElse(error -> { throw new AssertionError(error); });
        assertEquals(40, storage.usedBytes());
        assertEquals(CAPACITY, budget.reservedBytes());
        assertEquals(1, ints.length());
        assertEquals(1, longs.length());
        assertEquals(2, floats.length());
        assertEquals(2, doubles.length());
        assertEquals(Integer.BYTES, ints.byteSize());
        assertEquals(Long.BYTES, longs.byteSize());
        assertEquals(2L * Float.BYTES, floats.byteSize());
        assertEquals(2L * Double.BYTES, doubles.byteSize());
        assertEquals(0, ints.get(0));
        assertEquals(0L, longs.get(0));
        assertEquals(0.0f, floats.get(1));
        assertEquals(0.0, doubles.get(1));
        ints.set(0, Integer.MIN_VALUE);
        longs.set(0, Long.MAX_VALUE);
        floats.set(1, -3.25f);
        doubles.set(1, Double.POSITIVE_INFINITY);
        assertEquals(Integer.MIN_VALUE, ints.get(0));
        assertEquals(Long.MAX_VALUE, longs.get(0));
        assertEquals(-3.25f, floats.get(1));
        assertEquals(Double.POSITIVE_INFINITY, doubles.get(1));
        assertThrows(IndexOutOfBoundsException.class, () -> ints.get(1));
        assertThrows(IndexOutOfBoundsException.class, () -> longs.set(-1, 0));
        assertThrows(IndexOutOfBoundsException.class, () -> floats.get(2));
        assertThrows(IndexOutOfBoundsException.class, () -> doubles.set(2, 0));
        assertEquals(err(new ScratchCapacityExceeded(32, 8, 24)), storage.allocateLongColumn(4));
        assertEquals(40, storage.usedBytes());
        scope.close();
        assertEquals(0, budget.reservedBytes());
        assertThrows(IllegalStateException.class, () -> ints.get(0));
        assertThrows(IllegalStateException.class, () -> longs.get(0));
        assertThrows(IllegalStateException.class, () -> floats.get(0));
        assertThrows(IllegalStateException.class, () -> doubles.get(0));
        assertThrows(IllegalStateException.class, () -> storage.allocateIntColumn(1));
    }

    @Test
    void invalidLengthsAndBudgetFailuresAreTyped() {
        try (var scope = new MemoryScope(new MemoryBudget(CAPACITY))) {
            var storage = arena(scope);
            assertEquals(err(new InvalidScratchRequest(0, Integer.BYTES)), storage.allocateIntColumn(0));
            assertEquals(err(new InvalidScratchRequest(Integer.MAX_VALUE, Long.BYTES)),
                    storage.allocateLongColumn(Integer.MAX_VALUE));
            assertEquals(0, storage.usedBytes());
            assertEquals(err(new MemoryBudgetExceeded(1, 0)), scope.allocateArena(1));
        }
    }

    @Test
    void arenaViewsRemainThreadConfined() throws Exception {
        try (var scope = new MemoryScope(new MemoryBudget(CAPACITY))) {
            var storage = arena(scope);
            var ints = storage.allocateIntColumn(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            var pool = Executors.newSingleThreadExecutor();
            try {
                var future = pool.submit(() -> ints.get(0));
                assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                        () -> future.get(TIMEOUT_SECONDS, TimeUnit.SECONDS)).getCause());
            } finally {
                pool.shutdownNow();
                assertTrue(pool.awaitTermination(TIMEOUT_SECONDS, TimeUnit.SECONDS));
            }
        }
    }
}
