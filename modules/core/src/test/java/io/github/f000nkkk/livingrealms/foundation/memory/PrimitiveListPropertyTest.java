package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.Size;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class PrimitiveListPropertyTest {

    private static final int CAPACITY = 64;

    @Property(tries = 1000, seed = "20270101")
    void listsMatchReferenceAcrossOrderedAndSwapRemoval(
            @ForAll @Size(max = CAPACITY) List<Integer> input, @ForAll int selector) {
        for (var backend : MemoryBackend.values()) {
            int bytes = CAPACITY * (Integer.BYTES + Long.BYTES);
            try (var scope = new MemoryScope(new MemoryBudget(bytes), backend)) {
                var arena = scope.allocateArena(bytes).unwrapOrElse(error -> { throw new AssertionError(error); });
                var ints = PrimitiveIntList.allocate(arena, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var longs = PrimitiveLongList.allocate(arena, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var reference = new ArrayList<Integer>();
                for (int value : input) {
                    int index = Math.floorMod(selector, reference.size() + 1);
                    assertTrue(ints.tryInsert(index, value));
                    assertTrue(longs.tryInsert(index, value));
                    reference.add(index, value);
                }
                while (!reference.isEmpty()) {
                    int index = Math.floorMod(selector, reference.size());
                    int expected = reference.get(index);
                    if ((reference.size() & 1) == 0) {
                        reference.remove(index);
                        assertEquals(expected, ints.removeAt(index));
                        assertEquals((long) expected, longs.removeAt(index));
                    } else {
                        reference.set(index, reference.getLast());
                        reference.removeLast();
                        assertEquals(expected, ints.swapRemove(index));
                        assertEquals((long) expected, longs.swapRemove(index));
                    }
                    assertEquals(reference.size(), ints.size());
                    assertEquals(reference.size(), longs.size());
                    for (int i = 0; i < reference.size(); i++) {
                        assertEquals(reference.get(i).intValue(), ints.get(i));
                        assertEquals(reference.get(i).longValue(), longs.get(i));
                    }
                }
            }
        }
    }
}
