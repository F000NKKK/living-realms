package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Provisional classroom learning, independent of employment and physical production. */
public final class CitizenMentorship {
    public static final int LEARNING_CAP = 100;
    public static final int MAX_STUDY_CELLS = 4096;
    private CitizenMentorship() {}

    public static boolean learnerEligible(CitizenLifeProfile life, long day) {
        requireNonNull(life);
        if (day < 0) throw new IllegalArgumentException("Negative lesson day");
        return life.birthDay() <= day - CitizenLifeProfile.ADOLESCENT_AGE_DAYS
                && life.birthDay() > day - CitizenLifeProfile.ADULT_AGE_DAYS;
    }

    /** Retired elders may teach without becoming eligible for physical jobs. */
    public static boolean mentorEligible(CitizenLifeProfile life, long day) {
        requireNonNull(life);
        if (day < 0) throw new IllegalArgumentException("Negative lesson day");
        return life.birthDay() <= day - CitizenLifeProfile.ADULT_AGE_DAYS;
    }

    public static boolean qualified(CitizenSkills mentor, CitizenSkills.Trade trade) {
        return requireNonNull(mentor).rank(trade).ordinal() >= CitizenSkills.Rank.JOURNEYMAN.ordinal();
    }

    /** Only explicit recorded parent identities receive family preference. */
    public static boolean isParent(Option<CitizenLineage> lineage, UUID mentor) {
        requireNonNull(lineage);
        requireNonNull(mentor);
        return lineage instanceof Some<CitizenLineage>(var value)
                && value instanceof CitizenLineage.Parents(var mother, var father)
                && (mother.equals(mentor) || father.equals(mentor));
    }

    /** A registered site is an inclusive bounded cuboid, not a proof of a constructed school. */
    public static boolean studyAreaEligible(Cuboid area, Cuboid territory) {
        requireNonNull(area);
        requireNonNull(territory);
        return area.fitsVolume(MAX_STUDY_CELLS) && territory.contains(area.min()) && territory.contains(area.max());
    }

    /** Without a registered area local learning is unchanged. Family lessons
     * need no designated school; all other lessons use both rests in the area. */
    public static boolean lessonAreaAllows(Option<Cuboid> area, boolean parent, BlockPoint teacher, BlockPoint student) {
        requireNonNull(area);
        requireNonNull(teacher);
        requireNonNull(student);
        return parent || area.isNone() || area.isSomeAnd(bounds -> bounds.contains(teacher) && bounds.contains(student));
    }

    /** Among qualified, available candidates, a parent wins; then useful XP,
     * distance and UUID. Lower comparison values are preferred. */
    public record MentorPreference(UUID citizen, boolean parent, int gain, double distanceSquared)
            implements Comparable<MentorPreference> {
        public MentorPreference {
            requireNonNull(citizen);
            if (gain <= 0 || !Double.isFinite(distanceSquared) || distanceSquared < 0) {
                throw new IllegalArgumentException("Invalid mentor offer");
            }
        }

        @Override
        public int compareTo(MentorPreference other) {
            requireNonNull(other);
            int family = Boolean.compare(other.parent, parent);
            if (family != 0) return family;
            int xp = Integer.compare(other.gain, gain);
            if (xp != 0) return xp;
            int distance = Double.compare(distanceSquared, other.distanceSquared);
            return distance != 0 ? distance : citizen.compareTo(other.citizen);
        }
    }

    /** Prefer the lesson granting most useful XP, then the least studied
     * trade, then the stable declaration order. A saturated learner has no offer. */
    public static Option<CitizenSkills.Trade> bestTrade(CitizenSkills mentor, CitizenSkills learner) {
        requireNonNull(mentor);
        requireNonNull(learner);
        CitizenSkills.Trade best = null;
        int gain = 0;
        int studied = Integer.MAX_VALUE;
        for (var trade : CitizenSkills.Trade.values()) {
            int amount = experience(mentor, learner, trade);
            int xp = learner.experience(trade);
            if (amount > gain || (amount > 0 && amount == gain && xp < studied)) {
                best = trade;
                gain = amount;
                studied = xp;
            }
        }
        return best == null ? none() : some(best);
    }

    /** No new experience after the learner reaches the cap. No experience
     * is consumed from the teacher, nor is experience shared across trades. */
    public static int experience(CitizenSkills mentor, CitizenSkills learner, CitizenSkills.Trade trade) {
        int base = switch (requireNonNull(mentor).rank(trade)) {
            case NOVICE, APPRENTICE -> 0;
            case JOURNEYMAN -> 5;
            case EXPERT -> 8;
            case MASTER -> 10;
        };
        return Math.min(base, Math.max(0, LEARNING_CAP - requireNonNull(learner).experience(trade)));
    }
}
