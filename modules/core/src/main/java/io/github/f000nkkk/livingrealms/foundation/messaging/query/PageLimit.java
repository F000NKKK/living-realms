package io.github.f000nkkk.livingrealms.foundation.messaging.query;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Bounded number of results. An application may impose a stricter per-query limit. */
public record PageLimit(int value) {

    public static final int MAXIMUM = 1024;
    public static final int DEFAULT_VALUE = 64;
    public static final PageLimit DEFAULT = new PageLimit(DEFAULT_VALUE);

    public PageLimit {
        if (value <= 0 || value > MAXIMUM) {
            throw new IllegalArgumentException("Invalid trusted page limit");
        }
    }

    public static Result<PageLimit, InvalidPageLimit> of(int value) {
        if (value <= 0 || value > MAXIMUM) {
            return err(new InvalidPageLimit(value, MAXIMUM));
        }
        return ok(new PageLimit(value));
    }
}
