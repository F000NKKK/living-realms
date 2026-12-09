package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Render-owner lifecycle for one device allocation. A synchronous submission
 * callback must enqueue all copies and draws before returning, without retaining
 * the handle. A fence covers those references; no overwrite until completion.
 * The backend's fence polling is nonblocking. No reentry or deferred submission.
 */
public final class SurveyGpuDeviceBuffer<T> {

    public static final int CAPACITY_BYTES = SampleArchiveCodec.MAX_BLOCKS * SurveyGpuBatchEncoder.STRIDE_BYTES;

    public enum State { EMPTY, READY, IN_FLIGHT, RETIRING, QUARANTINED }

    public sealed interface Failure permits Admission, MemoryRejected {}
    public enum Admission implements Failure { IN_FLIGHT, RETIRING, QUARANTINED }
    public record MemoryRejected(MemoryError cause) implements Failure {}

    public interface Fence {
        boolean completed();
        void close();
    }

    private final Thread owner = Thread.currentThread();
    private final MemoryBudget budget;
    private final IntFunction<T> allocate;
    private final Consumer<T> release;
    private final Supplier<Fence> insertFence;
    private State state = State.EMPTY;
    private MemoryReservation charge;
    private T buffer;
    private Fence fence;

    /** Backend callbacks run on the owner and must not reenter this controller. */
    public SurveyGpuDeviceBuffer(MemoryBudget budget, IntFunction<T> allocate,
            Consumer<T> release, Supplier<Fence> insertFence) {
        this.budget = requireNonNull(budget);
        this.allocate = requireNonNull(allocate);
        this.release = requireNonNull(release);
        this.insertFence = requireNonNull(insertFence);
    }

    public State state() {
        checkOwner();
        return state;
    }

    /** Internal acquisition only; production callers submit inside the fenced callback. */
    Result<T, Failure> prepare() {
        checkOwner();
        return switch (state) {
            case READY -> ok(buffer);
            case IN_FLIGHT -> pollReusable();
            case RETIRING -> err(Admission.RETIRING);
            case QUARANTINED -> err(Admission.QUARANTINED);
            case EMPTY -> budget.reserve(CAPACITY_BYTES)
                    .<Failure>mapErr(MemoryRejected::new).andThen(this::allocate);
        };
    }

    private Result<T, Failure> allocate(MemoryReservation reservation) {
        charge = reservation;
        // The foreign backend may have allocated before throwing. Never claim
        // physical release when no handle has been returned.
        state = State.QUARANTINED;
        buffer = requireNonNull(allocate.apply(CAPACITY_BYTES));
        state = State.READY;
        return ok(buffer);
    }

    /**
     * Borrow only for one synchronous submission. A busy prior fence returns
     * IN_FLIGHT without invoking the callback; a completed fence is closed before
     * reuse. Unexpected callback/fence failures leave the generation quarantined.
     * All passes opened by the callback must close before it returns.
     */
    public Result<Unit, Failure> submit(Consumer<T> commands) {
        checkOwner();
        requireNonNull(commands);
        return submitResult(handle -> {
            commands.accept(handle);
            return Unit.INSTANCE;
        });
    }

    /** Package-local composition; even a typed command refusal is fenced. */
    <R> Result<R, Failure> submitResult(Function<T, R> commands) {
        checkOwner();
        requireNonNull(commands);
        return prepare().andThen(handle -> {
            state = State.QUARANTINED;
            R result = requireNonNull(commands.apply(handle));
            fence = requireNonNull(insertFence.get());
            state = State.IN_FLIGHT;
            return ok(result);
        });
    }

    private Result<T, Failure> pollReusable() {
        state = State.QUARANTINED;
        if (!fence.completed()) {
            state = State.IN_FLIGHT;
            return err(Admission.IN_FLIGHT);
        }
        fence.close();
        fence = null;
        state = State.READY;
        return ok(buffer);
    }

    /** Idempotent request. Fence insertion must occur outside an active render pass. */
    public void retire() {
        checkOwner();
        if (state == State.READY) {
            state = State.QUARANTINED;
            fence = requireNonNull(insertFence.get());
            state = State.RETIRING;
        } else if (state == State.IN_FLIGHT) {
            // Submission already fenced all references: never insert a redundant fence.
            state = State.RETIRING;
        }
    }

    /** Nonblocking poll; true only when there is no owned or uncertain generation. */
    public boolean poll() {
        checkOwner();
        return switch (state) {
            case EMPTY -> true;
            case READY, IN_FLIGHT, QUARANTINED -> false;
            case RETIRING -> pollFence();
        };
    }

    private boolean pollFence() {
        // Any exceptional operation keeps the generation charged and unborrowable.
        state = State.QUARANTINED;
        if (!fence.completed()) {
            state = State.RETIRING;
            return false;
        }
        fence.close();
        release.accept(buffer);
        charge.close();
        fence = null;
        buffer = null;
        charge = null;
        state = State.EMPTY;
        return true;
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Survey device buffer belongs to another thread");
        }
    }
}
