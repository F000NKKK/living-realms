package io.github.f000nkkk.livingrealms.foundation.async;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.ArrayDeque;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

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

final class AsyncTypesTest {

    private static final Executor DIRECT = Runnable::run;

    private static <T> T read(CompletionStage<T> stage) {
        return stage.toCompletableFuture().join();
    }

    @Test
    void resultComposesBothVariants() {
        var success = AsyncResult.<Integer, String>from(CompletableFuture.completedFuture(ok(4)));
        var failure = AsyncResult.<Integer, String>from(CompletableFuture.completedFuture(err("bad")));
        assertEquals(ok(8), read(success.mapAsync(x -> x * 2, DIRECT).stage()));
        assertEquals(err("bad"), read(failure.mapAsync(x -> fail("mapper"), DIRECT).stage()));
        assertEquals(ok("4"), read(success.andThenAsync(
                x -> CompletableFuture.completedFuture(ok(x.toString())), DIRECT).stage()));
        assertEquals(err("bad"), read(failure.andThenAsync(x -> fail("continuation"), DIRECT).stage()));
        assertEquals(err(3), read(failure.mapErrAsync(String::length, DIRECT).stage()));
        assertEquals(ok(4), read(success.mapErrAsync(x -> fail("error mapper"), DIRECT).stage()));
        String a = read(success.matchAsync(Object::toString, x -> fail("error"), DIRECT));
        String b = read(failure.matchAsync(x -> fail("success"), x -> x, DIRECT));
        assertEquals("4", a);
        assertEquals("bad", b);
        assertEquals(err("next"), read(success.andThenAsync(
                x -> CompletableFuture.completedFuture(err("next")), DIRECT).stage()));
    }

    @Test
    void optionComposesBothVariants() {
        var present = AsyncOption.<Integer>from(CompletableFuture.completedFuture(some(4)));
        var absent = AsyncOption.<Integer>from(CompletableFuture.completedFuture(none()));
        assertEquals(some(8), read(present.mapAsync(x -> x * 2, DIRECT).stage()));
        assertEquals(none(), read(absent.mapAsync(x -> fail("mapper"), DIRECT).stage()));
        assertEquals(some("4"), read(present.andThenAsync(
                x -> CompletableFuture.completedFuture(some(x.toString())), DIRECT).stage()));
        assertEquals(none(), read(absent.andThenAsync(x -> fail("continuation"), DIRECT).stage()));
        assertEquals(none(), read(present.andThenAsync(
                x -> CompletableFuture.completedFuture(none()), DIRECT).stage()));
        String a = read(present.matchAsync(Object::toString, () -> fail("absent"), DIRECT));
        String b = read(absent.matchAsync(x -> fail("present"), () -> "absent", DIRECT));
        assertEquals("4", a);
        assertEquals("absent", b);
    }

    @Test
    void executionIsDeferredAndContinuationCanRemainPending() {
        var queue = new ArrayDeque<Runnable>();
        var source = new CompletableFuture<Result<Integer, String>>();
        var next = new CompletableFuture<Result<String, String>>();
        var output = AsyncResult.from(source)
                .mapAsync(x -> x + 1, queue::add)
                .andThenAsync(x -> {
                    assertEquals(5, x);
                    return next;
                }, queue::add).stage().toCompletableFuture();
        assertFalse(output.isDone());
        source.complete(ok(4));
        assertFalse(output.isDone());
        queue.remove().run();
        queue.remove().run();
        assertFalse(output.isDone());
        next.complete(ok("done"));
        assertEquals(ok("done"), output.join());
        assertTrue(queue.isEmpty());
    }

    @Test
    void cancellationOfObservationDoesNotCancelSharedSource() {
        var source = new CompletableFuture<Result<Integer, String>>();
        var async = AsyncResult.from(source);
        var observer = async.stage().toCompletableFuture();
        assertTrue(observer.cancel(false));
        assertFalse(source.isCancelled());
        source.complete(ok(3));
        assertEquals(ok(3), read(async.stage()));

        var optionSource = new CompletableFuture<Option<Integer>>();
        var option = AsyncOption.from(optionSource);
        assertTrue(option.stage().toCompletableFuture().cancel(false));
        assertFalse(optionSource.isCancelled());
        optionSource.complete(some(7));
        assertEquals(some(7), read(option.stage()));
    }

    @Test
    void defectsAndSourceCancellationRemainExceptional() {
        var defect = new IllegalStateException("defect");
        var success = AsyncResult.<Integer, String>from(CompletableFuture.completedFuture(ok(4)));
        var failed = success.mapAsync(x -> { throw defect; }, DIRECT).stage();
        assertSame(defect, assertThrows(CompletionException.class, () -> read(failed)).getCause());
        var source = new CompletableFuture<Option<Integer>>();
        var output = AsyncOption.from(source).mapAsync(x -> fail("mapper"), DIRECT).stage();
        source.cancel(false);
        assertTrue(output.toCompletableFuture().isCompletedExceptionally());
        assertThrows(CompletionException.class, () -> read(output));
        var rejected = success.mapAsync(x -> x, task -> {
            throw new java.util.concurrent.RejectedExecutionException();
        }).stage();
        assertThrows(CompletionException.class, () -> read(rejected));
    }

    @Test
    void rejectsNullStagePayloadsAndCallbacks() {
        var r = AsyncResult.<Integer, String>from(CompletableFuture.completedFuture(ok(1)));
        var o = AsyncOption.<Integer>from(CompletableFuture.completedFuture(some(1)));
        assertThrows(NullPointerException.class, () -> AsyncResult.from(null));
        assertThrows(NullPointerException.class, () -> AsyncOption.from(null));
        assertThrows(CompletionException.class, () -> read(AsyncResult.from(
                CompletableFuture.completedFuture(null)).stage()));
        assertThrows(CompletionException.class, () -> read(AsyncOption.from(
                CompletableFuture.completedFuture(null)).stage()));
        assertThrows(NullPointerException.class, () -> r.mapAsync(null, DIRECT));
        assertThrows(NullPointerException.class, () -> r.mapAsync(x -> x, null));
        assertThrows(NullPointerException.class, () -> r.andThenAsync(null, DIRECT));
        assertThrows(NullPointerException.class, () -> r.andThenAsync(x -> null, null));
        assertThrows(NullPointerException.class, () -> r.mapErrAsync(null, DIRECT));
        assertThrows(NullPointerException.class, () -> r.mapErrAsync(x -> x, null));
        assertThrows(NullPointerException.class, () -> r.matchAsync(null, x -> x, DIRECT));
        assertThrows(NullPointerException.class, () -> r.matchAsync(x -> x, null, DIRECT));
        assertThrows(NullPointerException.class, () -> r.matchAsync(x -> x, x -> x, null));
        assertThrows(NullPointerException.class, () -> o.mapAsync(null, DIRECT));
        assertThrows(NullPointerException.class, () -> o.mapAsync(x -> x, null));
        assertThrows(NullPointerException.class, () -> o.andThenAsync(null, DIRECT));
        assertThrows(NullPointerException.class, () -> o.andThenAsync(x -> null, null));
        assertThrows(NullPointerException.class, () -> o.matchAsync(null, () -> 0, DIRECT));
        assertThrows(NullPointerException.class, () -> o.matchAsync(x -> x, null, DIRECT));
        assertThrows(NullPointerException.class, () -> o.matchAsync(x -> x, () -> 0, null));
        assertThrows(CompletionException.class, () -> read(r.andThenAsync(x -> null, DIRECT).stage()));
        assertThrows(CompletionException.class, () -> read(o.andThenAsync(x -> null, DIRECT).stage()));
        assertThrows(CompletionException.class, () -> read(r.mapAsync(x -> null, DIRECT).stage()));
        assertThrows(CompletionException.class, () -> read(o.mapAsync(x -> null, DIRECT).stage()));
    }

    @Test
    @Timeout(20)
    void parallelObserversUseExplicitWorkerPool() throws Exception {
        var pool = Executors.newFixedThreadPool(4, task -> new Thread(task, "foundation-test-worker"));
        try {
            var source = new CompletableFuture<Result<Integer, String>>();
            var async = AsyncResult.from(source);
            var results = new java.util.ArrayList<CompletableFuture<Result<Integer, String>>>();
            for (int i = 0; i < 128; i++) {
                results.add(async.mapAsync(x -> {
                    assertEquals("foundation-test-worker", Thread.currentThread().getName());
                    return x + 1;
                }, pool).stage().toCompletableFuture());
            }
            source.complete(ok(41));
            for (var result : results) {
                assertEquals(ok(42), result.get(5, TimeUnit.SECONDS));
            }
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
