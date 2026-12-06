package io.github.f000nkkk.livingrealms.foundation.async;

import java.util.concurrent.CompletableFuture;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import net.jqwik.api.ForAll;
import net.jqwik.api.Property;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;

final class AsyncPropertyTest {

    @Property(tries = 1000, seed = "20261212")
    void asyncResultAgreesWithSynchronousComposition(@ForAll int value, @ForAll boolean success) {
        Result<Integer, String> result = success ? ok(value) : err("missing");
        var actual = AsyncResult.from(CompletableFuture.completedFuture(result))
                .mapAsync(x -> x + 1, Runnable::run)
                .andThenAsync(x -> CompletableFuture.completedFuture(ok(x * 3)), Runnable::run);
        assertEquals(result.map(x -> (x + 1) * 3), actual.stage().toCompletableFuture().join());
    }

    @Property(tries = 1000, seed = "20261213")
    void asyncOptionAgreesWithSynchronousComposition(@ForAll int value, @ForAll boolean present) {
        Option<Integer> option = present ? some(value) : none();
        var actual = AsyncOption.from(CompletableFuture.completedFuture(option))
                .mapAsync(x -> x + 1, Runnable::run)
                .andThenAsync(x -> CompletableFuture.completedFuture(some(x * 3)), Runnable::run);
        assertEquals(option.map(x -> (x + 1) * 3), actual.stage().toCompletableFuture().join());
    }
}
