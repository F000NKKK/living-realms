package io.github.f000nkkk.livingrealms.foundation.memory;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class LinearAllocatorPropertyTest {

    private static final int CAPACITY = 4096;

    @Property(tries = 1000, seed = "20261227")
    void alignmentAndCapacityMatchReference(@ForAll @IntRange(min = 1, max = 1024) int first,
                                            @ForAll @IntRange(min = 0, max = 6) int power,
                                            @ForAll @IntRange(min = 1, max = CAPACITY) int bytes) {
        try (var scope = new MemoryScope(new MemoryBudget(CAPACITY))) {
            var allocator = scope.allocateScratch(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            assertTrue(allocator.allocate(first, 1).isOk());
            int alignment = 1 << power;
            int expected = ((first + alignment - 1) / alignment) * alignment;
            var result = allocator.allocate(bytes, alignment);
            assertEquals(expected + bytes <= CAPACITY, result.isOk());
            result.inspect(block -> {
                assertEquals(expected, block.offset());
                assertEquals(bytes, block.length());
                assertEquals(0, block.offset() % alignment);
            });
            assertEquals(result.isOk() ? expected + bytes : first, allocator.usedBytes());
        }
    }
}
