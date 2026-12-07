package io.github.f000nkkk.livingrealms.core.spatial;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SpatialQueryScratchTest {

    @Test
    void slotsAndVisitedSetReuseOneReservation() {
        var budget = new MemoryBudget(36);
        var scratch = SpatialQueryScratch.create(3, budget).ok().toOptional().orElseThrow();
        try (scratch) {
            assertEquals(36, budget.reservedBytes());
            int a = scratch.acquire();
            int b = scratch.acquire();
            int c = scratch.acquire();
            assertNotEquals(a, b);
            assertNotEquals(b, c);
            assertNotEquals(a, c);
            for (int round = 0; round < 1000; round++) {
                scratch.begin();
                assertTrue(scratch.firstVisit(a));
                assertFalse(scratch.firstVisit(a));
                assertTrue(scratch.firstVisit(b));
                assertTrue(scratch.firstVisit(c));
                scratch.release(c);
                assertEquals(c, scratch.acquire());
                assertEquals(36, budget.reservedBytes());
            }
        }
        assertEquals(0, budget.reservedBytes());
        assertEquals(0, budget.snapshot().activeReservations());
    }

    @Test
    void refusesInvalidCapacityAndInsufficientBudgetWithoutLeaking() {
        var budget = new MemoryBudget(11);
        assertTrue(SpatialQueryScratch.create(0, budget).isErr());
        assertTrue(SpatialQueryScratch.create(SpatialQueryScratch.MAX_CAPACITY + 1, budget).isErr());
        assertTrue(SpatialQueryScratch.create(1, budget).isErr());
        assertEquals(0, budget.reservedBytes());
        assertThrows(NullPointerException.class, () -> SpatialQueryScratch.create(1, null));
    }
}
