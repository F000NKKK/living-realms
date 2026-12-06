package io.github.f000nkkk.livingrealms.foundation.memory;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class NativeMemoryPropertyTest {

    private static final int LENGTH = 64;

    @Property(tries = 1000, seed = "20261223")
    void nativeColumnMatchesHeapPrimitiveArray(@ForAll @IntRange(min = 0, max = LENGTH - 1) int index,
                                               @ForAll int value) {
        var heap = new int[LENGTH];
        try (var nativeColumn = new NativeIntArray(LENGTH)) {
            heap[index] = value;
            nativeColumn.set(index, value);
            for (int i = 0; i < LENGTH; i++) {
                assertEquals(heap[i], nativeColumn.get(i));
            }
        }
    }
}
