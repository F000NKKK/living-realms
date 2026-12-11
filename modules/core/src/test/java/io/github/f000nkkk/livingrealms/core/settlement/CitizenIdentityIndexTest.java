package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenIdentityIndexTest {
    @Test
    void exactKeysSurviveCollisionsAndBoundedAdmission() {
        for (var backend : MemoryBackend.values()) {
            var budget = new MemoryBudget(CitizenIdentityIndex.MEMORY_BYTES);
            CitizenIdentityIndex index;
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(CitizenIdentityIndex.MEMORY_BYTES).ok().toOptional().orElseThrow();
                index = CitizenIdentityIndex.allocate(arena).ok().toOptional().orElseThrow();
                assertEquals(0, index.size());
                assertEquals(-1L, index.handle(new UUID(0, 0)));
                assertFalse(index.tryPublish(new UUID(0, 0), -1));
                // All these distinct keys hash to the same initial slot.
                for (int i = 0; i < CitizenPopulation.MAX_ADMISSION_ROWS; i++) {
                    var id = new UUID(Long.rotateLeft(i, 17), i);
                    long handle = ((long) i << 32) | i;
                    index.publish(id, handle);
                    assertEquals(handle, index.handle(id));
                }
                assertEquals(CitizenPopulation.MAX_ADMISSION_ROWS, index.size());
                assertFalse(index.tryPublish(new UUID(0, 0), 999));
                assertThrows(IllegalStateException.class, () -> index.publish(new UUID(0, 0), 999));
                long collision = 1;
                while ((io.github.f000nkkk.livingrealms.foundation.identity.HashMix.longToInt(
                        Long.rotateLeft(collision, 17)) & 511) != 0) collision++;
                assertEquals(-1L, index.handle(new UUID(0, collision)));
                assertFalse(index.tryPublish(new UUID(17, 0), 1));
                assertEquals(-1L, index.handle(new UUID(17, 0)));
                assertEquals(-1L, index.handle(new UUID(0, 999)));
                assertEquals(0L, index.handle(new UUID(0, 0)));
                assertThrows(NullPointerException.class, () -> index.handle(null));
                assertThrows(NullPointerException.class, () -> index.tryPublish(null, 0));
            }
            assertEquals(0, budget.reservedBytes());
            assertThrows(IllegalStateException.class, index::size);
        }
    }

    @Test
    void failedAllocationDoesNotConsumeArena() {
        var budget = new MemoryBudget(64);
        try (var scope = new MemoryScope(budget, MemoryBackend.HEAP)) {
            var arena = scope.allocateArena(64).ok().toOptional().orElseThrow();
            assertTrue(CitizenIdentityIndex.allocate(arena).isErr());
            assertEquals(0, arena.usedBytes());
        }
        assertEquals(0, budget.reservedBytes());
        assertThrows(NullPointerException.class, () -> CitizenIdentityIndex.allocate(null));
    }
}
