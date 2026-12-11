package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

/** CPU-side contract for the experimental procedural wire cube shader. */
public final class SurveyGpuWirePlan {

    public static final int VERTICES_PER_INSTANCE = 24;
    public static final int INSTANCE_BINDING = 0;
    public static final int INSTANCE_STEP_RATE = 1;
    public static final int MATRIX_ELEMENTS = 16;
    public static final int MATRIX_BYTES = MATRIX_ELEMENTS * Float.BYTES;
    public static final String POSITION_ATTRIBUTE = "InstanceOrigin";
    public static final String COLOR_ATTRIBUTE = "InstanceColor";

    public enum Error { COUNT, MATRIX, TARGET }

    private SurveyGpuWirePlan() {}

    /** Exact prefix size for a non-indexed instanced draw, including an empty frame. */
    public static Result<Integer, Error> instanceBytes(int count) {
        if (count < 0 || count > SampleArchiveCodec.MAX_BLOCKS) {
            return err(Error.COUNT);
        }
        return ok(count * SurveyGpuBatchEncoder.STRIDE_BYTES);
    }

    /**
     * A column-major local-to-clip matrix, with camera/anchor translation already
     * composed by the caller. Prevalidate before mutating caller-owned storage.
     * This method neither creates nor owns a GPU submission.
     */
    public static Result<Unit, Error> writeMatrix(float[] columnMajor, ByteBuffer target) {
        if (columnMajor == null || columnMajor.length != MATRIX_ELEMENTS) {
            return err(Error.MATRIX);
        }
        for (float value : columnMajor) {
            if (!Float.isFinite(value)) {
                return err(Error.MATRIX);
            }
        }
        if (target == null || target.isReadOnly() || target.order() != ByteOrder.nativeOrder()
                || target.remaining() < MATRIX_BYTES) {
            return err(Error.TARGET);
        }
        for (float value : columnMajor) {
            target.putFloat(value);
        }
        return ok();
    }
}
