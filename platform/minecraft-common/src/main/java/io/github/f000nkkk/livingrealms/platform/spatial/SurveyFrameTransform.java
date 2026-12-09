package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.foundation.types.Unit;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Camera-relative local-to-clip transform; independent of game math and graphics APIs. */
public final class SurveyFrameTransform {

    private static final int WIDTH = 4;
    private static final int TRANSLATION = 3;

    public enum Error { MATRIX, CAMERA, TARGET, OVERFLOW }

    private SurveyFrameTransform() {}

    /**
     * Column-major projection * camera-relative view * translate(anchor - camera).
     * Both inputs must already use the current frame's clip convention; no depth
     * conversion is applied. Relative translation is computed in double precision
     * before rounding the final coefficients to FP32. Inputs and target may not
     * alias. Caller owns stable input arrays and a reusable output array.
     * Expected errors leave the target untouched.
     */
    public static Result<Unit, Error> compose(float[] projection, float[] view,
            BlockPoint anchor, double cameraX, double cameraY, double cameraZ, float[] target) {
        requireNonNull(anchor);
        if (!finiteMatrix(projection) || !finiteMatrix(view)) {
            return err(Error.MATRIX);
        }
        if (!Double.isFinite(cameraX) || !Double.isFinite(cameraY) || !Double.isFinite(cameraZ)) {
            return err(Error.CAMERA);
        }
        if (target == null || target.length != SurveyGpuWirePlan.MATRIX_ELEMENTS
                || target == projection || target == view) {
            return err(Error.TARGET);
        }
        double x = anchor.x() - cameraX;
        double y = anchor.y() - cameraY;
        double z = anchor.z() - cameraZ;
        // Preflight every coefficient. Two bounded passes avoid a temporary array
        // and ensure an overflow cannot expose a partially written transform.
        for (int i = 0; i < SurveyGpuWirePlan.MATRIX_ELEMENTS; i++) {
            if (!Float.isFinite(coefficient(projection, view, i, x, y, z))) {
                return err(Error.OVERFLOW);
            }
        }
        for (int i = 0; i < SurveyGpuWirePlan.MATRIX_ELEMENTS; i++) {
            target[i] = coefficient(projection, view, i, x, y, z);
        }
        return ok();
    }

    private static boolean finiteMatrix(float[] matrix) {
        if (matrix == null || matrix.length != SurveyGpuWirePlan.MATRIX_ELEMENTS) {
            return false;
        }
        for (float value : matrix) {
            if (!Float.isFinite(value)) {
                return false;
            }
        }
        return true;
    }

    private static float coefficient(float[] projection, float[] view, int index,
            double x, double y, double z) {
        int row = index % WIDTH;
        int column = index / WIDTH;
        if (column == TRANSLATION) {
            return (float) (product(projection, view, row, 0) * x
                    + product(projection, view, row, 1) * y
                    + product(projection, view, row, 2) * z
                    + product(projection, view, row, TRANSLATION));
        }
        return (float) product(projection, view, row, column);
    }

    private static double product(float[] projection, float[] view, int row, int column) {
        double value = 0;
        for (int k = 0; k < WIDTH; k++) {
            value += (double) projection[k * WIDTH + row] * view[column * WIDTH + k];
        }
        return value;
    }
}
