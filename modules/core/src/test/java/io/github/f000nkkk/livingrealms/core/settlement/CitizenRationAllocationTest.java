package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenRationAllocationTest {
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);
    private static final UUID C = new UUID(0, 3);
    private static final List<UUID> ROSTER = List.of(A, B, C);

    @Test
    void everyConsumedUnitIsAssignedExactlyOnceAndRemainderRotates() {
        for (int consumed = 0; consumed <= 9; consumed++) {
            for (long day = 0; day < 9; day++) {
                int sum = 0;
                for (var citizen : ROSTER) {
                    int units = CitizenRationAllocation.units(ROSTER, day, consumed, citizen);
                    assertTrue(units >= 0 && units <= 3);
                    sum += units;
                }
                assertEquals(consumed, sum);
            }
        }
        assertEquals(2, CitizenRationAllocation.units(ROSTER, 0, 4, A));
        assertEquals(1, CitizenRationAllocation.units(ROSTER, 1, 4, A));
        assertEquals(2, CitizenRationAllocation.units(ROSTER, 1, 4, B));
        assertEquals(2, CitizenRationAllocation.units(ROSTER, 2, 4, C));
    }

    @Test
    void unknownMembershipAndInvalidReceiptsNeverBecomeHunger() {
        assertTrue(CitizenRationAllocation.validRoster(ROSTER));
        assertTrue(CitizenRationAllocation.validRoster(List.of()));
        assertFalse(CitizenRationAllocation.validRoster(List.of(B, A)));
        assertFalse(CitizenRationAllocation.validRoster(List.of(A, A)));
        assertFalse(CitizenRationAllocation.validRoster(java.util.Arrays.asList(A, null)));
        assertEquals(-1, CitizenRationAllocation.units(ROSTER, 0, 0, new UUID(1, 1)));
        assertEquals(-1, CitizenRationAllocation.units(ROSTER, -1, 0, A));
        assertEquals(-1, CitizenRationAllocation.units(ROSTER, 0, -1, A));
        assertEquals(-1, CitizenRationAllocation.units(ROSTER, 0, 10, A));
        assertEquals(-1, CitizenRationAllocation.units(List.of(), 0, 0, A));
        assertEquals(0, CitizenRationAllocation.units(ROSTER, 0, 0, A));
    }

    @Test
    void fatigueSlowsWorkWithoutProhibitingRecoveryOrOverflowing() {
        assertEquals(12, CitizenRationAllocation.workTicks(12, -1));
        assertEquals(12, CitizenRationAllocation.workTicks(12, 3));
        assertEquals(14, CitizenRationAllocation.workTicks(12, 2));
        assertEquals(16, CitizenRationAllocation.workTicks(12, 1));
        assertEquals(18, CitizenRationAllocation.workTicks(12, 0));
        assertEquals(5, CitizenRationAllocation.workTicks(3, 0));
        assertEquals(0, CitizenRationAllocation.workTicks(0, 0));
        assertEquals(Long.MAX_VALUE, CitizenRationAllocation.workTicks(Long.MAX_VALUE, 0));
    }
}
