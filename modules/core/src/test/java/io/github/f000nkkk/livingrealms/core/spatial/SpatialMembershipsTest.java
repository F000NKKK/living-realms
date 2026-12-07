package io.github.f000nkkk.livingrealms.core.spatial;

import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SpatialMembershipsTest {

    @Test
    void removesHeadMiddleAndTailAndReusesRows() {
        var budget = new MemoryBudget(SpatialMemberships.bytes(4));
        try (var rows = SpatialMemberships.create(4, budget).ok().toOptional().orElseThrow()) {
            int a = SpatialMemberships.row(1, 0);
            int b = SpatialMemberships.row(2, 1);
            int c = SpatialMemberships.row(3, ChunkZoneIndex.MAX_ZONE_CELLS - 1);
            assertEquals(a, rows.add(SpatialMemberships.EMPTY, a));
            assertEquals(b, rows.add(a, b));
            assertEquals(c, rows.add(b, c));
            assertEquals(3, SpatialMemberships.slot(c));
            assertEquals(b, rows.next(c));
            assertEquals(c, rows.remove(c, b));
            assertEquals(a, rows.next(c));
            assertEquals(a, rows.remove(c, c));
            assertEquals(SpatialMemberships.EMPTY, rows.remove(a, a));
            assertEquals(a, rows.add(SpatialMemberships.EMPTY, a));
            assertEquals(1, SpatialMemberships.slot(a));
            assertEquals(SpatialMemberships.EMPTY, rows.next(a));
            assertEquals(b, rows.add(a, b));
            assertEquals(b, rows.remove(b, a));
            assertEquals(SpatialMemberships.EMPTY, rows.next(b));
            assertEquals(SpatialMemberships.EMPTY, rows.remove(b, b));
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
