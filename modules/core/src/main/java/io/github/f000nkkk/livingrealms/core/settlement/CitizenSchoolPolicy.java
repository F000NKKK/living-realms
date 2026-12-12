package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Locale;
import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Saved classroom subject and daily admission window, independent of native world access. */
public record CitizenSchoolPolicy(String subject, int opens, int closes) {
    public static final int DAY_TICKS = 24_000;
    public static final CitizenSchoolPolicy DEFAULT = new CitizenSchoolPolicy("all", 0, 0);

    public CitizenSchoolPolicy {
        requireNonNull(subject);
        if (!subject.equals("all")) {
            var trade = CitizenSkills.Trade.valueOf(subject.toUpperCase(Locale.ROOT));
            if (!trade.name().toLowerCase(Locale.ROOT).equals(subject)) {
                throw new IllegalArgumentException("Invalid canonical school subject");
            }
        }
        if (opens < 0 || opens >= DAY_TICKS || closes < 0 || closes >= DAY_TICKS) {
            throw new IllegalArgumentException("Invalid school hours");
        }
    }

    /** Half-open interval. Equal endpoints denote all day; overnight windows wrap. */
    public boolean openAt(long simulationTick) {
        if (simulationTick < 0) throw new IllegalArgumentException("Negative simulation tick");
        long phase = simulationTick % DAY_TICKS;
        return opens == closes || (opens < closes ? phase >= opens && phase < closes
                : phase >= opens || phase < closes);
    }

    public boolean allows(CitizenSkills.Trade trade) {
        requireNonNull(trade);
        return subject.equals("all") || trade.name().toLowerCase(Locale.ROOT).equals(subject);
    }

    public Option<CitizenSkills.Trade> bestTrade(CitizenSkills mentor, CitizenSkills learner) {
        requireNonNull(mentor);
        requireNonNull(learner);
        if (subject.equals("all")) return CitizenMentorship.bestTrade(mentor, learner);
        var trade = CitizenSkills.Trade.valueOf(subject.toUpperCase(Locale.ROOT));
        return CitizenMentorship.experience(mentor, learner, trade) > 0 ? some(trade) : none();
    }
}
