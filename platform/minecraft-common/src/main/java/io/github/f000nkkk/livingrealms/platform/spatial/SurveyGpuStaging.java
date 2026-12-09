package io.github.f000nkkk.livingrealms.platform.spatial;

import java.lang.foreign.Arena;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryError;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryReservation;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** One confined, explicitly charged CPU staging allocation; never owns GPU resources. */
public final class SurveyGpuStaging implements AutoCloseable {

    @FunctionalInterface
    public interface Upload {
        /**
         * Synchronously consume/copy exactly the remaining bytes before returning.
         * Do not retain the borrowed view, reenter the staging owner, or defer reading.
         */
        void copy(ByteBuffer bytes);
    }

    private final Thread owner = Thread.currentThread();
    private final MemoryReservation reservation;
    private final Arena arena;
    private final ByteBuffer buffer;
    private final ByteBuffer readable;
    private boolean busy;
    private boolean closed;

    private SurveyGpuStaging(MemoryReservation reservation, Arena arena, ByteBuffer buffer) {
        this.reservation = reservation;
        this.arena = arena;
        this.buffer = buffer;
        readable = buffer.asReadOnlyBuffer().order(ByteOrder.nativeOrder());
    }

    public static Result<SurveyGpuStaging, MemoryError> create(MemoryBudget budget) {
        return requireNonNull(budget).reserve(SurveyGpuBatchEncoder.MAX_BATCH_BYTES)
                .andThen(SurveyGpuStaging::allocate);
    }

    private static Result<SurveyGpuStaging, MemoryError> allocate(MemoryReservation charge) {
        // The helper closes the physical allocation before returning its logical charge.
        Arena arena;
        try {
            arena = Arena.ofConfined();
        } catch (RuntimeException | Error failure) {
            charge.close();
            throw failure;
        }
        try {
            var bytes = arena.allocate(SurveyGpuBatchEncoder.MAX_BATCH_BYTES, Float.BYTES)
                    .asByteBuffer().order(ByteOrder.nativeOrder());
            return ok(new SurveyGpuStaging(charge, arena, bytes));
        } catch (RuntimeException | Error failure) {
            try {
                arena.close();
                charge.close();
            } catch (RuntimeException | Error cleanup) {
                if (cleanup != failure) {
                    failure.addSuppressed(cleanup);
                }
            }
            throw failure;
        }
    }

    /**
     * Encode and synchronously consume one batch. No upload on typed refusal or
     * an empty batch. Both views are reused. Callback failure propagates to the
     * backend boundary; it is not proof that asynchronous GPU work was retired.
     */
    public Result<Integer, SurveyGpuBatchEncoder.Error> packAndCopy(int[] source, int count,
            BlockPoint anchor, SurveyGpuBatchEncoder.Visibility visibility, Upload upload) {
        checkIdle();
        requireNonNull(upload);
        busy = true;
        try {
            buffer.clear();
            return SurveyGpuBatchEncoder.encode(source, count, anchor, visibility, buffer)
                    .inspect(packed -> {
                        if (packed > 0) {
                            readable.clear();
                            readable.limit(buffer.position());
                            upload.copy(readable);
                        }
                    });
        } finally {
            busy = false;
        }
    }

    /** Physical release precedes accounting release; failed close retains its charge. */
    @Override
    public void close() {
        checkOwner();
        if (closed) {
            return;
        }
        if (busy) {
            throw new IllegalStateException("Survey staging callback is active");
        }
        arena.close();
        reservation.close();
        closed = true;
    }

    private void checkIdle() {
        checkOwner();
        if (closed || busy) {
            throw new IllegalStateException("Survey staging is closed or busy");
        }
    }

    private void checkOwner() {
        if (Thread.currentThread() != owner) {
            throw new IllegalStateException("Survey staging belongs to another thread");
        }
    }
}
