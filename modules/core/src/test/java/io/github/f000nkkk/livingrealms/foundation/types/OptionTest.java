package io.github.f000nkkk.livingrealms.foundation.types;

import java.util.Optional;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromOptional;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

final class OptionTest {

    @Test
    void composesPresenceAndShortCircuitsAbsence() {
        Option<Integer> present = some(4);
        Option<Integer> absent = none();

        assertEquals(some("8"), present.map(value -> value * 2).andThen(value -> some(value.toString())));
        assertEquals(none(), absent.map(value -> fail("Unexpected mapper")));
        assertEquals(none(), absent.andThen(value -> fail("Unexpected continuation")));
        assertSame(present, present.filter(value -> value == 4));
        assertEquals(none(), present.filter(value -> false));
        assertTrue(present.isSomeAnd(value -> value == 4));
        assertFalse(absent.isSomeAnd(value -> fail("Unexpected predicate")));
        assertTrue(absent.isNone());
    }

    @Test
    void recoversAndConvertsLazily() {
        Option<Integer> present = some(4);
        Option<Integer> absent = none();

        assertSame(present, present.orElse(() -> fail("Unexpected fallback")));
        assertEquals(some(8), absent.orElse(() -> some(8)));
        assertEquals(4, present.unwrapOrElse(() -> fail("Unexpected fallback")));
        assertEquals(8, absent.unwrapOrElse(() -> 8));
        assertEquals(ok(4), present.okOrElse(() -> fail("Unexpected error")));
        assertEquals(err("missing"), absent.okOr("missing"));
        assertEquals(err("missing"), absent.okOrElse(() -> "missing"));
        assertEquals(ok(none()), ok(absent));
    }

    @Test
    void convertsForeignValuesAndRejectsNullPayloads() {
        assertEquals(none(), fromNullable(null));
        assertEquals(some("x"), fromNullable("x"));
        assertEquals(none(), fromOptional(Optional.empty()));
        assertEquals(some("x"), fromOptional(Optional.of("x")));
        assertEquals(Optional.of("x"), some("x").toOptional());
        assertEquals(Optional.empty(), none().toOptional());
        assertSame(none(), none());
        assertThrows(NullPointerException.class, () -> some(null));
        assertThrows(NullPointerException.class, () -> some(1).map(value -> null));
        assertThrows(NullPointerException.class, () -> some(1).andThen(value -> null));
    }
}
