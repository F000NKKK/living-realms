package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.ToIntFunction;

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

    /** Three hunger-priority admissions, then one ordinary projection-order admission. */
    public static final int ADMISSION_PERIOD = 4;
    private static final int MAX_CANDIDATES = 8;

    /** Stable ties retain the existing round-robin projection order.
     * This is a local scheduling preference, not a population-wide queue.
     */
    public static <T> List<T> orderCandidates(List<T> candidates, ToIntFunction<T> debt, int phase) {
        requireNonNull(candidates);
        requireNonNull(debt);
        if (phase < 0 || phase >= ADMISSION_PERIOD || candidates.size() > MAX_CANDIDATES)
            throw new IllegalArgumentException("Invalid bounded meal admission");
        if (phase == ADMISSION_PERIOD - 1) return List.copyOf(candidates);
        var ordered = new ArrayList<>(candidates);
        ordered.sort(Comparator.comparingInt(debt).reversed());
        return List.copyOf(ordered);
    }

    /** Advance only when a meal route was actually admitted. */
    public static int nextPhase(int phase) {
        if (phase < 0 || phase >= ADMISSION_PERIOD) throw new IllegalArgumentException("Invalid meal phase");
        return (phase + 1) % ADMISSION_PERIOD;
    }
}
