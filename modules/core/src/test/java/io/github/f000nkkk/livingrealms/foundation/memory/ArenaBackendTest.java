package io.github.f000nkkk.livingrealms.foundation.memory;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class ArenaBackendTest {

    private static final int CAPACITY = 64;

    @Test
    void allSixPrimitiveTypesHaveIdenticalLifetimeAndValues() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(CAPACITY);
            var scope = new MemoryScope(budget, backend);
            var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            var bytes = arena.allocateByteColumn(3).unwrapOrElse(error -> { throw new AssertionError(error); });
            var shorts = arena.allocateShortColumn(2).unwrapOrElse(error -> { throw new AssertionError(error); });
            var ints = arena.allocateIntColumn(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            var longs = arena.allocateLongColumn(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            var floats = arena.allocateFloatColumn(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            var doubles = arena.allocateDoubleColumn(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertEquals(40, arena.usedBytes());
            assertEquals(3, bytes.length());
            assertEquals(3L, bytes.byteSize());
            assertEquals(2, shorts.length());
            assertEquals(4L, shorts.byteSize());
            assertEquals((byte) 0, bytes.get(2));
            assertEquals((short) 0, shorts.get(1));
            bytes.set(2, Byte.MIN_VALUE);
            shorts.set(1, Short.MAX_VALUE);
            ints.set(0, Integer.MIN_VALUE);
            longs.set(0, Long.MAX_VALUE);
            floats.set(0, -0.0f);
            doubles.set(0, Double.NEGATIVE_INFINITY);
            assertEquals(Byte.MIN_VALUE, bytes.get(2));
            assertEquals(Short.MAX_VALUE, shorts.get(1));
            assertEquals(Integer.MIN_VALUE, ints.get(0));
            assertEquals(Long.MAX_VALUE, longs.get(0));
            assertEquals(Float.floatToIntBits(-0.0f), Float.floatToIntBits(floats.get(0)));
            assertEquals(Double.NEGATIVE_INFINITY, doubles.get(0));
            assertThrows(IndexOutOfBoundsException.class, () -> bytes.get(3));
            assertThrows(IndexOutOfBoundsException.class, () -> shorts.set(-1, (short) 0));
            assertEquals(err(new ScratchCapacityExceeded(25, Byte.BYTES, 24)), arena.allocateByteColumn(25));
            assertEquals(err(new InvalidScratchRequest(0, Short.BYTES)), arena.allocateShortColumn(0));
            assertEquals(CAPACITY, budget.reservedBytes());
            scope.close();
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, () -> bytes.get(0));
            assertThrows(IllegalStateException.class, () -> shorts.get(0));
            assertThrows(IllegalStateException.class, () -> ints.get(0));
        }
    }

    @Test
    void scratchBackendPreservesGenerationAndBudgetAcrossReset() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(CAPACITY);
            var scope = new MemoryScope(budget, backend);
            var scratch = scope.allocateScratch(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            long generation = scratch.generation();
            int offset = scratch.tryAllocateOffset(CAPACITY, LinearAllocator.MAX_ALIGNMENT);
            assertEquals(0, offset);
            scratch.writeByte(generation, offset, (byte) 42);
            assertEquals((byte) 42, scratch.readByte(generation, offset));
            scratch.reset();
            assertEquals(CAPACITY, budget.reservedBytes());
            assertThrows(IllegalStateException.class, () -> scratch.readByte(generation, offset));
            assertEquals(0, scratch.tryAllocateOffset(CAPACITY, LinearAllocator.MAX_ALIGNMENT));
            scope.close();
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, scratch::generation);
        }
    }
}
