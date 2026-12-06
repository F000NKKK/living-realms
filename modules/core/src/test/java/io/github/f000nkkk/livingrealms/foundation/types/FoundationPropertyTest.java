package io.github.f000nkkk.livingrealms.foundation.types;

import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class FoundationPropertyTest {

    @Property(tries = 1000, seed = "20261206")
    void resultFunctorLaws(@ForAll int value, @ForAll int delta, @ForAll boolean successful) {
        Result<Integer, String> result = successful ? ok(value) : err("failure");
        assertEquals(result, result.map(x -> x));
        assertEquals(result.map(x -> x + delta).map(x -> x * 3),
                result.map(x -> (x + delta) * 3));
    }

    @Property(tries = 1000, seed = "20261207")
    void resultMonadLaws(@ForAll int value, @ForAll boolean successful) {
        Result<Integer, String> result = successful ? ok(value) : err("failure");
        java.util.function.Function<Integer, Result<Integer, String>> f =
                x -> x < 0 ? err("negative") : ok(x + 1);
        java.util.function.Function<Integer, Result<Integer, String>> g =
                x -> x % 2 == 0 ? ok(x / 2) : err("odd");
        assertEquals(f.apply(value), io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.<Integer, String>ok(value).andThen(f));
        assertEquals(result, result.andThen(x -> ok(x)));
        assertEquals(result.andThen(f).andThen(g), result.andThen(x -> f.apply(x).andThen(g)));
    }

    @Property(tries = 1000, seed = "20261208")
    void optionFunctorAndMonadLaws(@ForAll int value, @ForAll boolean present) {
        Option<Integer> option = present ? some(value) : none();
        java.util.function.Function<Integer, Option<Integer>> f = x -> x < 0 ? none() : some(x + 1);
        java.util.function.Function<Integer, Option<Integer>> g = x -> x % 2 == 0 ? some(x / 2) : none();
        assertEquals(option, option.map(x -> x));
        assertEquals(option.map(x -> x + 1).map(x -> x * 3), option.map(x -> (x + 1) * 3));
        assertEquals(f.apply(value), some(value).andThen(f));
        assertEquals(option, option.andThen(x -> some(x)));
        assertEquals(option.andThen(f).andThen(g), option.andThen(x -> f.apply(x).andThen(g)));
    }

    @Property(tries = 1000, seed = "20261209")
    void resultAndOptionConversionsPreserveMeaning(@ForAll int value, @ForAll boolean present) {
        Option<Integer> option = present ? some(value) : none();
        Result<Integer, String> result = option.okOr("missing");
        assertEquals(option, result.ok());
        assertEquals(present ? none() : some("missing"), result.err());
        assertEquals(option, io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.fromOptional(option.toOptional()));
    }
}
