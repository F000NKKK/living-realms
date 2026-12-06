package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayList;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.Size;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class PrimitiveSparseSetPropertyTest {

    private static final int UNIVERSE = 32;
    private static final int CAPACITY = 16;
    private static final int BYTES = (UNIVERSE + CAPACITY) * Integer.BYTES;

    @Property(tries = 1000, seed = "20270104")
    void denseAndSparseMappingsMatchSwapRemovalReference(@ForAll @Size(max = 128) List<Integer> operations) {
        for (var backend : MemoryBackend.values()) {
            try (var scope = new MemoryScope(new MemoryBudget(BYTES), backend)) {
                var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
                var set = PrimitiveSparseSet.allocate(arena, UNIVERSE, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var reference = new ArrayList<Integer>();
                for (int operation : operations) {
                    int entity = Math.floorMod(operation >>> 2, UNIVERSE);
                    int existing = reference.indexOf(entity);
                    switch (operation & 3) {
                        case 0 -> {
                            set.clear();
                            reference.clear();
                        }
                        case 1 -> {
                            assertEquals(existing, set.remove(entity));
                            if (existing >= 0) {
                                reference.set(existing, reference.getLast());
                                reference.removeLast();
                            }
                        }
                        default -> {
                            int expected = existing;
                            if (existing < 0 && reference.size() < CAPACITY) {
                                expected = reference.size();
                                reference.add(entity);
                            }
                            assertEquals(expected, set.tryAdd(entity));
                        }
                    }
                    assertEquals(reference.size(), set.size());
                    for (int i = 0; i < reference.size(); i++) {
                        assertEquals(reference.get(i).intValue(), set.entityAt(i));
                    }
                    for (int i = 0; i < UNIVERSE; i++) {
                        assertEquals(reference.indexOf(i), set.indexOf(i));
                    }
                }
            }
        }
    }
}
