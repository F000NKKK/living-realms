package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayDeque;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;
import net.jqwik.api.constraints.Size;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class PrimitiveQueuePropertyTest {

    @Property(tries = 1000, seed = "20270102")
    void boundedRingsMatchReference(
            @ForAll @IntRange(min = 1, max = 32) int capacity,
            @ForAll @Size(max = 128) List<Integer> operations) {
        for (var backend : MemoryBackend.values()) {
            int bytes = capacity * (Integer.BYTES + Long.BYTES) + Long.BYTES;
            try (var scope = new MemoryScope(new MemoryBudget(bytes), backend)) {
                var arena = scope.allocateArena(bytes).unwrapOrElse(error -> { throw new AssertionError(error); });
                var ints = PrimitiveIntQueue.allocate(arena, capacity)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var longs = PrimitiveLongQueue.allocate(arena, capacity)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var reference = new ArrayDeque<Integer>();
                for (int operation : operations) {
                    switch (Math.floorMod(operation, 5)) {
                        case 0 -> {
                            reference.clear();
                            ints.clear();
                            longs.clear();
                        }
                        case 1 -> {
                            int expected = reference.isEmpty() ? Integer.MIN_VALUE : reference.remove();
                            assertEquals(expected, ints.pollOr(Integer.MIN_VALUE));
                            assertEquals((long) expected, longs.pollOr(Integer.MIN_VALUE));
                        }
                        default -> {
                            boolean admitted = reference.size() < capacity;
                            if (admitted) {
                                reference.add(operation);
                            }
                            assertEquals(admitted, ints.tryOffer(operation));
                            assertEquals(admitted, longs.tryOffer(operation));
                        }
                    }
                    assertEquals(reference.size(), ints.size());
                    assertEquals(reference.size(), longs.size());
                    assertEquals(reference.isEmpty(), ints.isEmpty());
                    assertEquals(reference.size() == capacity, longs.isFull());
                    if (!reference.isEmpty()) {
                        assertEquals(reference.peek().intValue(), ints.peek());
                        assertEquals(reference.peek().longValue(), longs.peek());
                    }
                }
                while (!reference.isEmpty()) {
                    int expected = reference.remove();
                    assertEquals(expected, ints.remove());
                    assertEquals((long) expected, longs.remove());
                }
            }
        }
    }
}
