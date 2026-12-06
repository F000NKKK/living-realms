package io.github.f000nkkk.livingrealms.foundation.memory;

import java.util.List;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;
import net.jqwik.api.constraints.IntRange;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class ArenaBatchPropertyTest {

    private static final int CAPACITY = 256;

    @Property(tries = 1000, seed = "20261230")
    void batchMatchesSequentialLayoutOrLeavesCursorUnchanged(
            @ForAll @IntRange(min = 1, max = 64) int bytes,
            @ForAll @IntRange(min = 1, max = 64) int longs) {
        for (var backend : MemoryBackend.values()) {
            try (var scope = new MemoryScope(new MemoryBudget(CAPACITY), backend)) {
                var arena = scope.allocateArena(CAPACITY).unwrapOrElse(error -> { throw new AssertionError(error); });
                int expected = ((bytes + Long.BYTES - 1) / Long.BYTES) * Long.BYTES + longs * Long.BYTES;
                var result = arena.allocateBatch(List.of(new ArenaColumnRequest(ArenaColumnType.BYTE, bytes),
                        new ArenaColumnRequest(ArenaColumnType.LONG, longs)));
                assertEquals(expected <= CAPACITY, result.isOk());
                assertEquals(expected <= CAPACITY ? expected : 0, arena.usedBytes());
            }
        }
    }
}
