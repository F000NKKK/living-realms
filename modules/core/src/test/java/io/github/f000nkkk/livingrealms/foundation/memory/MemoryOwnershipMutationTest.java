package io.github.f000nkkk.livingrealms.foundation.memory;

import java.lang.foreign.Arena;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class MemoryOwnershipMutationTest {

    private static final int CAPACITY = 64;

    @Test
    void nativeCloseActuallyReleasesArena() {
        var captured = new AtomicReference<Arena>();
        var allocator = new LinearAllocator(CAPACITY, (arena, bytes) -> {
            captured.set(arena);
            return arena.allocate(bytes);
        });
        allocator.closeOwned();
        assertFalse(captured.get().scope().isAlive());
        assertThrows(IllegalStateException.class, allocator::closeOwned);
    }

    @Test
    void everyWriteAndPublicationChecksOwnerAndLifetime() throws Exception {
        var allocator = new LinearAllocator(CAPACITY, MemoryBackend.HEAP);
        var writes = List.<Runnable>of(
                () -> allocator.writeByte(0, (byte) 1),
                () -> allocator.writeShort(0, (short) 1),
                () -> allocator.writeInt(0, 1),
                () -> allocator.writeLong(0, 1),
                () -> allocator.writeFloat(0, 1),
                () -> allocator.writeDouble(0, 1),
                () -> allocator.commitPlannedPrefix(1));
        var pool = Executors.newSingleThreadExecutor();
        try {
            for (var write : writes) {
                var future = pool.submit(write);
                assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                        () -> future.get(5, TimeUnit.SECONDS)).getCause());
            }
            var close = pool.submit(allocator::closeOwned);
            assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                    () -> close.get(5, TimeUnit.SECONDS)).getCause());
            assertEquals(0, allocator.readLong(0));
            assertEquals(0, allocator.usedBytes());
        } finally {
            pool.shutdownNow();
            allocator.closeOwned();
        }
        for (var write : writes) {
            assertThrows(IllegalStateException.class, write::run);
        }
    }

    @Test
    void closedScopeRejectsBeforeBudgetOrFactorySideEffects() {
        var budget = new MemoryBudget(CAPACITY);
        var scope = new MemoryScope(budget);
        scope.close();
        assertThrows(IllegalStateException.class, () -> scope.allocateIntArray(0));
        assertThrows(IllegalStateException.class, () -> scope.allocateScratch(0));
        assertThrows(IllegalStateException.class, () -> scope.allocateIntArray(1, count -> {
            throw new AssertionError();
        }));
        assertThrows(IllegalStateException.class, () -> scope.allocateScratch(1, count -> {
            throw new AssertionError();
        }));
        assertThrows(IllegalStateException.class, () -> scope.child(-1));
        assertEquals(0, budget.peakBytes());
    }

    @Test
    void exactBatchCapacityAndMaximumLengthBoundaries() {
        try (var scope = new MemoryScope(new MemoryBudget(CAPACITY))) {
            var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            int limit = Integer.MAX_VALUE / Long.BYTES;
            assertEquals(err(new ScratchCapacityExceeded(limit * Long.BYTES, Long.BYTES, CAPACITY)),
                    arena.allocateBatch(List.of(new ArenaColumnRequest(ArenaColumnType.LONG, limit))));
            assertEquals(true, arena.allocateBatch(List.of(
                    new ArenaColumnRequest(ArenaColumnType.LONG, CAPACITY / Long.BYTES))).isOk());
            assertEquals(CAPACITY, arena.usedBytes());
        }
    }
}
