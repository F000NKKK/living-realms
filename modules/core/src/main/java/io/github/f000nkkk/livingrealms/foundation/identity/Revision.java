package io.github.f000nkkk.livingrealms.foundation.identity;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** Monotonic counter scoped to an owner; not a timestamp or globally ordered version. */
public record Revision(long value) implements Comparable<Revision> {

    public static final Revision INITIAL = new Revision(0);

    public Revision {
        if (value < 0) {
            throw new IllegalArgumentException("Negative trusted revision");
        }
    }

    public static Result<Revision, InvalidRevision> of(long value) {
        return value < 0 ? err(new InvalidRevision(value)) : ok(new Revision(value));
    }

    public Result<Revision, RevisionExhausted> next() {
        if (value == Long.MAX_VALUE) {
            return err(new RevisionExhausted(this));
        }
        return ok(new Revision(value + 1));
    }

    @Override
    public int compareTo(Revision other) {
        return Long.compare(value, other.value);
    }
}
