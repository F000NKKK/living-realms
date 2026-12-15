package io.github.f000nkkk.livingrealms.core.settlement;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Aggregate evidence of successfully completed instruction, distinct from work XP.
 * Five stable 12-bit fields: seven bits for taught XP and five for productive lessons.
 * No inferred historical credits, native world access or occupational assignment.
 */
public record CitizenEducation(long packed) {
    public static final CitizenEducation EMPTY = new CitizenEducation(0);
    public static final int MAX_LESSON_XP = 10;
    public static final int MAX_LESSONS_PER_TRADE = 31;
    public static final int CERTIFICATE_XP = CitizenMentorship.LEARNING_CAP;
    private static final long USED_BITS = (1L << 60) - 1;

    public CitizenEducation {
        if ((packed & ~USED_BITS) != 0) throw new IllegalArgumentException("Invalid education bits");
        for (var trade : CitizenSkills.Trade.values()) {
            int field = (int) (packed >>> shift(trade)) & 4095;
            int xp = field & 127;
            int lessons = field >>> 7;
            if (xp > CitizenMentorship.LEARNING_CAP || xp < lessons || xp > lessons * MAX_LESSON_XP) {
                throw new IllegalArgumentException("Invalid education evidence");
            }
        }
    }

    private static int shift(CitizenSkills.Trade trade) {
        return switch (requireNonNull(trade)) {
            case BUILDER -> 0;
            case FARMER -> 12;
            case CRAFTER -> 24;
            case WOODWORKER -> 36;
            case MINER -> 48;
        };
    }

    public int taughtExperience(CitizenSkills.Trade trade) {
        return (int) (packed >>> shift(trade)) & 127;
    }

    public int completedLessons(CitizenSkills.Trade trade) {
        return (int) (packed >>> (shift(trade) + 7)) & 31;
    }

    /** Record actual positive XP from a certified completion, not the proposed reward. */
    public CitizenEducation recordLesson(CitizenSkills.Trade trade, int actualXp) {
        int shift = shift(trade);
        if (actualXp <= 0 || actualXp > MAX_LESSON_XP) throw new IllegalArgumentException("Invalid lesson XP");
        int xp = taughtExperience(trade) + actualXp;
        int count = completedLessons(trade) + 1;
        if (xp > CitizenMentorship.LEARNING_CAP || count > MAX_LESSONS_PER_TRADE) {
            throw new IllegalArgumentException("Education field capacity exceeded");
        }
        long field = xp | ((long) count << 7);
        return new CitizenEducation((packed & ~(4095L << shift)) | (field << shift));
    }

    /** A certificate is evidence of full recorded classroom/family instruction,
     * not a journeyman work rank and not proof of employment. */
    public boolean certified(CitizenSkills.Trade trade) {
        return taughtExperience(trade) >= CERTIFICATE_XP;
    }

    public enum Qualification { NONE, STUDYING, READY, INCOMPLETE, CERTIFIED }

    /** A derived credential, available only after adulthood and supported by
     * actual taught experience. No mutable diploma or additional XP is minted. */
    public Qualification qualification(CitizenSkills.Trade trade, CitizenLifeProfile life, long day) {
        int xp = taughtExperience(trade);
        boolean graduated = graduationAge(life, day);
        if (xp == 0) return Qualification.NONE;
        if (certified(trade)) return graduated ? Qualification.CERTIFIED : Qualification.READY;
        return graduated ? Qualification.INCOMPLETE : Qualification.STUDYING;
    }

    /** Prefer the strongest evidenced subject, with stable field order on ties. */
    public Option<CitizenSkills.Trade> strongestSubject() {
        CitizenSkills.Trade best = null;
        // Zero XP is never a subject; stable field order resolves equal XP.
        int score = 63;
        for (var trade : CitizenSkills.Trade.values()) {
            int candidate = (taughtExperience(trade) << 6) | (63 - shift(trade));
            if (candidate > score) {
                score = candidate;
                best = trade;
            }
        }
        return best == null ? none() : some(best);
    }

    /** Age alone does not award a certificate; it only closes adolescent instruction. */
    public boolean graduationAge(CitizenLifeProfile life, long day) {
        return CitizenMentorship.mentorEligible(requireNonNull(life), day);
    }
}
