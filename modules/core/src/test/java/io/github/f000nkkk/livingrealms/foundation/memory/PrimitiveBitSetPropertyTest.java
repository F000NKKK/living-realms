package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.BitSet;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class PrimitiveBitSetPropertyTest {

    private static final int SIZE = 130;
    private static final int CAPACITY = 64;

    @Property(tries = 1000, seed = "20261231")
    void wordOperationsMatchJavaBitSet(@ForAll long first, @ForAll long second,
                                      @ForAll @IntRange(min = 0, max = SIZE) int from) {
        for (var backend : MemoryBackend.values()) {
            try (var scope = new MemoryScope(new MemoryBudget(CAPACITY), backend)) {
                var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
                var a = PrimitiveBitSet.allocate(arena, SIZE).unwrapOrElse(error -> { throw new AssertionError(error); });
                var b = PrimitiveBitSet.allocate(arena, SIZE).unwrapOrElse(error -> { throw new AssertionError(error); });
                var expected = new BitSet(SIZE);
                var rhs = new BitSet(SIZE);
                for (int i = 0; i < SIZE; i++) {
                    if ((first & (1L << i)) != 0) {
                        a.set(i);
                        expected.set(i);
                    }
                    if ((second & (1L << i)) != 0) {
                        b.set(i);
                        rhs.set(i);
                    }
                }
                assertEquals(expected.intersects(rhs), a.intersects(b));
                a.xor(b);
                expected.xor(rhs);
                assertEquals(expected.cardinality(), a.cardinality());
                assertEquals(expected.nextSetBit(from), a.nextSetBit(from));
                for (int i = 0; i < SIZE; i++) {
                    assertEquals(expected.get(i), a.get(i));
                }
                a.andNot(b);
                expected.andNot(rhs);
                assertEquals(expected.cardinality(), a.cardinality());
            }
        }
    }
}
