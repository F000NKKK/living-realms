package io.github.f000nkkk.livingrealms.platform.spatial;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.knowledge.SampleArchiveCodec;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * CPU staging format for a future instanced unit cube: local FP32 XYZ and
 * four normalized unsigned color bytes (RGBA). No graphics API ownership.
 * The caller supplies and reuses bounded, writable upload storage.
 */
public final class SurveyGpuBatchEncoder {

    public static final int STRIDE_BYTES = 3 * Float.BYTES + Integer.BYTES;
    public static final int COLOR_OFFSET = 3 * Float.BYTES;
    public static final int MAX_BATCH_BYTES = SurveyRenderInstances.BATCH_LIMIT * STRIDE_BYTES;
    // Both integer offset and its unit-cube outer face remain exactly representable in FP32.
    public static final int MAX_LOCAL_OFFSET = 1 << 23;

    public enum Error { COUNT, SOURCE, TARGET, COORDINATE }

    @FunctionalInterface
    public interface Visibility {
        boolean includes(int x, int y, int z);
    }

    private SurveyGpuBatchEncoder() {}

    /**
     * Encode a prefix of CPU instances in stable order, omitting rejected markers.
     * Reserve enough remaining bytes for the worst case before evaluating visibility.
     * Origin is an integer anchor; the frame shader must apply camera-relative
     * anchor translation separately, retaining the fractional camera position.
     * Returns number of packed instances; advances target position by exactly
     * that count times stride, without changing its limit or byte order.
     * Typed refusals leave target untouched. Visibility is trusted, pure and
     * non-reentrant; exceptions from it are caller contract failures.
     */
    public static Result<Integer, Error> encode(int[] source, int count, BlockPoint anchor,
            Visibility visibility, ByteBuffer target) {
        return encodeBounded(source, count, anchor, visibility, target, SurveyRenderInstances.BATCH_LIMIT);
    }

    /** Complete bounded frame, sharing the same preflight and byte format. */
    static Result<Integer, Error> encodeFrame(int[] source, int count, BlockPoint anchor,
            Visibility visibility, ByteBuffer target) {
        return encodeBounded(source, count, anchor, visibility, target, SampleArchiveCodec.MAX_BLOCKS);
    }

    private static Result<Integer, Error> encodeBounded(int[] source, int count, BlockPoint anchor,
            Visibility visibility, ByteBuffer target, int limit) {
        requireNonNull(anchor);
        requireNonNull(visibility);
        if (count < 0 || count > limit) {
            return err(Error.COUNT);
        }
        if (source == null || source.length < count * SurveyRenderInstances.INTS_PER_INSTANCE) {
            return err(Error.SOURCE);
        }
        if (target == null || target.isReadOnly() || target.order() != ByteOrder.nativeOrder()
                || target.remaining() < count * STRIDE_BYTES) {
            return err(Error.TARGET);
        }
        // Validate the entire bounded prefix before writing, even if some records will be filtered.
        for (int i = 0; i < count; i++) {
            int offset = i * SurveyRenderInstances.INTS_PER_INSTANCE;
            if (!local(source[offset], anchor.x()) || !local(source[offset + 1], anchor.y())
                    || !local(source[offset + 2], anchor.z())) {
                return err(Error.COORDINATE);
            }
        }
        int packed = 0;
        for (int i = 0; i < count; i++) {
            int offset = i * SurveyRenderInstances.INTS_PER_INSTANCE;
            int x = source[offset];
            int y = source[offset + 1];
            int z = source[offset + 2];
            if (visibility.includes(x, y, z)) {
                target.putFloat((float) ((long) x - anchor.x()));
                target.putFloat((float) ((long) y - anchor.y()));
                target.putFloat((float) ((long) z - anchor.z()));
                int argb = source[offset + 3];
                target.put((byte) (argb >>> 16));
                target.put((byte) (argb >>> 8));
                target.put((byte) argb);
                target.put((byte) (argb >>> 24));
                packed++;
            }
        }
        return ok(packed);
    }

    private static boolean local(int coordinate, int origin) {
        long offset = (long) coordinate - origin;
        return offset >= -MAX_LOCAL_OFFSET && offset <= MAX_LOCAL_OFFSET;
    }
}
