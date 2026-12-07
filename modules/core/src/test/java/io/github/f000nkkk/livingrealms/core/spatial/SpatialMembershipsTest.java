package io.github.f000nkkk.livingrealms.core.spatial;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SpatialMembershipsTest {

    @Test
    void removesHeadMiddleAndTailAndReusesRows() {
        var budget = new MemoryBudget(SpatialMemberships.bytes(1));
        try (var rows = SpatialMemberships.create(1, budget).ok().toOptional().orElseThrow()) {
            int a = rows.add(SpatialMemberships.EMPTY, 1);
            int b = rows.add(a, 2);
            int c = rows.add(b, 3);
            assertEquals(3, rows.slot(c));
            assertEquals(b, rows.next(c));
            assertEquals(c, rows.remove(c, 2));
            assertEquals(a, rows.next(c));
            assertEquals(a, rows.remove(c, 3));
            assertEquals(SpatialMemberships.EMPTY, rows.remove(a, 1));
            int reused = rows.add(SpatialMemberships.EMPTY, 4);
            assertEquals(a, reused);
            assertEquals(4, rows.slot(reused));
            assertEquals(SpatialMemberships.EMPTY, rows.next(reused));
        }
        assertEquals(0L, budget.reservedBytes());
    }

    @Test
    void refusesInvalidCapacityAndInsufficientBudget() {
        var budget = new MemoryBudget(SpatialMemberships.bytes(1) - 1);
        assertTrue(SpatialMemberships.create(0, budget).isErr());
        assertTrue(SpatialMemberships.create(SpatialMemberships.MAX_ZONE_CAPACITY + 1, budget).isErr());
        assertTrue(SpatialMemberships.create(1, budget).isErr());
        assertThrows(NullPointerException.class, () -> SpatialMemberships.create(1, null));
        assertEquals(0L, budget.reservedBytes());
    }

    @Test
    void failedSecondArenaRollsBackFirstReservation() {
        var budget = new MemoryBudget(SpatialZoneRegistry.indexMemoryBytes(1) - 1);
        assertTrue(ChunkZoneIndex.create(1, budget).isErr());
        assertEquals(0L, budget.reservedBytes());
        assertEquals(0L, budget.snapshot().activeReservations());
        assertTrue(ChunkZoneIndex.create(0, budget).isErr());
    }
}
