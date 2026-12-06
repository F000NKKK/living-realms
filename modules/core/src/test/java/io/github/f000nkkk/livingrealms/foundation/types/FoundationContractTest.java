package io.github.f000nkkk.livingrealms.foundation.types;

import java.util.ArrayList;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromNullable;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromOptional;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

final class FoundationContractTest {

    @Test
    void checksEveryPredicateOutcome() {
        Result<Integer, String> success = ok(7);
        Result<Integer, String> failure = err("bad");
        assertTrue(success.isOk());
        assertFalse(success.isErr());
        assertTrue(failure.isErr());
        assertFalse(failure.isOk());
        assertFalse(success.isOkAnd(value -> value < 0));
        assertFalse(failure.isErrAnd(value -> value.isEmpty()));
        assertTrue(some(7).isSome());
        assertFalse(some(7).isNone());
        assertFalse(none().isSome());
        assertFalse(some(7).isSomeAnd(value -> value < 0));
    }

    @Test
    void checksAllFallbackAndInspectionBranches() {
        Result<Integer, String> success = ok(7);
        Result<Integer, String> failure = err("bad");
        assertEquals(7, success.unwrapOr(99));
        assertEquals(99, failure.unwrapOr(99));
        assertEquals(7, some(7).unwrapOr(99));
        assertEquals(99, none().unwrapOr(99));
        assertEquals(none(), none().filter(value -> fail("Absent predicate")));
        assertEquals(ok(7), some(7).okOr("bad"));
        var count = new AtomicInteger();
        var present = some(7);
        var absent = none();
        assertSame(present, present.inspect(count::addAndGet));
        assertSame(absent, absent.inspect(value -> fail("Absent observer")));
        assertEquals(7, count.get());
        assertEquals("7", present.match(Object::toString, () -> fail("Absent callback")));
        assertEquals("absent", absent.match(value -> fail("Present callback"), () -> "absent"));
        assertEquals(err("new"), success.andThen(value -> err("new")));
        assertEquals(err(3), failure.orElse(error -> err(error.length())));
        assertEquals(none(), present.andThen(value -> none()));
        assertEquals(none(), absent.orElse(() -> none()));
    }

    @Test
    void rejectsNullAtEveryPayloadProducingBoundary() {
        Result<Integer, String> success = ok(7);
        Result<Integer, String> failure = err("bad");
        Option<Integer> present = some(7);
        Option<Integer> absent = none();

        assertThrows(NullPointerException.class, () -> new Ok<Integer, String>(null));
        assertThrows(NullPointerException.class, () -> new Err<Integer, String>(null));
        assertThrows(NullPointerException.class, () -> new Some<Integer>(null));
        assertThrows(NullPointerException.class, () -> fromOptional(null));
        assertThrows(NullPointerException.class, () -> failure.mapErr(error -> null));
        assertThrows(NullPointerException.class, () -> failure.orElse(error -> null));
        assertThrows(NullPointerException.class, () -> failure.unwrapOr(null));
        assertThrows(NullPointerException.class, () -> failure.unwrapOrElse(error -> null));
        assertThrows(NullPointerException.class, () -> absent.orElse(() -> null));
        assertThrows(NullPointerException.class, () -> absent.unwrapOr(null));
        assertThrows(NullPointerException.class, () -> absent.unwrapOrElse(() -> null));
        assertThrows(NullPointerException.class, () -> absent.okOr(null));
        assertThrows(NullPointerException.class, () -> absent.okOrElse(() -> null));
        assertEquals(7, success.unwrapOr(null));
        assertEquals(7, present.unwrapOr(null));
        assertEquals(ok(7), present.okOr(null));
        assertEquals(none(), fromNullable(null));
        assertEquals(Optional.empty(), absent.toOptional());
    }

    @Test
    void propagatesCallbackDefectsWithoutWrapping() {
        var defect = new IllegalStateException("defect");
        Result<Integer, String> success = ok(7);
        Result<Integer, String> failure = err("bad");
        assertSame(defect, assertThrows(IllegalStateException.class,
                () -> success.inspect(value -> { throw defect; })));
        assertSame(defect, assertThrows(IllegalStateException.class,
                () -> failure.mapErr(error -> { throw defect; })));
        assertSame(defect, assertThrows(IllegalStateException.class,
                () -> some(7).filter(value -> { throw defect; })));
        assertSame(defect, assertThrows(IllegalStateException.class,
                () -> none().orElse(() -> { throw defect; })));
    }

    @Test
    void verifiesValueSemanticsAndPatternMatching() {
        assertEquals(7, new Ok<Integer, String>(7).value());
        assertEquals("bad", new Err<Integer, String>("bad").error());
        assertEquals(7, new Some<>(7).value());
        assertEquals(new None<Integer>(), none());
        assertEquals(new None<Integer>().hashCode(), none().hashCode());
        assertEquals(ok(7).hashCode(), ok(7).hashCode());
        assertNotEquals(ok(7), ok(8));
        assertNotEquals(err("bad"), err("other"));
        assertNotEquals(some(7), some(8));
        assertEquals(Unit.INSTANCE, ok().unwrapOr(Unit.INSTANCE));
        Result<Integer, String> result = err("bad");
        int matched = switch (result) {
            case Ok<Integer, String>(var value) -> value;
            case Err<Integer, String>(var error) -> error.length();
        };
        assertEquals(3, matched);
    }

    @Test
    @Timeout(20)
    void immutableValuesCanBeSharedAcrossConcurrentReaders() throws Exception {
        Result<Integer, String> shared = ok(41);
        Option<Integer> absent = none();
        int workers = 8;
        var ready = new CountDownLatch(workers);
        var start = new CountDownLatch(1);
        var pool = Executors.newFixedThreadPool(workers);
        try {
            var tasks = new ArrayList<java.util.concurrent.Future<Integer>>();
            for (int worker = 0; worker < workers; worker++) {
                tasks.add(pool.submit(() -> {
                    ready.countDown();
                    if (!start.await(5, TimeUnit.SECONDS)) {
                        throw new AssertionError("Start gate timed out");
                    }
                    int sum = 0;
                    for (int i = 0; i < 10_000; i++) {
                        assertSame(absent, none());
                        assertEquals(none(), absent.map(value -> fail("Absent mapper")));
                        sum += shared.map(value -> value + 1).unwrapOr(0);
                    }
                    return sum;
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            for (var task : tasks) {
                assertEquals(420_000, task.get(10, TimeUnit.SECONDS));
            }
            assertEquals(ok(41), shared);
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
