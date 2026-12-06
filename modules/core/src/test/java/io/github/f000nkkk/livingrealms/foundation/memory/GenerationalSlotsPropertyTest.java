package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.Size;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class GenerationalSlotsPropertyTest {

    private static final int CAPACITY = 16;
    private static final int BYTES = CAPACITY * 9;

    @Property(tries = 1000, seed = "20270105")
    void handlesNeverRepeatWithinAllocatorLifetime(@ForAll @Size(max = 128) List<Integer> operations) {
        for (var backend : MemoryBackend.values()) {
            try (var scope = new MemoryScope(new MemoryBudget(BYTES), backend)) {
                var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
                var slots = GenerationalSlots.allocate(arena, CAPACITY)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var live = new ArrayList<Long>();
                var seen = new HashSet<Long>();
                var stale = new ArrayList<Long>();
                for (int operation : operations) {
                    if ((operation & 1) == 0) {
                        long handle = slots.tryAcquire();
                        if (live.size() == CAPACITY) {
                            assertEquals(GenerationalSlots.NO_HANDLE, handle);
                        } else {
                            assertTrue(handle >= 0);
                            assertTrue(seen.add(handle));
                            live.add(handle);
                        }
                    } else if (!live.isEmpty()) {
                        long handle = live.remove(Math.floorMod(operation, live.size()));
                        assertTrue(slots.release(handle));
                        stale.add(handle);
                    }
                    assertEquals(live.size(), slots.liveCount());
                    assertEquals(CAPACITY - live.size(), slots.availableCount());
                    for (long handle : live) {
                        assertTrue(slots.isLive(handle));
                    }
                    for (long handle : stale) {
                        assertFalse(slots.isLive(handle));
                        assertFalse(slots.release(handle));
                    }
                }
            }
        }
    }
}
