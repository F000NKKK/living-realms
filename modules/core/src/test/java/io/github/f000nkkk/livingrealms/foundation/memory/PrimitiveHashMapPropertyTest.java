package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.HashMap;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.Size;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class PrimitiveHashMapPropertyTest {

    private static final int SLOTS = 16;
    private static final int BYTES = SLOTS * (Long.BYTES + Integer.BYTES + Byte.BYTES);

    @Property(tries = 1000, seed = "20270103")
    void boundedMapMatchesReference(@ForAll @Size(max = 128) List<Long> operations) {
        for (var backend : MemoryBackend.values()) {
            try (var scope = new MemoryScope(new MemoryBudget(BYTES), backend)) {
                var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
                var map = PrimitiveLongIntHashMap.allocate(arena, SLOTS)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var reference = new HashMap<Long, Integer>();
                for (long operation : operations) {
                    long key = Math.floorMod(operation >>> 3, 24);
                    int value = (int) operation;
                    switch ((int) (operation & 7)) {
                        case 0 -> {
                            map.clear();
                            reference.clear();
                        }
                        case 1, 2 -> assertEquals(reference.remove(key) != null, map.remove(key));
                        default -> {
                            boolean admitted = reference.containsKey(key) || reference.size() < map.capacity();
                            if (admitted) {
                                reference.put(key, value);
                            }
                            assertEquals(admitted, map.tryPut(key, value));
                        }
                    }
                    assertEquals(reference.size(), map.size());
                    for (long probe = 0; probe < 24; probe++) {
                        assertEquals(reference.containsKey(probe), map.containsKey(probe));
                        assertEquals(reference.getOrDefault(probe, -77).intValue(), map.getOrDefault(probe, -77));
                    }
                }
            }
        }
    }
}
