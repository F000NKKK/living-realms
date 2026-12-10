package io.github.f000nkkk.livingrealms.core.settlement;

/** Pure economic admission; callers supply authoritative inventory observations.
 * Unknown observations are not equivalent to available resources.
 */
public final class CitizenResourcePolicy {
    public static final int FOOD_UNITS_PER_CITIZEN = 3;
    public static final int RESERVE_DAYS = 7;

    private CitizenResourcePolicy() {}

    public record Supply(boolean verified, long foodUnits, int beds, int residents, int pendingBirths) {
        public Supply {
            if (foodUnits < 0 || beds < 0 || residents < 0 || pendingBirths < 0) {
                throw new IllegalArgumentException("Negative demographic supply");
            }
        }
    }

    public enum Decision { AVAILABLE, UNKNOWN, NO_HOUSING, NO_FOOD }

    public static Decision conception(Supply supply) {
        return evaluate(supply, 1);
    }

    /** The due child already occupies one pending reservation. */
    public static Decision delivery(Supply supply) {
        return evaluate(supply, 0);
    }

    private static Decision evaluate(Supply supply, int additional) {
        if (!supply.verified()) return Decision.UNKNOWN;
        long population = (long) supply.residents() + supply.pendingBirths() + additional;
        if (population > supply.beds()) return Decision.NO_HOUSING;
        long required = population * FOOD_UNITS_PER_CITIZEN * RESERVE_DAYS;
        return supply.foodUnits() < required ? Decision.NO_FOOD : Decision.AVAILABLE;
    }
}
