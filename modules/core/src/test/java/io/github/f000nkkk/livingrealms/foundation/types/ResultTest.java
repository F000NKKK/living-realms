package io.github.f000nkkk.livingrealms.foundation.types;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

final class ResultTest {

    private record Conflict(long expected, long actual) {
    }

    @Test
    void composesSuccessAndPreservesStructuredFailure() {
        Result<Integer, Conflict> success = ok(4);
        var conflict = new Conflict(1, 2);
        Result<Integer, Conflict> failure = err(conflict);

        assertEquals(ok("8"), success.map(value -> value * 2).andThen(value -> ok(value.toString())));
        assertEquals(err(conflict), failure.map(value -> fail("Unexpected mapper")));
        assertEquals(err(conflict), failure.andThen(value -> fail("Unexpected continuation")));
        assertEquals(some(4), success.ok());
        assertEquals(none(), success.err());
        assertEquals(some(conflict), failure.err());
        assertEquals(none(), failure.ok());
        assertTrue(success.isOkAnd(value -> value == 4));
        assertTrue(failure.isErrAnd(value -> value.actual() == 2));
        assertFalse(failure.isOkAnd(value -> fail("Unexpected predicate")));
        assertFalse(success.isErrAnd(value -> fail("Unexpected predicate")));
    }

    @Test
    void mapsErrorsAndRecoversLazily() {
        Result<Integer, String> failure = err("missing");
        Result<Integer, String> success = ok(4);

        assertEquals(err(7), failure.mapErr(String::length));
        assertEquals(ok(4), success.mapErr(value -> fail("Unexpected mapper")));
        assertEquals(ok(9), failure.orElse(error -> ok(9)));
        assertEquals(ok(4), success.orElse(error -> fail("Unexpected fallback")));
        assertEquals(4, success.unwrapOrElse(error -> fail("Unexpected fallback")));
        assertEquals(7, failure.unwrapOrElse(String::length));
        assertEquals(3, failure.unwrapOr(3));
    }

    @Test
    void matchesAndInspectsOnlyActiveVariant() {
        Result<Integer, String> success = ok(4);
        Result<Integer, String> failure = err("bad");
        var observed = new AtomicInteger();

        assertSame(success, success.inspect(observed::set).inspectErr(error -> fail("Unexpected error")));
        assertEquals(4, observed.get());
        assertSame(failure, failure.inspect(value -> fail("Unexpected value")).inspectErr(error -> observed.set(error.length())));
        assertEquals(3, observed.get());
        assertEquals("4", success.match(Object::toString, error -> fail("Unexpected error")));
        assertEquals("bad", failure.match(value -> fail("Unexpected value"), error -> error));
    }

    @Test
    void rejectsNullPayloadsAndDoesNotSwallowDefects() {
        assertThrows(NullPointerException.class, () -> ok((String) null));
        assertThrows(NullPointerException.class, () -> err(null));
        assertThrows(NullPointerException.class, () -> ok(1).map(value -> null));
        assertThrows(NullPointerException.class, () -> ok(1).andThen(value -> null));
        assertThrows(IllegalStateException.class, () -> ok(1).map(value -> {
            throw new IllegalStateException("defect");
        }));
        assertEquals(new Ok<Unit, String>(Unit.INSTANCE), ok());
    }
}
