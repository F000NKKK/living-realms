package io.github.f000nkkk.livingrealms.core.settlement;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Provisional classroom learning, independent of employment and physical production. */
public final class CitizenMentorship {
    public static final int LEARNING_CAP = 100;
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
