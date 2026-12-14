package io.github.f000nkkk.livingrealms.core.settlement;

import static java.util.Objects.requireNonNull;

/** Independent meal mobility is not employment or reproductive eligibility. */
public final class CitizenMealPolicy {
    private CitizenMealPolicy() {}

    /** Infants require caregiver delivery, not an independent stock route.
     * Threshold comparison avoids overflowing an extreme saved birth date.
     */
    public static boolean independentVisit(CitizenLifeProfile life, long day) {
        requireNonNull(life);
        return day >= 0 && life.birthDay() <= day - CitizenLifeProfile.CHILD_AGE_DAYS;
    }
}
