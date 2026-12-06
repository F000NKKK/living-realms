package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.Size;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class GenerationalSlabPropertyTest {

    private static final int CAPACITY = 8;
    private static final int RECORD_BYTES = 8;
    private static final int BYTES = CAPACITY * (9 + RECORD_BYTES);

    @Property(tries = 1000, seed = "20270106")
    void recordsMatchReferenceThroughReuse(@ForAll @Size(max = 128) List<Integer> operations) {
        for (var backend : MemoryBackend.values()) {
            try (var scope = new MemoryScope(new MemoryBudget(BYTES), backend)) {
                var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
                var slab = GenerationalSlab.allocate(arena, CAPACITY, RECORD_BYTES)
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var handles = new ArrayList<Long>();
                var expected = new HashMap<Long, byte[]>();
                for (int operation : operations) {
                    if ((operation & 3) == 0) {
                        long handle = slab.tryAcquire();
                        if (handles.size() == CAPACITY) {
                            assertEquals(GenerationalSlots.NO_HANDLE, handle);
                        } else {
                            handles.add(handle);
                            expected.put(handle, new byte[RECORD_BYTES]);
                        }
                    } else if (!handles.isEmpty()) {
                        int index = Math.floorMod(operation, handles.size());
                        long handle = handles.get(index);
                        if ((operation & 3) == 1) {
                            assertTrue(slab.release(handle));
                            assertFalse(slab.isLive(handle));
                            handles.remove(index);
                            expected.remove(handle);
                        } else {
                            int offset = Math.floorMod(operation >>> 2, RECORD_BYTES);
                            byte value = (byte) operation;
                            slab.setByte(handle, offset, value);
                            expected.get(handle)[offset] = value;
                        }
                    }
                    assertEquals(handles.size(), slab.liveCount());
                    for (long handle : handles) {
                        for (int i = 0; i < RECORD_BYTES; i++) {
                            assertEquals(expected.get(handle)[i], slab.getByte(handle, i));
                        }
                    }
                }
            }
        }
    }
}
