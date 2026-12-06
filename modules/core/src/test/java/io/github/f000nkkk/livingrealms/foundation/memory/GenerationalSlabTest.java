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

final class GenerationalSlabTest {

    private static final int CAPACITY = 3;
    private static final int RECORD_BYTES = 5;
    private static final int BYTES = CAPACITY * (2 * Integer.BYTES + Byte.BYTES + RECORD_BYTES);

    @Test
    void recordsAreIsolatedAndZeroedOnReuse() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            var scope = new MemoryScope(budget, backend);
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var slab = GenerationalSlab.allocate(arena, CAPACITY, RECORD_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(CAPACITY, slab.capacity());
            assertEquals(RECORD_BYTES, slab.recordBytes());
            assertEquals(BYTES, slab.byteSize());
            assertEquals(CAPACITY, slab.availableCount());
            assertEquals(0, slab.liveCount());
            assertEquals(0, slab.retiredCount());
            long a = slab.tryAcquire();
            long b = slab.tryAcquire();
            long c = slab.tryAcquire();
            assertEquals(CAPACITY, slab.liveCount());
            assertEquals(0, slab.availableCount());
            assertEquals(GenerationalSlots.NO_HANDLE, slab.tryAcquire());
            for (int i = 0; i < RECORD_BYTES; i++) {
                assertEquals((byte) 0, slab.getByte(a, i));
                assertEquals((byte) 0, slab.getByte(b, i));
                slab.setByte(a, i, (byte) (i + 1));
                slab.setByte(b, i, (byte) (i + 21));
                slab.setByte(c, i, (byte) (i + 41));
            }
            assertTrue(slab.release(b));
            assertFalse(slab.release(b));
            assertFalse(slab.isLive(b));
            assertThrows(IllegalArgumentException.class, () -> slab.getByte(b, 0));
            assertThrows(IllegalArgumentException.class, () -> slab.setByte(b, 0, (byte) 99));
            long reused = slab.tryAcquire();
            assertEquals((int) b, (int) reused);
            assertTrue(reused != b);
            assertTrue(slab.isLive(reused));
            for (int i = 0; i < RECORD_BYTES; i++) {
                assertEquals((byte) (i + 1), slab.getByte(a, i));
                assertEquals((byte) 0, slab.getByte(reused, i));
                assertEquals((byte) (i + 41), slab.getByte(c, i));
            }
            assertThrows(IndexOutOfBoundsException.class, () -> slab.getByte(reused, -1));
            assertThrows(IndexOutOfBoundsException.class, () -> slab.setByte(reused, RECORD_BYTES, (byte) 0));
            assertEquals(BYTES, budget.reservedBytes());
            scope.close();
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, slab::tryAcquire);
            assertThrows(IllegalStateException.class, () -> slab.getByte(a, 0));
        }
    }

    @Test
    void invalidLayoutAndExhaustionLeaveArenaUnchanged() {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES - 1))) {
            var arena = scope.allocateArena(BYTES - 1).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertThrows(NullPointerException.class, () -> GenerationalSlab.allocate(null, CAPACITY, RECORD_BYTES));
            assertEquals(err(new InvalidScratchRequest(0, Integer.BYTES)), GenerationalSlab.allocate(arena, 0, 1));
            assertEquals(err(new InvalidScratchRequest(0, Byte.BYTES)),
                    GenerationalSlab.allocate(arena, CAPACITY, 0));
            assertEquals(err(new InvalidScratchRequest(Integer.MAX_VALUE, Byte.BYTES)),
                    GenerationalSlab.allocate(arena, CAPACITY, Integer.MAX_VALUE));
            assertEquals(err(new ScratchCapacityExceeded(CAPACITY * RECORD_BYTES, Byte.BYTES,
                    CAPACITY * RECORD_BYTES - 1)), GenerationalSlab.allocate(arena, CAPACITY, RECORD_BYTES));
            assertEquals(0, arena.usedBytes());
        }
    }

    @Test
    void foreignThreadCannotReadOrWriteRecords() throws Exception {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES), MemoryBackend.HEAP)) {
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var slab = GenerationalSlab.allocate(arena, CAPACITY, RECORD_BYTES)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            long handle = slab.tryAcquire();
            slab.setByte(handle, 0, (byte) 17);
            var pool = Executors.newSingleThreadExecutor();
            try {
                for (Runnable operation : java.util.List.<Runnable>of(
                        () -> slab.getByte(handle, 0), () -> slab.setByte(handle, 0, (byte) 99),
                        () -> slab.release(handle), slab::tryAcquire)) {
                    var future = pool.submit(operation);
                    assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                            () -> future.get(5, TimeUnit.SECONDS)).getCause());
                }
            } finally {
                pool.shutdownNow();
            }
            assertEquals((byte) 17, slab.getByte(handle, 0));
            assertEquals(1, slab.liveCount());
        }
    }
}
