package io.github.f000nkkk.livingrealms.foundation.memory;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class ArenaStoragePropertyTest {

    private static final int CAPACITY = 64;

    @Property(tries = 1000, seed = "20261229")
    void mixedColumnsPreservePrimitiveBits(@ForAll int integer, @ForAll long wide,
                                          @ForAll int floatBits, @ForAll long doubleBits) {
        for (var backend : MemoryBackend.values()) {
        try (var scope = new MemoryScope(new MemoryBudget(CAPACITY), backend)) {
            var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
            var ints = arena.allocateIntColumn(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            var longs = arena.allocateLongColumn(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            var floats = arena.allocateFloatColumn(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            var doubles = arena.allocateDoubleColumn(1).unwrapOrElse(error -> { throw new AssertionError(error); });
            ints.set(0, integer);
            longs.set(0, wide);
            floats.set(0, Float.intBitsToFloat(floatBits));
            doubles.set(0, Double.longBitsToDouble(doubleBits));
            assertEquals(integer, ints.get(0));
            assertEquals(wide, longs.get(0));
            assertEquals(Float.floatToIntBits(Float.intBitsToFloat(floatBits)), Float.floatToIntBits(floats.get(0)));
            assertEquals(Double.doubleToLongBits(Double.longBitsToDouble(doubleBits)),
                    Double.doubleToLongBits(doubles.get(0)));
        }
        }
    }
}
