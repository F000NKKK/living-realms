package io.github.f000nkkk.livingrealms.foundation.memory;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class MemoryMutationTest {

    private static final int CAPACITY = 256;
    private static final int LENGTH = 3;

    @Test
    void allColumnsUseCorrectOffsetsWidthsAndIndices() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(CAPACITY);
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
                var prefix = arena.allocateByteColumn(3).unwrapOrElse(error -> { throw new AssertionError(error); });
                var shorts = arena.allocateShortColumn(LENGTH).unwrapOrElse(error -> { throw new AssertionError(error); });
                var ints = arena.allocateIntColumn(LENGTH).unwrapOrElse(error -> { throw new AssertionError(error); });
                var longs = arena.allocateLongColumn(LENGTH).unwrapOrElse(error -> { throw new AssertionError(error); });
                var floats = arena.allocateFloatColumn(LENGTH).unwrapOrElse(error -> { throw new AssertionError(error); });
                var doubles = arena.allocateDoubleColumn(LENGTH).unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(88, arena.usedBytes());
                assertEquals(LENGTH, prefix.length());
                assertEquals(LENGTH, shorts.length());
                assertEquals(LENGTH, ints.length());
                assertEquals(LENGTH, longs.length());
                assertEquals(LENGTH, floats.length());
                assertEquals(LENGTH, doubles.length());
                assertEquals(3L * Byte.BYTES, prefix.byteSize());
                assertEquals(3L * Short.BYTES, shorts.byteSize());
                assertEquals(3L * Integer.BYTES, ints.byteSize());
                assertEquals(3L * Long.BYTES, longs.byteSize());
                assertEquals(3L * Float.BYTES, floats.byteSize());
                assertEquals(3L * Double.BYTES, doubles.byteSize());
                for (int i = 0; i < LENGTH; i++) {
                    prefix.set(i, (byte) (i + 11));
                    shorts.set(i, (short) (i * 1000 + 101));
                    ints.set(i, i * 100_000 + 12345);
                    longs.set(i, 0x1234567800000000L + i);
                    floats.set(i, i + 0.125f);
                    doubles.set(i, i + 0.0625);
                }
                for (int i = 0; i < LENGTH; i++) {
                    assertEquals((byte) (i + 11), prefix.get(i));
                    assertEquals((short) (i * 1000 + 101), shorts.get(i));
                    assertEquals(i * 100_000 + 12345, ints.get(i));
                    assertEquals(0x1234567800000000L + i, longs.get(i));
                    assertEquals(i + 0.125f, floats.get(i));
                    assertEquals(i + 0.0625, doubles.get(i));
                }
                assertThrows(IndexOutOfBoundsException.class, () -> prefix.set(-1, (byte) 0));
                assertThrows(IndexOutOfBoundsException.class, () -> shorts.get(LENGTH));
                assertThrows(IndexOutOfBoundsException.class, () -> ints.set(LENGTH, 0));
                assertThrows(IndexOutOfBoundsException.class, () -> longs.get(-1));
                assertThrows(IndexOutOfBoundsException.class, () -> floats.set(LENGTH, 0));
                assertThrows(IndexOutOfBoundsException.class, () -> doubles.get(-1));
                assertEquals(CAPACITY, budget.reservedBytes());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void scratchAdmissionChecksEveryBoundaryAndPreservesPadding() {
        for (var backend : MemoryBackend.values()) {
            try (var scope = new MemoryScope(new MemoryBudget(CAPACITY), backend)) {
                var a = scope.allocateScratch(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
                assertEquals(0, a.tryAllocateOffset(1, 1));
                assertEquals(64, a.tryAllocateOffset(1, 64));
                assertEquals(65, a.usedBytes());
                assertEquals(LinearAllocator.INVALID_REQUEST, a.tryAllocateOffset(1, 3));
                assertEquals(LinearAllocator.INVALID_REQUEST, a.tryAllocateOffset(1, 0));
                assertEquals(LinearAllocator.INVALID_REQUEST, a.tryAllocateOffset(1, 128));
                assertEquals(LinearAllocator.INVALID_REQUEST, a.tryAllocateOffset(-1, 1));
                assertEquals(LinearAllocator.CAPACITY_EXCEEDED, a.tryAllocateOffset(Integer.MAX_VALUE, 64));
                assertEquals(65, a.usedBytes());
                assertEquals(128, a.tryAllocateOffset(128, 64));
                assertEquals(CAPACITY, a.usedBytes());
                long g = a.generation();
                a.writeByte(g, 255, (byte) 37);
                assertEquals((byte) 37, a.readByte(g, 255));
                assertThrows(IndexOutOfBoundsException.class, () -> a.readByte(g, 256));
                a.reset();
                assertEquals(0, a.usedBytes());
                assertEquals(g + 1, a.generation());
                assertEquals(0, a.tryAllocateOffset(1, 1));
                assertThrows(IllegalStateException.class, () -> a.readByte(g, 0));
            }
        }
    }

    @Test
    void exactElementSizeLimitAndAlignmentErrorsPreserveArenaCursor() {
        try (var scope = new MemoryScope(new MemoryBudget(CAPACITY))) {
            var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            int limit = Integer.MAX_VALUE / Long.BYTES;
            assertEquals(err(new ScratchCapacityExceeded(limit * Long.BYTES, Long.BYTES, CAPACITY)),
                    arena.allocateLongColumn(limit));
            assertEquals(err(new InvalidScratchRequest(limit + 1, Long.BYTES)),
                    arena.allocateLongColumn(limit + 1));
            assertEquals(0, arena.usedBytes());
        }
    }
}
