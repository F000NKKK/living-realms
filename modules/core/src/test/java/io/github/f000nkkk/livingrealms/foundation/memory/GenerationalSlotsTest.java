package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import io.github.f000nkkk.livingrealms.foundation.identity.EntityHandle;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

final class GenerationalSlotsTest {

    private static final int CAPACITY = 3;
    private static final int BYTES = CAPACITY * (Integer.BYTES * 2 + Byte.BYTES);

    @Test
    void reuseChangesGenerationAndRejectsStaleHandles() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(BYTES);
            var scope = new MemoryScope(budget, backend);
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var slots = GenerationalSlots.allocate(arena, CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(CAPACITY, slots.capacity());
            assertEquals(BYTES, slots.byteSize());
            assertEquals(0, slots.liveCount());
            assertEquals(0, slots.retiredCount());
            assertEquals(CAPACITY, slots.availableCount());
            assertFalse(slots.isLive(0L));
            long a = slots.tryAcquire();
            long b = slots.tryAcquire();
            long c = slots.tryAcquire();
            assertEquals(new EntityHandle(0, 0).packed(), a);
            assertEquals(new EntityHandle(1, 0).packed(), b);
            assertEquals(new EntityHandle(2, 0).packed(), c);
            assertEquals(CAPACITY, slots.liveCount());
            assertEquals(0, slots.availableCount());
            assertEquals(GenerationalSlots.NO_HANDLE, slots.tryAcquire());
            assertEquals(new EntityHandle(1, 0), slots.requireLive(b));
            assertTrue(slots.isLive(new EntityHandle(1, 0)));
            assertTrue(slots.release(new EntityHandle(1, 0)));
            assertFalse(slots.release(b));
            assertFalse(slots.isLive(b));
            assertThrows(IllegalArgumentException.class, () -> slots.requireLive(b));
            assertEquals(1, slots.availableCount());
            long reused = slots.tryAcquire();
            assertEquals(new EntityHandle(1, 1).packed(), reused);
            assertFalse(slots.isLive(b));
            assertTrue(slots.isLive(reused));
            assertTrue(slots.isLive(a));
            assertTrue(slots.isLive(c));
            assertFalse(slots.isLive(new EntityHandle(CAPACITY, 0)));
            assertFalse(slots.isLive(0x8000000000000001L));
            assertFalse(slots.isLive(0x0000000080000000L));
            assertFalse(slots.isLive(new EntityHandle(1, 2)));
            assertFalse(slots.release(GenerationalSlots.NO_HANDLE));
            assertThrows(NullPointerException.class, () -> slots.isLive((EntityHandle) null));
            assertThrows(NullPointerException.class, () -> slots.release((EntityHandle) null));
            scope.close();
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, slots::tryAcquire);
            assertThrows(IllegalStateException.class, slots::liveCount);
            assertThrows(IllegalStateException.class, slots::retiredCount);
            assertThrows(IllegalStateException.class, slots::availableCount);
            assertThrows(IllegalStateException.class, () -> slots.isLive(reused));
            assertThrows(IllegalStateException.class, () -> slots.release(reused));
        }
    }

    @Test
    void exhaustedGenerationRetiresWithoutWrapping() {
        try (var scope = new MemoryScope(new MemoryBudget(18))) {
            var arena = scope.allocateArena(18).unwrapOrElse(error -> { throw new AssertionError(error); });
            var slots = GenerationalSlots.allocate(arena, 2, 1)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            long first = slots.tryAcquire();
            assertTrue(slots.release(first));
            long second = slots.tryAcquire();
            assertEquals(new EntityHandle(0, 1).packed(), second);
            assertTrue(slots.release(second));
            assertEquals(1, slots.retiredCount());
            assertEquals(0, slots.liveCount());
            assertEquals(1, slots.availableCount());
            assertFalse(slots.release(second));
            long other = slots.tryAcquire();
            assertEquals(new EntityHandle(1, 0).packed(), other);
            assertEquals(GenerationalSlots.NO_HANDLE, slots.tryAcquire());
            assertTrue(slots.release(other));
            long last = slots.tryAcquire();
            assertEquals(new EntityHandle(1, 1).packed(), last);
            assertTrue(slots.release(last));
            assertEquals(2, slots.retiredCount());
            assertEquals(0, slots.availableCount());
            assertEquals(GenerationalSlots.NO_HANDLE, slots.tryAcquire());
        }
    }

    @Test
    void invalidAndFailedLayoutsAreAtomic() {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES - 1))) {
            var arena = scope.allocateArena(BYTES - 1).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertThrows(NullPointerException.class, () -> GenerationalSlots.allocate(null, CAPACITY));
            assertThrows(IllegalArgumentException.class, () -> GenerationalSlots.allocate(arena, CAPACITY, -1));
            assertEquals(err(new InvalidScratchRequest(0, Integer.BYTES)), GenerationalSlots.allocate(arena, 0));
            assertEquals(err(new ScratchCapacityExceeded(CAPACITY, Byte.BYTES, CAPACITY - 1)),
                    GenerationalSlots.allocate(arena, CAPACITY));
            assertEquals(0, arena.usedBytes());
        }
    }

    @Test
    void foreignThreadCannotAcquireOrReleaseSlots() throws Exception {
        try (var scope = new MemoryScope(new MemoryBudget(BYTES), MemoryBackend.HEAP)) {
            var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var slots = GenerationalSlots.allocate(arena, CAPACITY)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            long handle = slots.tryAcquire();
            var pool = Executors.newSingleThreadExecutor();
            try {
                for (Runnable operation : java.util.List.<Runnable>of(
                        slots::tryAcquire, () -> slots.release(handle), slots::availableCount)) {
                    var future = pool.submit(operation);
                    assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                            () -> future.get(5, TimeUnit.SECONDS)).getCause());
                }
            } finally {
                pool.shutdownNow();
            }
            assertEquals(1, slots.liveCount());
            assertTrue(slots.isLive(handle));
        }
    }
    @Test
    void resolvesOnlyCurrentlyLiveSlotGeneration() {
        try (var scope = new MemoryScope(new MemoryBudget(9))) {
            var arena = scope.allocateArena(9).unwrapOrElse(error -> { throw new AssertionError(error); });
            var slots = GenerationalSlots.allocate(arena, 1)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(GenerationalSlots.NO_HANDLE, slots.handleAt(0));
            long first = slots.tryAcquire();
            assertEquals(first, slots.handleAt(0));
            assertTrue(slots.release(first));
            assertEquals(GenerationalSlots.NO_HANDLE, slots.handleAt(0));
            long next = slots.tryAcquire();
            assertEquals(next, slots.handleAt(0));
            assertFalse(first == next);
        }
    }
}
