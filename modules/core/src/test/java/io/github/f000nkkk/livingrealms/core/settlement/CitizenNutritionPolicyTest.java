package io.github.f000nkkk.livingrealms.core.settlement;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenNutritionPolicyTest {
    @Test
    void everyValidObservationHasAnExactBoundedTransition() {
        int[][] expected = {
            {0, 3, 2, 1, 0},
            {1, 4, 3, 2, 0},
            {2, 5, 4, 3, 0},
            {3, 6, 5, 4, 0},
            {4, 7, 6, 5, 1},
            {5, 8, 7, 6, 2},
            {6, 9, 8, 7, 3},
            {7, 10, 9, 8, 4},
            {8, 11, 10, 9, 5},
            {9, 12, 11, 10, 6},
            {10, 12, 12, 11, 7},
            {11, 12, 12, 12, 8},
            {12, 12, 12, 12, 9}
        };
        assertEquals(12, CitizenNutritionPolicy.MAX_DEBT);
        for (int debt = 0; debt <= 12; debt++) {
            assertTrue(CitizenNutritionPolicy.validDebt(debt));
            for (int units = -1; units <= 3; units++) {
                assertEquals(expected[debt][units + 1], CitizenNutritionPolicy.nextDebt(debt, units));
            }
        }
    }

    @Test
    void effectiveWorkRationUsesTheMoreRestrictiveOfDailyFoodAndDebt() {
        int[] ceiling = {3, 2, 2, 2, 2, 1, 1, 1, 1, 0, 0, 0, 0};
        for (int debt = 0; debt <= 12; debt++) {
            assertEquals(-1, CitizenNutritionPolicy.workUnits(debt, -1));
            for (int units = 0; units <= 3; units++) {
                int effective = CitizenNutritionPolicy.workUnits(debt, units);
                assertEquals(Math.min(units, ceiling[debt]), effective);
                assertEquals(18 - 2 * effective, CitizenRationAllocation.workTicks(12, effective));
            }
        }
    }

    @Test
    void invalidObservationsAreRejectedRatherThanClampedIntoValidHunger() {
        assertFalse(CitizenNutritionPolicy.validDebt(-1));
        assertFalse(CitizenNutritionPolicy.validDebt(13));
        for (int debt : new int[]{Integer.MIN_VALUE, -1, 13, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> CitizenNutritionPolicy.nextDebt(debt, 0));
            assertThrows(IllegalArgumentException.class, () -> CitizenNutritionPolicy.workUnits(debt, -1));
        }
        for (int units : new int[]{Integer.MIN_VALUE, -2, 4, Integer.MAX_VALUE}) {
            assertThrows(IllegalArgumentException.class, () -> CitizenNutritionPolicy.nextDebt(0, units));
            assertThrows(IllegalArgumentException.class, () -> CitizenNutritionPolicy.workUnits(0, units));
        }
    }
}
