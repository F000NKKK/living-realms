package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static java.util.Objects.requireNonNull;

/** Explicit clip-space convention; no dependency on game camera or matrix classes. */
public final class SurveyClipFrustum {

    public static final int MATRIX_ELEMENTS = 16;
    private static final int ROW_ELEMENTS = 4;
    private static final int X_ROW = 0;
    private static final int Y_ROW = 1;
    private static final int Z_ROW = 2;
    private static final int W_ROW = 3;

    public enum Depth { NEGATIVE_ONE_TO_ONE, ZERO_TO_ONE }

    public enum Error { LENGTH, COEFFICIENT, FRUSTUM }

    private SurveyClipFrustum() {}

    /**
     * Matrix maps camera-relative world column vectors to homogeneous clip space.
     * Coefficients are row-major, independent of the source library's storage layout.
     * Positive homogeneous W and the chosen clip-depth inequalities define the
     * inward planes. Reversed finite depth needs no special case: both ends are tested.
     * Invalid, degenerate (including infinite-far) projections require fail-open fallback.
     */
    public static Result<SurveyFrustum, Error> fromRowMajor(double originX, double originY,
            double originZ, double[] matrix, Depth depth) {
        requireNonNull(depth);
        if (matrix == null || matrix.length != MATRIX_ELEMENTS) {
            return err(Error.LENGTH);
        }
        for (double coefficient : matrix) {
            if (!Double.isFinite(coefficient)) {
                return err(Error.COEFFICIENT);
            }
        }
        var near = depth == Depth.ZERO_TO_ONE
                ? row(matrix, Z_ROW)
                : combine(matrix, W_ROW, Z_ROW, 1);
        return SurveyFrustum.create(originX, originY, originZ, List.of(
                combine(matrix, W_ROW, X_ROW, 1),
                combine(matrix, W_ROW, X_ROW, -1),
                combine(matrix, W_ROW, Y_ROW, 1),
                combine(matrix, W_ROW, Y_ROW, -1),
                near,
                combine(matrix, W_ROW, Z_ROW, -1)))
                .mapErr(error -> Error.FRUSTUM);
    }

    private static SurveyFrustum.Plane row(double[] matrix, int row) {
        int start = row * ROW_ELEMENTS;
        return new SurveyFrustum.Plane(matrix[start], matrix[start + 1], matrix[start + 2], matrix[start + 3]);
    }

    private static SurveyFrustum.Plane combine(double[] matrix, int first, int second, int sign) {
        int a = first * ROW_ELEMENTS;
        int b = second * ROW_ELEMENTS;
        return new SurveyFrustum.Plane(
                matrix[a] + sign * matrix[b],
                matrix[a + 1] + sign * matrix[b + 1],
                matrix[a + 2] + sign * matrix[b + 2],
                matrix[a + 3] + sign * matrix[b + 3]);
    }
}
