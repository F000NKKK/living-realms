package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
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

    /** Only born infants require this parent-assisted meal mechanism. */
    public static boolean requiresCare(CitizenLifeProfile life, long day) {
        requireNonNull(life);
        return day >= 0 && life.birthDay() <= day && !independentVisit(life, day);
    }

    /** Adults and elders may care for infants; retirement does not remove parental care. */
    public static boolean caregiverAge(CitizenLifeProfile life, long day) {
        requireNonNull(life);
        return day >= 0 && life.birthDay() <= day - CitizenLifeProfile.ADULT_AGE_DAYS;
    }

    /** Handoff must still be authorized by the child's current recorded lineage. */
    public static boolean recordedParent(UUID infant, CitizenLineage lineage, UUID carrier) {
        requireNonNull(infant);
        requireNonNull(lineage);
        requireNonNull(carrier);
        return !infant.equals(carrier) && lineage instanceof CitizenLineage.Parents parents
                && !infant.equals(parents.mother()) && !infant.equals(parents.father())
                && (carrier.equals(parents.mother()) || carrier.equals(parents.father()));
    }

    /** At most two authoritative lineage lookups. Alternate preferred parent by day.
     * The predicate must verify membership, age, physical presence and availability.
     */
    public static Optional<UUID> caregiver(UUID infant, CitizenLineage lineage, long day,
            Predicate<UUID> available) {
        requireNonNull(infant);
        requireNonNull(lineage);
        requireNonNull(available);
        if (day < 0 || !(lineage instanceof CitizenLineage.Parents parents)
                || infant.equals(parents.mother()) || infant.equals(parents.father())) return Optional.empty();
        UUID first = day % 2 == 0 ? parents.mother() : parents.father();
        UUID second = day % 2 == 0 ? parents.father() : parents.mother();
        if (available.test(first)) return Optional.of(first);
        return available.test(second) ? Optional.of(second) : Optional.empty();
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
