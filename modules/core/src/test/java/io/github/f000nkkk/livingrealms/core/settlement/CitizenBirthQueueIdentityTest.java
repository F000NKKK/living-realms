package io.github.f000nkkk.livingrealms.core.settlement;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenBirthQueueIdentityTest {
    @Test
    void reservedIdentityLookupIsExactAcrossBothBackends() {
        for (var backend : MemoryBackend.values()) {
            int bytes = CitizenBirthQueue.memoryBytes(2);
            var budget = new MemoryBudget(bytes);
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(bytes).ok().toOptional().orElseThrow();
                var queue = CitizenBirthQueue.allocate(arena, 2).ok().toOptional().orElseThrow();
                var event = CitizenBirthEvent.schedule(new UUID(1, 2), new UUID(3, 4), new UUID(5, 6), 0);
                assertFalse(queue.containsId(event.id()));
                assertTrue(queue.schedule(event).isOk());
                assertTrue(queue.containsId(event.id()));
                assertFalse(queue.containsId(new UUID(event.id().getMostSignificantBits() ^ 1, event.id().getLeastSignificantBits())));
                assertFalse(queue.containsId(new UUID(event.id().getMostSignificantBits(), event.id().getLeastSignificantBits() ^ 1)));
                assertThrows(NullPointerException.class, () -> queue.containsId(null));
                assertEquals(1, queue.process(event.dueDay(), 1, ignored -> CitizenBirthQueue.Outcome.CANCELLED).cancelled());
                assertFalse(queue.containsId(event.id()));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
