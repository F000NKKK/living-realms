package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.UUID;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBackend;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryScope;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenBirthQueueTest {
    private static final UUID HOME = new UUID(1, 2);
    private static final UUID FATHER = new UUID(3, 4);
    private static CitizenBirthEvent event(int mother, long day) {
        return CitizenBirthEvent.schedule(HOME, new UUID(5, mother), FATHER, day);
    }

    @Test
    void boundedQueueRotatesRetriesAndRemovesExactEvents() {
        for (var backend : MemoryBackend.values()) {
            int bytes = CitizenBirthQueue.memoryBytes(3);
            assertEquals(240, bytes);
            var budget = new MemoryBudget(bytes);
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(bytes).ok().toOptional().orElseThrow();
                var queue = CitizenBirthQueue.allocate(arena, 3).ok().toOptional().orElseThrow();
                var a = event(1, 0);
                var b = event(2, 1);
                var c = event(3, 2);
                assertTrue(queue.schedule(a).isOk());
                assertTrue(queue.schedule(a).isErrAnd(CitizenBirthQueue.Rejection.DUPLICATE_EVENT::equals));
                assertTrue(queue.schedule(event(1, 1)).isErrAnd(CitizenBirthQueue.Rejection.MOTHER_BUSY::equals));
                assertTrue(queue.schedule(b).isOk());
                assertTrue(queue.schedule(c).isOk());
                assertTrue(queue.schedule(event(4, 0)).isErrAnd(CitizenBirthQueue.Rejection.CAPACITY::equals));
                assertEquals(new CitizenBirthQueue.Report(0, 0, 0, 3), queue.process(0, 0, e -> {throw new AssertionError();}));
                assertEquals(new CitizenBirthQueue.Report(1, 0, 0, 3), queue.process(0, 1, e -> {throw new AssertionError();}));
                assertEquals(List.of(b,c,a), queue.snapshot());
                assertEquals(new CitizenBirthQueue.Report(1, 0, 0, 3), queue.process(500, 1, e -> CitizenBirthQueue.Outcome.RETRY));
                assertEquals(List.of(c,a,b), queue.snapshot());
                assertEquals(new CitizenBirthQueue.Report(1, 1, 0, 2), queue.process(500, 1, e -> CitizenBirthQueue.Outcome.COMPLETED));
                assertEquals(List.of(a,b), queue.snapshot());
                assertEquals(new CitizenBirthQueue.Report(2, 1, 1, 0), queue.process(500, 100,
                        e -> e.equals(a) ? CitizenBirthQueue.Outcome.CANCELLED : CitizenBirthQueue.Outcome.COMPLETED));
                assertTrue(queue.snapshot().isEmpty());
                assertTrue(queue.schedule(a).isOk());
                assertThrows(UnsupportedOperationException.class, () -> queue.snapshot().clear());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void invalidInputAndReentrantCallbacksCannotCorruptQueue() {
        assertThrows(IllegalArgumentException.class, () -> CitizenBirthQueue.memoryBytes(0));
        assertThrows(IllegalArgumentException.class, () -> CitizenBirthQueue.memoryBytes(-1));
        assertThrows(ArithmeticException.class, () -> CitizenBirthQueue.memoryBytes(Integer.MAX_VALUE));
        var budget = new MemoryBudget(80);
        try (var scope = new MemoryScope(budget, MemoryBackend.HEAP)) {
            var arena = scope.allocateArena(80).ok().toOptional().orElseThrow();
            assertTrue(CitizenBirthQueue.allocate(arena, 2).isErr());
            var queue = CitizenBirthQueue.allocate(arena, 1).ok().toOptional().orElseThrow();
            var a = event(1, 0);
            assertTrue(queue.schedule(a).isOk());
            assertThrows(NullPointerException.class, () -> queue.schedule(null));
            assertThrows(NullPointerException.class, () -> queue.process(0, 1, null));
            assertThrows(IllegalArgumentException.class, () -> queue.process(-1, 1, e -> CitizenBirthQueue.Outcome.RETRY));
            assertThrows(IllegalArgumentException.class, () -> queue.process(0, -1, e -> CitizenBirthQueue.Outcome.RETRY));
            assertThrows(IllegalStateException.class, () -> queue.process(500, 1, e -> {
                queue.schedule(event(2, 0)); return CitizenBirthQueue.Outcome.RETRY;
            }));
            assertThrows(IllegalStateException.class, () -> queue.process(500, 1, e -> {
                queue.process(500, 1, x -> CitizenBirthQueue.Outcome.RETRY); return CitizenBirthQueue.Outcome.RETRY;
            }));
            assertThrows(NullPointerException.class, () -> queue.process(500, 1, e -> null));
            assertEquals(List.of(a), queue.snapshot());
            assertEquals(1, queue.process(500, 1, e -> CitizenBirthQueue.Outcome.COMPLETED).completed());
        }
        assertEquals(0, budget.reservedBytes());
    }
}
