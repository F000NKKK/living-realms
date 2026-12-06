package io.github.f000nkkk.livingrealms.foundation.memory;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class MemoryAllocatorPropertyTest {

    private static final int LENGTH = 64;
    private static final long BYTES = (long) LENGTH * Integer.BYTES;

    @Property(tries = 1000, seed = "20261226")
    void heapAndNativeColumnsAgree(@ForAll @IntRange(min = 0, max = LENGTH - 1) int index,
                                   @ForAll int value) {
        var budget = new MemoryBudget(BYTES * 2);
        try (var heap = new MemoryScope(budget, MemoryBackend.HEAP);
             var nativeScope = new MemoryScope(budget, MemoryBackend.NATIVE)) {
            var a = heap.allocateIntArray(LENGTH).unwrapOrElse(error -> { throw new AssertionError(error); });
            var b = nativeScope.allocateIntArray(LENGTH).unwrapOrElse(error -> { throw new AssertionError(error); });
            a.set(index, value);
            b.set(index, value);
            for (int i = 0; i < LENGTH; i++) {
                assertEquals(a.get(i), b.get(i));
            }
        }
        assertEquals(0, budget.reservedBytes());
    }
}
