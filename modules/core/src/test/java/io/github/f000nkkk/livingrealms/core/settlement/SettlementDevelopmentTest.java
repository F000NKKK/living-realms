package io.github.f000nkkk.livingrealms.core.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import static io.github.f000nkkk.livingrealms.core.settlement.SettlementDevelopment.Next.*;

final class SettlementDevelopmentTest {
    private static SettlementDevelopment.Housing housing(long residents, long waiting, long births,
            int homes, long beds, int unknown, boolean stock, boolean active) {
        return new SettlementDevelopment.Housing(residents, waiting, births, homes, beds, unknown, stock, active);
    }

    @Test
    void guidesFounderFromPlacementToFurnishedHousingAndOneSpareBed() {
        assertEquals(FOUND_POPULATION, housing(0, 0, 0, 0, 0, 0, false, false).next());
        assertEquals(PLACE_RESIDENTS, housing(4, 1, 0, 0, 0, 0, false, false).next());
        assertEquals(ASSIGN_STOCK, housing(4, 0, 0, 0, 0, 0, false, false).next());
        assertEquals(BUILD_HOME, housing(4, 0, 0, 0, 0, 0, true, false).next());
        assertEquals(FINISH_BUILD, housing(4, 0, 0, 0, 0, 0, true, true).next());
        assertEquals(FURNISH_OR_EXPAND, housing(4, 0, 0, 1, 0, 0, true, false).next());
        var incomplete = housing(4, 0, 0, 2, 4, 0, true, false);
        assertEquals(5, incomplete.targetBeds());
        assertEquals(1, incomplete.missingBeds());
        assertEquals(FURNISH_OR_EXPAND, incomplete.next());
        assertEquals(HOUSING_READY, housing(4, 0, 0, 2, 5, 0, true, false).next());
    }

    @Test
    void pendingBirthsAndRemovedBedsReopenObjective() {
        assertEquals(HOUSING_READY, housing(4, 0, 1, 2, 6, 0, true, false).next());
        assertEquals(HOUSING_READY, housing(5, 0, 0, 2, 6, 0, true, false).next());
        var loss = housing(5, 0, 0, 2, 4, 0, true, false);
        assertEquals(2, loss.missingBeds());
        assertEquals(FURNISH_OR_EXPAND, loss.next());
        assertEquals(0, housing(5, 0, 0, 3, 10, 0, true, false).missingBeds());
    }

    @Test
    void unverifiedHomesDoNotCountAsBedsOrPreventAlreadyVerifiedCapacity() {
        assertEquals(VERIFY_HOMES, housing(4, 0, 0, 1, 0, 1, true, false).next());
        assertEquals(VERIFY_HOMES, housing(4, 0, 0, 0, 0, 1, true, false).next());
        assertEquals(HOUSING_READY, housing(4, 0, 0, 3, 5, 1, true, false).next());
        assertThrows(IllegalArgumentException.class, () -> housing(4, 5, 0, 0, 0, 0, false, false));
        assertThrows(IllegalArgumentException.class, () -> housing(4, 0, 0, 1, -1, 0, true, false));
        assertThrows(ArithmeticException.class, () -> housing(Long.MAX_VALUE, 0, 0, 0, 0, 0, false, false));
    }
}
