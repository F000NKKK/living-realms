package io.github.f000nkkk.livingrealms.core.settlement;

/** Derived player objective, not a quest save or a source of construction permission. */
public final class SettlementDevelopment {
    private SettlementDevelopment() {}

    public enum Next {
        FOUND_POPULATION, PLACE_RESIDENTS, VERIFY_HOMES, ASSIGN_STOCK,
        FINISH_BUILD, BUILD_HOME, FURNISH_OR_EXPAND, HOUSING_READY
    }

    /** Beds count only verified registered homes; reserve one extra place for future growth. */
    public record Housing(long residents, long waiting, long expectedBirths, int homes,
            long verifiedBeds, int unknownHomes, boolean stockAssigned, boolean buildActive) {
        public Housing {
            if (residents < 0 || waiting < 0 || waiting > residents || expectedBirths < 0
                    || homes < 0 || verifiedBeds < 0 || unknownHomes < 0) {
                throw new IllegalArgumentException("Invalid settlement development counts");
            }
            Math.addExact(Math.addExact(residents, expectedBirths), 1);
        }

        public long targetBeds() { return residents + expectedBirths + 1; }

        public long missingBeds() { return Math.max(0, targetBeds() - verifiedBeds); }

        public Next next() {
            if (residents == 0) return Next.FOUND_POPULATION;
            if (waiting > 0) return Next.PLACE_RESIDENTS;
            if (missingBeds() == 0) return Next.HOUSING_READY;
            if (buildActive) return Next.FINISH_BUILD;
            if (unknownHomes > 0) return Next.VERIFY_HOMES;
            if (homes > 0) return Next.FURNISH_OR_EXPAND;
            if (!stockAssigned) return Next.ASSIGN_STOCK;
            return Next.BUILD_HOME;
        }
    }

    public enum FoodNext { REGISTER, VERIFY, STOCKPILE, READY }

    /** The same reserve as demographic conception, including one additional resident. */
    public record Food(long targetPopulation, boolean registered, boolean verified, long units) {
        public Food {
            if (targetPopulation < 1 || units < 0 || (verified && !registered)) {
                throw new IllegalArgumentException("Invalid food observation");
            }
            Math.multiplyExact(targetPopulation, (long) CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN
                    * CitizenResourcePolicy.RESERVE_DAYS);
        }

        public long targetUnits() {
            return targetPopulation * CitizenResourcePolicy.FOOD_UNITS_PER_CITIZEN
                    * CitizenResourcePolicy.RESERVE_DAYS;
        }

        public long missingUnits() { return Math.max(0, targetUnits() - units); }

        public FoodNext next() {
            if (!registered) return FoodNext.REGISTER;
            if (!verified) return FoodNext.VERIFY;
            return missingUnits() == 0 ? FoodNext.READY : FoodNext.STOCKPILE;
        }
    }
}
