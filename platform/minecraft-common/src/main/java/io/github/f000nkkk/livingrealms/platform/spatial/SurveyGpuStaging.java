package io.github.f000nkkk.livingrealms.platform.spatial;

import java.lang.foreign.Arena;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Function;
import java.util.function.Supplier;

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
        return createNative(budget, SurveyGpuBatchEncoder.MAX_BATCH_BYTES);
    }

    public static final int FRAME_BYTES = SurveyGpuDeviceBuffer.CAPACITY_BYTES + SurveyGpuWirePlan.MATRIX_BYTES;

    /** Retain one entire frame and its matrix until a foreign completion fence permits reuse. */
    public static Result<SurveyGpuStaging, MemoryError> createFrame(MemoryBudget budget) {
        return createNative(budget, FRAME_BYTES);
    }

    private static Result<SurveyGpuStaging, MemoryError> createNative(MemoryBudget budget, int bytes) {
        return create(budget, bytes, Arena::ofConfined, arena ->
                arena.allocate(bytes, Float.BYTES).asByteBuffer().order(ByteOrder.nativeOrder()));
    }

    /** Package-local fault injection at the native allocation boundary. */
    static Result<SurveyGpuStaging, MemoryError> create(MemoryBudget budget,
            Supplier<Arena> open, Function<Arena, ByteBuffer> allocate) {
        return create(budget, SurveyGpuBatchEncoder.MAX_BATCH_BYTES, open, allocate);
    }

    private static Result<SurveyGpuStaging, MemoryError> create(MemoryBudget budget, int bytes,
            Supplier<Arena> open, Function<Arena, ByteBuffer> allocate) {
        requireNonNull(open);
        requireNonNull(allocate);
        return requireNonNull(budget).reserve(bytes)
                .andThen(charge -> allocate(charge, open, allocate));
    }

    private static Result<SurveyGpuStaging, MemoryError> allocate(MemoryReservation charge,
            Supplier<Arena> open, Function<Arena, ByteBuffer> allocate) {
        // If opening fails, no native allocation has transferred to this owner.
        Arena arena = SurveyMapTransfer.retain(charge, ignored -> requireNonNull(open.get()),
                MemoryReservation::close);
        // Once the arena exists, return the charge only after physical release.
        return SurveyMapTransfer.retain(arena,
                owned -> ok(new SurveyGpuStaging(charge, owned, requireNonNull(allocate.apply(owned)))),
                owned -> {
                    owned.close();
                    charge.close();
                });
    }

    /**
     * Encode and synchronously consume one batch. No upload on typed refusal or
     * an empty batch. Both views are reused. Callback failure propagates to the
     * backend boundary; it is not proof that asynchronous GPU work was retired.
     */
    public Result<Integer, SurveyGpuBatchEncoder.Error> packAndCopy(int[] source, int count,
            BlockPoint anchor, SurveyGpuBatchEncoder.Visibility visibility, Upload upload) {
        return pack(source, count, anchor, visibility, upload, false);
    }

    /**
     * Frame-owner path. The borrowed view can be referenced by an asynchronous
     * backend until its submission fence completes. The owner must not call
     * pack or close while those references may remain. No per-batch overwrite.
     */
    Result<Integer, SurveyGpuBatchEncoder.Error> packFrame(int[] source, int count,
            BlockPoint anchor, SurveyGpuBatchEncoder.Visibility visibility, Upload upload) {
        return pack(source, count, anchor, visibility, upload, true);
    }

    private Result<Integer, SurveyGpuBatchEncoder.Error> pack(int[] source, int count,
            BlockPoint anchor, SurveyGpuBatchEncoder.Visibility visibility, Upload upload, boolean frame) {
        checkIdle();
        requireNonNull(upload);
        busy = true;
        try {
            buffer.clear();
            var result = frame ? SurveyGpuBatchEncoder.encodeFrame(source, count, anchor, visibility, buffer)
                    : SurveyGpuBatchEncoder.encode(source, count, anchor, visibility, buffer);
            return result.inspect(packed -> {
                if (packed > 0) {
                    readable.clear();
                    readable.order(ByteOrder.nativeOrder());
                    readable.limit(buffer.position());
                    upload.copy(readable);
                }
            });
        } finally {
            busy = false;
        }
    }

    /**
     * The matrix occupies a nonoverlapping tail in frame staging. Call only
     * from the admitted frame owner, before packing the instance prefix.
     * The returned read-only view has a distinct position/limit from the prefix.
     */
    Result<ByteBuffer, SurveyGpuWirePlan.Error> writeFrameMatrix(float[] columnMajor) {
        checkIdle();
        var matrix = buffer.slice(SurveyGpuDeviceBuffer.CAPACITY_BYTES, SurveyGpuWirePlan.MATRIX_BYTES)
                .order(ByteOrder.nativeOrder());
        return SurveyGpuWirePlan.writeMatrix(columnMajor, matrix).map(ignored -> {
            matrix.flip();
            return matrix.asReadOnlyBuffer().order(ByteOrder.nativeOrder());
        });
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
