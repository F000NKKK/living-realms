package io.github.f000nkkk.livingrealms.foundation.memory;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class PrimitiveScratchTest {

    private static final int CAPACITY = 64;

    @Test
    void primitiveAdmissionAndGenerationChecksMatchOwnedViews() {
        try (var scope = new MemoryScope(new MemoryBudget(CAPACITY))) {
            var allocator = scope.allocateScratch(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            long generation = allocator.generation();
            int first = allocator.tryAllocateOffset(3, 1);
            int second = allocator.tryAllocateOffset(8, 8);
            assertEquals(0, first);
            assertEquals(8, second);
            assertEquals(16, allocator.usedBytes());
            assertEquals(LinearAllocator.INVALID_REQUEST, allocator.tryAllocateOffset(0, 1));
            assertEquals(LinearAllocator.CAPACITY_EXCEEDED, allocator.tryAllocateOffset(CAPACITY, 1));
            assertEquals(16, allocator.usedBytes());
            allocator.writeByte(generation, first, (byte) 7);
            allocator.writeByte(generation, second, (byte) 9);
            assertEquals((byte) 7, allocator.readByte(generation, first));
            assertEquals((byte) 9, allocator.readByte(generation, second));
            assertThrows(IndexOutOfBoundsException.class, () -> allocator.readByte(generation, 16));
            assertThrows(IndexOutOfBoundsException.class, () -> allocator.writeByte(generation, -1, (byte) 0));
            allocator.reset();
            long next = allocator.generation();
            assertEquals(generation + 1, next);
            assertEquals(0, allocator.tryAllocateOffset(CAPACITY, 1));
            assertThrows(IllegalStateException.class, () -> allocator.readByte(generation, 0));
            assertThrows(IllegalStateException.class, () -> allocator.writeByte(generation, 0, (byte) 0));
            allocator.writeByte(next, 0, (byte) 11);
            assertEquals((byte) 11, allocator.readByte(next, 0));
        }
    }
}
