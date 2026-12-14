package io.github.f000nkkk.livingrealms.core.settlement;

/** Pure nutrition policy: no world clock, native inventory, or persistence dependency.
 * Call only after a daily food debit has been confirmed. Unknown ration (-1) is not hunger.
 */
public final class CitizenNutritionPolicy {
    public static final int MAX_DEBT = 12;
    private static final int FULL = CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN;

    private CitizenNutritionPolicy() {}

    public static boolean validDebt(int debt) {
        return debt >= 0 && debt <= MAX_DEBT;
    }

    /** One confirmed observation, not an elapsed-day calculation. */
    public static int nextDebt(int previous, int units) {
        requireValid(previous, units);
        if (units < 0) return previous;
        return units == FULL
                ? Math.max(0, previous - FULL)
                : Math.min(MAX_DEBT, previous + FULL - units);
    }

    /** Effective ration for work timing only; never changes the real food receipt. */
    public static int workUnits(int debt, int units) {
        requireValid(debt, units);
        if (units < 0) return units;
        int penalty = (debt * FULL + MAX_DEBT - 1) / MAX_DEBT;
        return Math.min(units, FULL - penalty);
    }

    private static void requireValid(int debt, int units) {
        if (!validDebt(debt) || units < -1 || units > FULL) {
            throw new IllegalArgumentException("Invalid citizen nutrition observation");
        }
    }
}
