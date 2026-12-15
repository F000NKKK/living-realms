package io.github.f000nkkk.livingrealms.foundation.async;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.foundation.types.Option;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static java.util.Objects.requireNonNull;

/**
 * Owner-confined admission and observation of one worker operation.
 * No pending queue, no common pool, no cancellation of accepted work.
 * Expected failures should be returned as Foundation Result values.
 */
public final class SingleFlight<T> {

    private static final Executor WORKER = Thread::startVirtualThread;

    private final Thread owner = Thread.currentThread();
    private final Executor worker;
    private CompletableFuture<T> pending;

    public SingleFlight() {
        this(WORKER);
    }

    /**
     * Trusted asynchronous executor. It must not run tasks on the owner
     * thread or silently discard accepted tasks. The caller owns its lifecycle.
     * Admission and completion remain bounded to one operation.
     */
    public SingleFlight(Executor worker) {
        this.worker = requireNonNull(worker);
    }

    /** Refusal leaves ownership of the operation and its resources with the caller. */
    public boolean submit(Supplier<T> operation) {
        checkOwner();
        requireNonNull(operation);
        if (pending != null) {
            return false;
        }
        pending = CompletableFuture.supplyAsync(() -> requireNonNull(operation.get()), worker);
        return true;
    }

    /** Submit after exclusive owner-side admission. An occupied slot is a
     * caller invariant violation, not a successfully accepted operation. */
    public void submitRequired(Supplier<T> operation) {
        if (!submit(operation)) {
            throw new IllegalStateException("Single-flight operation already admitted");
        }
    }

    /** Includes completed but not yet observed work. */
    public boolean isOccupied() {
        checkOwner();
        return pending != null;
    }

    /** Never waits for unfinished work. The returned outcome is consumed exactly once. */
    public Option<T> poll() {
        checkOwner();
        if (pending == null || !pending.isDone()) {
            return none();
        }
        return consume();
    }

    /** Explicit blocking drain for shutdown only. Exceptional worker bugs remain exceptional. */
    public Option<T> await() {
        checkOwner();
        return pending == null ? none() : consume();
    }

    private Option<T> consume() {
        var completed = pending;
        pending = null;
        return some(completed.join());
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Single-flight operation belongs to another thread");
        }
    }
}
