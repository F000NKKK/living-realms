package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.function.Consumer;
import java.util.function.IntFunction;
import java.util.function.Supplier;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Render-owner lifecycle for one device allocation. The backend must insert the
 * retirement fence after the last submitted reference to the buffer. No new
 * references or writes after retirement. The borrowed READY buffer is not
 * itself a permit to overwrite in-flight bytes.
 */
public final class SurveyGpuDeviceBuffer<T> {

    public static final int CAPACITY_BYTES = SampleArchiveCodec.MAX_BLOCKS * SurveyGpuBatchEncoder.STRIDE_BYTES;

    public enum State { EMPTY, READY, RETIRING, QUARANTINED }

    public sealed interface Failure permits Admission, MemoryRejected {}
    public enum Admission implements Failure { RETIRING, QUARANTINED }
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

    /** At most one generation. An unexpected allocation failure is conservative. */
    public Result<T, Failure> prepare() {
        checkOwner();
        return switch (state) {
            case READY -> ok(buffer);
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

    /** Idempotent request. Fence insertion must occur outside an active render pass. */
    public void retire() {
        checkOwner();
        if (state == State.READY) {
            state = State.QUARANTINED;
            fence = requireNonNull(insertFence.get());
            state = State.RETIRING;
        }
    }

    /** Nonblocking poll; true only when there is no owned or uncertain generation. */
    public boolean poll() {
        checkOwner();
        return switch (state) {
            case EMPTY -> true;
            case READY, QUARANTINED -> false;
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
