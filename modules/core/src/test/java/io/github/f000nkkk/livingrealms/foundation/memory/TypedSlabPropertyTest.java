package io.github.f000nkkk.livingrealms.foundation.memory;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class TypedSlabPropertyTest {

    @Property(tries = 1000, seed = "20270107")
    void overlappingCopiesMatchArraycopy(@ForAll long bits,
            @ForAll @IntRange(min = 0, max = 8) int source,
            @ForAll @IntRange(min = 0, max = 8) int target) {
        for (var backend : MemoryBackend.values()) {
            try (var scope = new MemoryScope(new MemoryBudget(25), backend)) {
                var arena = scope.allocateArena(25).unwrapOrElse(error -> { throw new AssertionError(error); });
                var slab = GenerationalSlab.allocate(arena, 1, 16)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                long handle = slab.tryAcquire();
                slab.setLong(handle, 0, bits);
                slab.setLong(handle, 8, ~bits);
                var reference = new byte[16];
                for (int i = 0; i < reference.length; i++) {
                    reference[i] = slab.getByte(handle, i);
                }
                assertEquals(bits, slab.getLong(handle, 0));
                assertEquals(~bits, slab.getLong(handle, 8));
                System.arraycopy(reference, source, reference, target, 8);
                slab.copy(handle, source, handle, target, 8);
                for (int i = 0; i < reference.length; i++) {
                    assertEquals(reference[i], slab.getByte(handle, i));
                }
            }
        }
    }
}
