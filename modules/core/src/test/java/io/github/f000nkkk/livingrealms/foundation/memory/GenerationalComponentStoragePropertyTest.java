package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.Size;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;

final class GenerationalComponentStoragePropertyTest {

    private static final int CAPACITY = 16;
    private static final int BYTES = 1024;

    @Property(tries = 1000, seed = "20270108")
    void componentValuesFollowHandlesThroughDenseMoves(@ForAll @Size(max = 128) List<Integer> operations) {
        for (var backend : MemoryBackend.values()) {
            try (var scope = new MemoryScope(new MemoryBudget(BYTES), backend)) {
                var arena = scope.allocateArena(BYTES).unwrapOrElse(error -> { throw new AssertionError(error); });
                var storage = GenerationalComponentStorage.allocate(arena, CAPACITY,
                        List.of(ArenaColumnType.INT, ArenaColumnType.LONG))
                        .unwrapOrElse(error -> { throw new AssertionError(error); });
                var live = new ArrayList<Long>();
                var expected = new HashMap<Long, Integer>();
                for (int operation : operations) {
                    if ((operation & 3) == 0) {
                        long handle = storage.tryAcquire();
                        if (live.size() == CAPACITY) {
                            assertEquals(GenerationalSlots.NO_HANDLE, handle);
                        } else {
                            assertEquals(0, storage.getInt(handle, 0));
                            assertEquals(0L, storage.getLong(handle, 1));
                            live.add(handle);
                            expected.put(handle, 0);
                        }
                    } else if (!live.isEmpty()) {
                        int index = Math.floorMod(operation, live.size());
                        long handle = live.get(index);
                        if ((operation & 3) == 1) {
                            assertTrue(storage.release(handle));
                            assertFalse(storage.isLive(handle));
                            live.set(index, live.getLast());
                            live.removeLast();
                            expected.remove(handle);
                        } else {
                            storage.setInt(handle, 0, operation);
                            storage.setLong(handle, 1, (long) operation * operation);
                            expected.put(handle, operation);
                        }
                    }
                    assertEquals(live.size(), storage.size());
                    for (int row = 0; row < live.size(); row++) {
                        long handle = live.get(row);
                        int value = expected.get(handle);
                        assertEquals(row, storage.denseIndex(handle));
                        assertEquals((int) handle, storage.entityIndexAt(row));
                        assertEquals(value, storage.getInt(handle, 0));
                        assertEquals((long) value * value, storage.getLong(handle, 1));
                    }
                }
            }
        }
    }
}
