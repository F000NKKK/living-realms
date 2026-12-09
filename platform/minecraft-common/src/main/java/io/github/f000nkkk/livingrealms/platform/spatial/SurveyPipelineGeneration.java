package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * One render-owner compiled generation. A caller supplies the actual resource
 * token and a retirement predicate that confirms all GPU references are gone.
 * Callbacks must not reenter. An uncertain foreign failure forbids replacement.
 */
public final class SurveyPipelineGeneration<T> {
    public enum State { EMPTY, COMPILING, DRAINING, REJECTED, READY, RETIRING, QUARANTINED }

    private final Thread owner = Thread.currentThread();
    private final Consumer<T> release;
    private State state = State.EMPTY;
    private Object generation;
    private T pipeline;
    private CompletableFuture<Supplier<Option<T>>> pending;

    public SurveyPipelineGeneration(Consumer<T> release) {
        this.release = requireNonNull(release);
    }

    public State state() {
        checkOwner();
        return state;
    }

    /**
     * Attempt one compilation per resource generation. The compiler returns
     * none for an expected rejection; it owns any partial objects on failure.
     * A stale successful result is retained for retirement, never published.
     */
    public Option<T> prepare(Object requested, Supplier<Object> live,
            Supplier<Option<T>> compile, BooleanSupplier retired) {
        checkOwner();
        requireNonNull(compile);
        return prepareAsync(requested, live, () -> CompletableFuture.completedFuture(compile), retired);
    }

    /**
     * Start at most one asynchronous preparation. The future must return a
     * finalizer, invoked only on this owner after the future is done. A retired
     * pending generation is drained, never cancelled or published.
     */
    public Option<T> prepareAsync(Object requested, Supplier<Object> live,
            Supplier<CompletableFuture<Supplier<Option<T>>>> compile, BooleanSupplier retired) {
        checkOwner();
        requireNonNull(live);
        requireNonNull(compile);
        requireNonNull(retired);
        if (state == State.QUARANTINED) {
            return none();
        }
        if (generation != requested || requested != live.get()) {
            retire();
        }
        if ((state == State.RETIRING || state == State.DRAINING) && !poll(retired)) {
            return none();
        }
        if (requested == null || requested != live.get()) {
            return none();
        }
        if (state == State.READY) {
            return some(pipeline);
        }
        if (state == State.REJECTED) {
            return none();
        }
        if (state == State.EMPTY) {
            generation = requested;
            state = State.QUARANTINED;
            pending = requireNonNull(compile.get());
            state = State.COMPILING;
        }
        if (!finishPending()) {
            return none();
        }
        if (requested != live.get()) {
            retire();
            return none();
        }
        return state == State.READY ? some(pipeline) : none();
    }

    private boolean finishPending() {
        if (!pending.isDone()) {
            return false;
        }
        // getNow never waits. Unexpected preparation/finalization failures
        // quarantine the owner and retain any uncertain foreign ownership.
        state = State.QUARANTINED;
        var finalize = requireNonNull(pending.getNow(null));
        var compiled = requireNonNull(finalize.get());
        pending = null;
        if (compiled.isNone()) {
            state = State.REJECTED;
        } else {
            pipeline = compiled.toOptional().orElseThrow();
            state = State.READY;
        }
        return true;
    }

    /** Stop publication immediately; the GPU owner must retire its commands. */
    public void retire() {
        checkOwner();
        switch (state) {
            case COMPILING -> state = State.DRAINING;
            case READY -> state = State.RETIRING;
            case REJECTED -> {
                generation = null;
                state = State.EMPTY;
            }
            case EMPTY, DRAINING, RETIRING, QUARANTINED -> { }
        }
    }

    /** No close before the supplied retirement proof; never retry uncertain close. */
    public boolean poll(BooleanSupplier retired) {
        checkOwner();
        requireNonNull(retired);
        if (state == State.DRAINING) {
            if (!finishPending()) {
                return false;
            }
            retire();
        }
        if (state == State.EMPTY) {
            return true;
        }
        if (state != State.RETIRING) {
            return false;
        }
        state = State.QUARANTINED;
        if (!retired.getAsBoolean()) {
            state = State.RETIRING;
            return false;
        }
        release.accept(pipeline);
        pipeline = null;
        generation = null;
        state = State.EMPTY;
        return true;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Survey pipeline belongs to another thread");
        }
    }
}
