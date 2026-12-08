package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Ray;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Vector;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Perspective unprojection from logical GUI pixels, independent of Minecraft and its loaders. */
public final class SpatialViewportRay {
    private static final double CLIP_DEPTH = 0.5;
    private static final double NDC_SPAN = 2.0;

    private SpatialViewportRay() {}

    /** One row of the inverse camera-relative view-projection matrix (not world-translated). */
    public record ClipRow(double x, double y, double z, double w) {
        double sample(double nx, double ny) {
            return x * nx + y * ny + z * CLIP_DEPTH + w;
        }
    }

    /**
     * Immutable render-frame snapshot: the eye in world coordinates and four rows of the
     * inverse projection/rotation transform. Clip depth 0.5 is interior to both common
     * depth conventions, including reversed Z. Use the actual rendered projection, not a
     * guessed FOV; GUI pixels and framebuffer pixels may have different scales.
     */
    public record Frame(Vector eye, ClipRow x, ClipRow y, ClipRow z, ClipRow w) {}

    /** Half-open GUI viewport. Refuse off-window or degenerate input rather than jump the draft. */
    public static Option<Ray> ray(Frame frame, double guiX, double guiY, int width, int height) {
        if (width <= 0 || height <= 0 || !(guiX >= 0 && guiX < width && guiY >= 0 && guiY < height)
                || !frame.eye().finite()) {
            return none();
        }
        double nx = NDC_SPAN * (guiX / width) - 1;
        double ny = 1 - NDC_SPAN * (guiY / height);
        double x = frame.x().sample(nx, ny);
        double y = frame.y().sample(nx, ny);
        double z = frame.z().sample(nx, ny);
        double w = frame.w().sample(nx, ny);
        if (!Double.isFinite(w) || w == 0) {
            return none();
        }
        double norm = Math.hypot(Math.hypot(x, y), z);
        if (!Double.isFinite(norm) || norm == 0) {
            return none();
        }
        // Normalize before homogeneous division: a tiny nonzero w must not overflow.
        double sign = Math.copySign(1.0, w);
        return some(new Ray(frame.eye(), new Vector(sign * (x / norm), sign * (y / norm),
                sign * (z / norm))));
    }
}
