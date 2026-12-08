package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.UUID;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/** Owner-thread, bounded retry of one idempotent read. No queue or retained response. */
public final class SurveyReadRetry {

    public static final int MAX_ATTEMPTS = 3;
    public static final int TIMEOUT_TICKS = 40;

    private SurveyPageRequest request;
    private SurveyExchange.Request active;
    private int attempts;
    private int remaining;

    public boolean start(SurveyPageRequest next) {
        requireNonNull(next);
        if (pending() || !next.valid()) {
            return false;
        }
        request = next;
        return true;
    }

    public boolean pending() {
        return request != null;
    }

    /** At most one new attempt per tick. The last attempt gets the same full timeout. */
    public Option<SurveyExchange.Request> tick() {
        if (!pending()) {
            return none();
        }
        if (active != null && --remaining > 0) {
            return none();
        }
        if (attempts == MAX_ATTEMPTS) {
            clear();
            return none();
        }
        active = new SurveyExchange.Request(UUID.randomUUID(), request);
        attempts++;
        remaining = TIMEOUT_TICKS;
        return some(active);
    }

    /** Delayed responses from superseded attempts cannot finish the current read. */
    public boolean accept(SurveyExchange.Reply reply) {
        requireNonNull(reply);
        if (active == null || !active.matches(reply)) {
            return false;
        }
        clear();
        return true;
    }

    public void clear() {
        request = null;
        active = null;
        attempts = 0;
        remaining = 0;
    }
}
