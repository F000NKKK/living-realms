package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.List;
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

final class GenerationalComponentStorageTest {

    private static final int CAPACITY = 3;
    private static final int ARENA_BYTES = 256;
    private static final List<ArenaColumnType> FIELDS = List.of(ArenaColumnType.BYTE, ArenaColumnType.SHORT,
            ArenaColumnType.INT, ArenaColumnType.LONG, ArenaColumnType.FLOAT, ArenaColumnType.DOUBLE);

    private static GenerationalComponentStorage storage(ArenaStorage arena) {
        return GenerationalComponentStorage.allocate(arena, CAPACITY, FIELDS)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
    }

    private static void write(GenerationalComponentStorage storage, long handle, int value) {
        storage.setByte(handle, 0, (byte) value);
        storage.setShort(handle, 1, (short) (value * 10));
        storage.setInt(handle, 2, value * 100);
        storage.setLong(handle, 3, value * 1000L);
        storage.setFloat(handle, 4, value * 0.5f);
        storage.setDouble(handle, 5, value * 0.25);
    }

    private static void check(GenerationalComponentStorage storage, long handle, int value) {
        assertEquals((byte) value, storage.getByte(handle, 0));
        assertEquals((short) (value * 10), storage.getShort(handle, 1));
        assertEquals(value * 100, storage.getInt(handle, 2));
        assertEquals(value * 1000L, storage.getLong(handle, 3));
        assertEquals(value * 0.5f, storage.getFloat(handle, 4));
        assertEquals(value * 0.25, storage.getDouble(handle, 5));
    }

    @Test
    void allFieldsFollowDenseSwapAndReuseClearsEveryField() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(ARENA_BYTES);
            var scope = new MemoryScope(budget, backend);
            var arena = scope.allocateArena(ARENA_BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var storage = storage(arena);
            assertEquals(CAPACITY, storage.capacity());
            assertEquals(6, storage.fieldCount());
            assertEquals(132, storage.byteSize());
            assertEquals(0, storage.size());
            for (int i = 0; i < FIELDS.size(); i++) {
                assertEquals(FIELDS.get(i), storage.fieldType(i));
            }
            long a = storage.tryAcquire();
            long b = storage.tryAcquire();
            long c = storage.tryAcquire();
            check(storage, a, 0);
            check(storage, b, 0);
            check(storage, c, 0);
            write(storage, a, 11);
            write(storage, b, 22);
            write(storage, c, 33);
            assertEquals(CAPACITY, storage.size());
            assertEquals(GenerationalSlots.NO_HANDLE, storage.tryAcquire());
            assertEquals(2, storage.denseIndex(c));
            assertTrue(storage.release(b));
            assertFalse(storage.release(b));
            assertFalse(storage.isLive(b));
            assertEquals(2, storage.size());
            assertEquals(1, storage.denseIndex(c));
            assertEquals((int) c, storage.entityIndexAt(1));
            check(storage, c, 33);
            check(storage, a, 11);
            assertThrows(IllegalArgumentException.class, () -> storage.getInt(b, 2));
            assertThrows(IllegalArgumentException.class, () -> storage.setInt(b, 2, 99));
            long reused = storage.tryAcquire();
            assertEquals((int) b, (int) reused);
            assertTrue(b != reused);
            assertTrue(storage.isLive(reused));
            check(storage, reused, 0);
            check(storage, c, 33);
            assertThrows(IllegalArgumentException.class, () -> storage.setInt(a, 0, 99));
            assertThrows(IndexOutOfBoundsException.class, () -> storage.getByte(a, 6));
            assertThrows(IndexOutOfBoundsException.class, () -> storage.entityIndexAt(CAPACITY));
            check(storage, a, 11);
            assertTrue(storage.release(reused));
            assertEquals(2, storage.size());
            assertEquals(ARENA_BYTES, budget.reservedBytes());
            scope.close();
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, storage::tryAcquire);
            assertThrows(IllegalStateException.class, () -> storage.getInt(a, 2));
        }
    }

    @Test
    void layoutFailuresAreAtomicAndEmptySchemaIsSupported() {
        try (var scope = new MemoryScope(new MemoryBudget(17))) {
            var arena = scope.allocateArena(17).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertThrows(NullPointerException.class, () -> GenerationalComponentStorage.allocate(null, 1, FIELDS));
            assertThrows(NullPointerException.class, () -> GenerationalComponentStorage.allocate(arena, 1, null));
            assertEquals(err(new InvalidScratchRequest(0, Integer.BYTES)),
                    GenerationalComponentStorage.allocate(arena, 0, FIELDS));
            assertTrue(GenerationalComponentStorage.allocate(arena, 1, FIELDS).isErr());
            assertEquals(0, arena.usedBytes());
        }
        try (var scope = new MemoryScope(new MemoryBudget(24))) {
            var arena = scope.allocateArena(24).unwrapOrElse(error -> { throw new AssertionError(error); });
            var storage = GenerationalComponentStorage.allocate(arena, 1, List.of())
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(0, storage.fieldCount());
            assertEquals(17, storage.byteSize());
            long handle = storage.tryAcquire();
            assertTrue(storage.isLive(handle));
            assertTrue(storage.release(handle));
        }
    }

    @Test
    void foreignThreadCannotModifyDenseRecords() throws Exception {
        try (var scope = new MemoryScope(new MemoryBudget(ARENA_BYTES), MemoryBackend.HEAP)) {
            var arena = scope.allocateArena(ARENA_BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
            var storage = storage(arena);
            long handle = storage.tryAcquire();
            write(storage, handle, 7);
            var pool = Executors.newSingleThreadExecutor();
            try {
                for (Runnable operation : List.<Runnable>of(storage::tryAcquire,
                        () -> storage.release(handle), () -> storage.setLong(handle, 3, 99))) {
                    var future = pool.submit(operation);
                    assertInstanceOf(WrongThreadException.class, assertThrows(ExecutionException.class,
                            () -> future.get(5, TimeUnit.SECONDS)).getCause());
                }
            } finally {
                pool.shutdownNow();
            }
            assertEquals(1, storage.size());
            check(storage, handle, 7);
        }
    }
}
