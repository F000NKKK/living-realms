package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import static java.util.Objects.requireNonNull;

/** Immutable biological identity; age is derived from the simulation calendar. */
public record CitizenLifeProfile(Sex sex, long birthDay) {

    public static final int FOUNDER_COUNT = 4;
    public static final int FOUNDERS_PER_SEX = 2;
    public static final int DAYS_PER_YEAR = 365;
    public static final int ADULT_AGE_DAYS = 18 * DAYS_PER_YEAR;
    public static final int ELDER_AGE_DAYS = 65 * DAYS_PER_YEAR;
    public static final int MIN_FOUNDER_YEARS = 20;
    public static final int MAX_FOUNDER_YEARS = 35;
    private static final long AGE_DOMAIN = 0x4147455f56315f31L;

    public CitizenLifeProfile {
        requireNonNull(sex);
    }

    public enum Sex { FEMALE, MALE }

    public enum Stage { INFANT, CHILD, ADOLESCENT, ADULT, ELDER }

    public static CitizenLifeProfile founder(UUID citizen, int index, long foundingDay) {
        requireNonNull(citizen);
        if (index < 0 || index >= FOUNDER_COUNT) {
            throw new IllegalArgumentException("Invalid founder index");
        }
        var random = CitizenGenetics.founder(AGE_DOMAIN, citizen).packed();
        long age = MIN_FOUNDER_YEARS * DAYS_PER_YEAR
                + Math.floorMod(random, (MAX_FOUNDER_YEARS - MIN_FOUNDER_YEARS + 1L) * DAYS_PER_YEAR);
        return new CitizenLifeProfile(index < FOUNDERS_PER_SEX ? Sex.FEMALE : Sex.MALE,
                Math.subtractExact(foundingDay, age));
    }

    public long ageDays(long currentDay) {
        if (currentDay < birthDay) {
            throw new IllegalArgumentException("Simulation day precedes birth");
        }
        return Math.subtractExact(currentDay, birthDay);
    }

    public Stage stage(long currentDay) {
        long days = ageDays(currentDay);
        if (days < 2L * DAYS_PER_YEAR) return Stage.INFANT;
        if (days < 12L * DAYS_PER_YEAR) return Stage.CHILD;
        if (days < ADULT_AGE_DAYS) return Stage.ADOLESCENT;
        if (days < ELDER_AGE_DAYS) return Stage.ADULT;
        return Stage.ELDER;
    }

    /** Provisional visual scale relative to adult model dimensions. */
    public float scale(long currentDay) {
        long days = ageDays(currentDay);
        return 0.35f + 0.65f * Math.min(1.0f, days / (18f * DAYS_PER_YEAR));
    }
}
