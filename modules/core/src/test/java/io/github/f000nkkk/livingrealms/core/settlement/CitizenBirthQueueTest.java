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
            assertEquals(648, bytes);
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
                assertFalse(queue.hasDueWithin(500, 0));
                assertFalse(queue.hasDueWithin(a.dueDay() - 1, 100));
                assertTrue(queue.hasDueWithin(a.dueDay(), 1));
                assertEquals(List.of(a,b,c), queue.snapshot());
                assertEquals(new CitizenBirthQueue.Report(0, 0, 0, 3), queue.process(0, 0, e -> {throw new AssertionError();}));
                assertEquals(new CitizenBirthQueue.Report(1, 0, 0, 3), queue.process(0, 1, e -> {throw new AssertionError();}));
                assertEquals(List.of(b,c,a), queue.snapshot());
                assertFalse(queue.hasDueWithin(a.dueDay(), 2));
                assertTrue(queue.hasDueWithin(a.dueDay(), 3));
                assertEquals(List.of(b,c,a), queue.snapshot());
                assertEquals(new CitizenBirthQueue.Report(1, 0, 0, 3), queue.process(500, 1, e -> CitizenBirthQueue.Outcome.RETRY));
                assertEquals(List.of(c,a,b), queue.snapshot());
                assertEquals(new CitizenBirthQueue.Report(1, 1, 0, 2), queue.process(500, 1, e -> CitizenBirthQueue.Outcome.COMPLETED));
                assertEquals(List.of(a,b), queue.snapshot());
                assertEquals(new CitizenBirthQueue.Report(2, 1, 1, 0), queue.process(500, 100,
                        e -> e.equals(a) ? CitizenBirthQueue.Outcome.CANCELLED : CitizenBirthQueue.Outcome.COMPLETED));
                assertTrue(queue.snapshot().isEmpty());
                assertFalse(queue.hasDueWithin(500, 100));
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
        int bytes = CitizenBirthQueue.memoryBytes(1);
        var budget = new MemoryBudget(bytes);
        try (var scope = new MemoryScope(budget, MemoryBackend.HEAP)) {
            var arena = scope.allocateArena(bytes).ok().toOptional().orElseThrow();
            assertTrue(CitizenBirthQueue.allocate(arena, 2).isErr());
            assertEquals(0, arena.usedBytes());
            var queue = CitizenBirthQueue.allocate(arena, 1).ok().toOptional().orElseThrow();
            var a = event(1, 0);
            assertTrue(queue.schedule(a).isOk());
            assertThrows(NullPointerException.class, () -> queue.schedule(null));
            assertThrows(NullPointerException.class, () -> queue.process(0, 1, null));
            assertThrows(IllegalArgumentException.class, () -> queue.hasDueWithin(-1, 1));
            assertThrows(IllegalArgumentException.class, () -> queue.hasDueWithin(0, -1));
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
    @Test
    void indexedQueueMatchesIndependentOrderedModelUnderMixedLifecycle() {
        for (var backend : MemoryBackend.values()) {
            int capacity = 127;
            int bytes = CitizenBirthQueue.memoryBytes(capacity);
            var budget = new MemoryBudget(bytes);
            try (var scope = new MemoryScope(budget, backend)) {
                var arena = scope.allocateArena(bytes).ok().toOptional().orElseThrow();
                var queue = CitizenBirthQueue.allocate(arena, capacity).ok().toOptional().orElseThrow();
                assertEquals(bytes, arena.usedBytes());
                var model = new java.util.ArrayList<CitizenBirthEvent>();
                var random = new java.util.Random(0xB17A51L);
                int cursor = 0;
                long day = 0;
                int admitted = 0, completed = 0, cancelled = 0;
                for (int step = 0; step < 10000; step++) {
                    if (random.nextInt(3) != 0) {
                        var candidate = event(random.nextInt(192), random.nextInt(1200));
                        CitizenBirthQueue.Rejection refusal = null;
                        if (model.stream().anyMatch(e -> e.id().equals(candidate.id()))) {
                            refusal = CitizenBirthQueue.Rejection.DUPLICATE_EVENT;
                        } else if (model.stream().anyMatch(e -> e.mother().equals(candidate.mother()))) {
                            refusal = CitizenBirthQueue.Rejection.MOTHER_BUSY;
                        } else if (model.size() == capacity) {
                            refusal = CitizenBirthQueue.Rejection.CAPACITY;
                        }
                        var result = queue.schedule(candidate);
                        if (refusal == null) {
                            assertEquals(candidate, result.ok().toOptional().orElseThrow());
                            model.add(candidate);
                            admitted++;
                        } else {
                            assertEquals(refusal, result.err().toOptional().orElseThrow());
                        }
                    } else {
                        day += random.nextInt(3);
                        int limit = random.nextInt(8);
                        int inspections = Math.min(limit, model.size());
                        boolean due = false;
                        for (int i = 0; i < inspections; i++) {
                            due |= model.get((cursor + i) % model.size()).isDue(day);
                        }
                        assertEquals(due, queue.hasDueWithin(day, limit));
                        int done = 0, dropped = 0;
                        var expectedCallbacks = new java.util.ArrayList<CitizenBirthEvent>();
                        for (int i = 0; i < inspections; i++) {
                            var current = model.get(cursor);
                            var outcome = current.isDue(day) ? outcome(current) : CitizenBirthQueue.Outcome.RETRY;
                            if (current.isDue(day)) expectedCallbacks.add(current);
                            if (outcome == CitizenBirthQueue.Outcome.RETRY) {
                                cursor = (cursor + 1) % model.size();
                            } else {
                                if (outcome == CitizenBirthQueue.Outcome.COMPLETED) done++;
                                else dropped++;
                                model.remove(cursor);
                                if (cursor == model.size()) cursor = 0;
                            }
                        }
                        var actualCallbacks = new java.util.ArrayList<CitizenBirthEvent>();
                        assertEquals(new CitizenBirthQueue.Report(inspections, done, dropped, model.size()),
                                queue.process(day, limit, current -> {
                                    actualCallbacks.add(current);
                                    return outcome(current);
                                }));
                        assertEquals(expectedCallbacks, actualCallbacks);
                        completed += done;
                        cancelled += dropped;
                    }
                    var expected = new java.util.ArrayList<CitizenBirthEvent>();
                    for (int i = 0; i < model.size(); i++) expected.add(model.get((cursor + i) % model.size()));
                    assertEquals(expected, queue.snapshot(), "inspection order at " + step);
                    assertEquals(model.size(), queue.size());
                    for (var live : model) assertTrue(queue.containsId(live.id()));
                    assertFalse(queue.containsId(new UUID(0, 0)));
                    assertEquals(bytes, budget.reservedBytes());
                }
                assertTrue(admitted > 500);
                assertTrue(completed > 100);
                assertTrue(cancelled > 100);
                assertEquals(model.size(), queue.process(5000, capacity,
                        e -> CitizenBirthQueue.Outcome.COMPLETED).completed());
                assertEquals(List.of(), queue.snapshot());
                assertTrue(queue.schedule(event(1, 0)).isOk());
                assertTrue(queue.containsId(event(1, 0).id()));
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    private static CitizenBirthQueue.Outcome outcome(CitizenBirthEvent event) {
        return switch (Math.floorMod(event.mother().getLeastSignificantBits(), 5)) {
            case 0 -> CitizenBirthQueue.Outcome.RETRY;
            case 1 -> CitizenBirthQueue.Outcome.CANCELLED;
            default -> CitizenBirthQueue.Outcome.COMPLETED;
        };
    }

    @Test
    void settlementCountsFollowRingRotationRemovalAndSlotReuse() {
        var other = new UUID(1, 3);
        var unknown = new UUID(2, 2);
        for (var backend : MemoryBackend.values()) {
            int bytes = CitizenBirthQueue.memoryBytes(3);
            var budget = new MemoryBudget(bytes);
            try (var scope = new MemoryScope(budget, backend)) {
                var queue = CitizenBirthQueue.allocate(scope.allocateArena(bytes).ok().toOptional().orElseThrow(), 3)
                        .ok().toOptional().orElseThrow();
                assertEquals(0, queue.countFor(HOME));
                assertEquals(java.util.Map.of(), queue.countBySettlement());
                var a = event(1, 0);
                var b = CitizenBirthEvent.schedule(other, new UUID(5, 2), FATHER, 0);
                var c = event(3, 0);
                for (var e : List.of(a, b, c)) assertTrue(queue.schedule(e).isOk());
                var counts = queue.countBySettlement();
                assertEquals(java.util.Map.of(HOME, 2, other, 1), counts);
                assertEquals(2, queue.countFor(HOME));
                assertEquals(1, queue.countFor(other));
                assertEquals(0, queue.countFor(unknown));
                assertThrows(NullPointerException.class, () -> queue.countFor(null));
                assertThrows(UnsupportedOperationException.class, counts::clear);
                queue.process(500, 1, e -> CitizenBirthQueue.Outcome.RETRY);
                assertEquals(counts, queue.countBySettlement());
                queue.process(500, 1, e -> CitizenBirthQueue.Outcome.CANCELLED);
                assertEquals(0, queue.countFor(other));
                assertEquals(java.util.Map.of(HOME, 2), queue.countBySettlement());
                assertTrue(queue.schedule(b).isOk());
                assertEquals(counts, queue.countBySettlement());
                queue.process(500, 3, e -> CitizenBirthQueue.Outcome.COMPLETED);
                assertEquals(java.util.Map.of(), queue.countBySettlement());
                assertEquals(0, queue.countFor(HOME));
                assertEquals(java.util.Map.of(HOME, 2, other, 1), counts);
            }
            assertEquals(0, budget.reservedBytes());
        }
    }

    @Test
    void traversalPreservesInspectionOrderAndRecoversAfterVisitorFailure() throws java.io.IOException {
        for (var backend : MemoryBackend.values()) {
            int bytes = CitizenBirthQueue.memoryBytes(3);
            var budget = new MemoryBudget(bytes);
            try (var scope = new MemoryScope(budget, backend)) {
                var queue = CitizenBirthQueue.allocate(scope.allocateArena(bytes).ok().toOptional().orElseThrow(), 3)
                        .ok().toOptional().orElseThrow();
                var a = event(1, 0);
                var b = event(2, 0);
                var c = event(3, 0);
                for (var birth : List.of(a, b, c)) assertTrue(queue.schedule(birth).isOk());
                queue.process(500, 1, e -> CitizenBirthQueue.Outcome.RETRY);
                var expected = List.of(b, c, a);
                var visited = new java.util.ArrayList<CitizenBirthEvent>();
                queue.visit(visited::add);
                assertEquals(expected, visited);
                assertThrows(IllegalStateException.class, () -> queue.visit(e -> queue.visit(x -> {})));
                assertThrows(IllegalStateException.class, () -> queue.process(500, 1, e -> {
                    assertThrows(IllegalStateException.class, () -> queue.visit(x -> {}));
                    throw new IllegalStateException("handler stopped");
                }));
                var failure = new java.io.IOException("checkpoint write failed");
                assertSame(failure, assertThrows(java.io.IOException.class, () -> queue.visit(e -> {
                    if (e.equals(c)) throw failure;
                })));
                assertEquals(expected, queue.snapshot());
                visited.clear();
                queue.visit(visited::add);
                assertEquals(expected, visited);
                assertEquals(3, queue.process(500, 3, e -> CitizenBirthQueue.Outcome.COMPLETED).completed());
                assertEquals(List.of(), queue.snapshot());
            }
            assertEquals(0, budget.reservedBytes());
        }
    }
}
