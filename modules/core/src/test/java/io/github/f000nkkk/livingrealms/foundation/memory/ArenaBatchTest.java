package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.List;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ArenaBatchTest {

    private static final int CAPACITY = 128;

    private static ArenaColumnRequest request(ArenaColumnType type, int length) {
        return new ArenaColumnRequest(type, length);
    }

    @Test
    void mixedBatchPublishesTogetherAndPreservesExistingColumns() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(CAPACITY);
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
                var prefix = arena.allocateByteColumn(1).unwrapOrElse(error -> { throw new AssertionError(error); });
                prefix.set(0, (byte) 99);
                var batch = arena.allocateBatch(List.of(
                        request(ArenaColumnType.BYTE, 3), request(ArenaColumnType.SHORT, 2),
                        request(ArenaColumnType.INT, 2), request(ArenaColumnType.LONG, 2),
                        request(ArenaColumnType.FLOAT, 2), request(ArenaColumnType.DOUBLE, 2)))
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(6, batch.size());
                assertEquals(56, arena.usedBytes());
                assertEquals(CAPACITY, budget.reservedBytes());
                batch.bytes(0).set(2, (byte) 7);
                batch.shorts(1).set(1, (short) 301);
                batch.ints(2).set(1, 123456);
                batch.longs(3).set(1, Long.MAX_VALUE);
                batch.floats(4).set(1, 0.125f);
                batch.doubles(5).set(1, -0.5);
                assertEquals((byte) 99, prefix.get(0));
                assertEquals((byte) 7, batch.bytes(0).get(2));
                assertEquals((short) 301, batch.shorts(1).get(1));
                assertEquals(123456, batch.ints(2).get(1));
                assertEquals(Long.MAX_VALUE, batch.longs(3).get(1));
                assertEquals(0.125f, batch.floats(4).get(1));
                assertEquals(-0.5, batch.doubles(5).get(1));
                assertThrows(ClassCastException.class, () -> batch.ints(0));
                assertThrows(IndexOutOfBoundsException.class, () -> batch.bytes(6));
                assertTrue(arena.allocateByteColumn(72).isOk());
                assertEquals(CAPACITY, arena.usedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void failedBatchesNeverConsumeArenaCapacity() {
        try (var scope = new MemoryScope(new MemoryBudget(CAPACITY))) {
            var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertTrue(arena.allocateByteColumn(1).isOk());
            assertEquals(err(new InvalidScratchRequest(0, Long.BYTES)), arena.allocateBatch(List.of(
                    request(ArenaColumnType.INT, 2), request(ArenaColumnType.LONG, 0))));
            assertEquals(1, arena.usedBytes());
            assertEquals(err(new InvalidScratchRequest(Integer.MAX_VALUE, Long.BYTES)),
                    arena.allocateBatch(List.of(request(ArenaColumnType.LONG, Integer.MAX_VALUE))));
            assertEquals(1, arena.usedBytes());
            assertEquals(err(new ScratchCapacityExceeded(128, Long.BYTES, 120)),
                    arena.allocateBatch(List.of(request(ArenaColumnType.INT, 1),
                            request(ArenaColumnType.LONG, 16))));
            assertEquals(1, arena.usedBytes());
            assertEquals(0, arena.allocateBatch(List.of())
                    .unwrapOrElse(error -> { throw new AssertionError(error); }).size());
            assertEquals(1, arena.usedBytes());
            assertThrows(NullPointerException.class, () -> new ArenaColumnRequest(null, 1));
            assertThrows(NullPointerException.class, () -> arena.allocateBatch(null));
            assertTrue(arena.allocateByteColumn(127).isOk());
        }
    }

    @Test
    void internalPublicationCannotMoveOutsideCurrentCapacity() {
        try (var scope = new MemoryScope(new MemoryBudget(CAPACITY))) {
            var allocator = scope.allocateScratch(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            allocator.commitPlannedPrefix(8);
            assertEquals(8, allocator.usedBytes());
            assertThrows(IllegalArgumentException.class, () -> allocator.commitPlannedPrefix(7));
            assertThrows(IllegalArgumentException.class, () -> allocator.commitPlannedPrefix(CAPACITY + 1));
            assertEquals(8, allocator.usedBytes());
            allocator.commitPlannedPrefix(CAPACITY);
            assertEquals(CAPACITY, allocator.usedBytes());
        }
    }

    @Test
    void elementWidthsAreStable() {
        assertEquals(Byte.BYTES, ArenaColumnType.BYTE.elementBytes());
        assertEquals(Short.BYTES, ArenaColumnType.SHORT.elementBytes());
        assertEquals(Integer.BYTES, ArenaColumnType.INT.elementBytes());
        assertEquals(Long.BYTES, ArenaColumnType.LONG.elementBytes());
        assertEquals(Float.BYTES, ArenaColumnType.FLOAT.elementBytes());
        assertEquals(Double.BYTES, ArenaColumnType.DOUBLE.elementBytes());
    }
}
