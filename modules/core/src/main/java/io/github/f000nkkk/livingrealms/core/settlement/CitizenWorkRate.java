package io.github.f000nkkk.livingrealms.core.settlement;

import static java.util.Objects.requireNonNull;

/** Provisional, deterministic timing policy for actual labor, never travel or safety retries. */
public final class CitizenWorkRate {
    private CitizenWorkRate() {}

    public static int percent(CitizenSkills.Rank rank) {
        return switch (requireNonNull(rank)) {
            case NOVICE -> 100;
            case APPRENTICE -> 90;
            case JOURNEYMAN -> 80;
            case EXPERT -> 70;
            case MASTER -> 60;
        };
    }

    /** Round upward and preserve the host-specific minimum. Split the product
     * so even a valid Long.MAX_VALUE base cannot overflow. */
    public static long duration(CitizenSkills.Rank rank, long baseTicks, long minimumTicks) {
        int percent = percent(rank);
        if (minimumTicks <= 0 || baseTicks < minimumTicks) {
            throw new IllegalArgumentException("Invalid work interval");
        }
        long scaled = (baseTicks / 100) * percent + ((baseTicks % 100) * percent + 99) / 100;
        return Math.max(minimumTicks, scaled);
    }
}
