package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.List;

import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Immutable camera-relative frustum, independent of clip-depth convention and loader.
 * The frame adapter supplies six inward-facing half spaces (inside: ax+by+cz+d >= 0)
 * in coordinates relative to the same camera origin. No camera state is retained globally.
 * This is a conservative AABB rejection test, not an exact polyhedron intersection test.
 */
public final class SurveyFrustum {

    public static final int PLANE_COUNT = 6;
    private static final double BOUNDARY_MARGIN = 1.0e-7;
    private static final double ROUNDING_ULPS = 8.0;

    public enum Error { ORIGIN, PLANE_COUNT, PLANE }

    public record Plane(double a, double b, double c, double d) {}

    private final double originX;
    private final double originY;
    private final double originZ;
    private final Plane[] planes;

    private SurveyFrustum(double originX, double originY, double originZ, Plane[] planes) {
        this.originX = originX;
        this.originY = originY;
        this.originZ = originZ;
        this.planes = planes;
    }

    /** Reject unusable frame data; a caller without a valid frustum must not cull. */
    public static Result<SurveyFrustum, Error> create(double x, double y, double z, List<Plane> input) {
        requireNonNull(input);
        if (!finite(x, y, z)) {
            return err(Error.ORIGIN);
        }
        if (input.size() != PLANE_COUNT) {
            return err(Error.PLANE_COUNT);
        }
        var normalized = new Plane[PLANE_COUNT];
        for (int i = 0; i < PLANE_COUNT; i++) {
            var plane = input.get(i);
            if (plane == null || !finite(plane.a(), plane.b(), plane.c()) || !Double.isFinite(plane.d())) {
                return err(Error.PLANE);
            }
            // Scale first so large and subnormal normals do not overflow or underflow their norm.
            double scale = Math.max(Math.abs(plane.a()), Math.max(Math.abs(plane.b()), Math.abs(plane.c())));
            if (scale == 0) {
                return err(Error.PLANE);
            }
            double a = plane.a() / scale;
            double b = plane.b() / scale;
            double c = plane.c() / scale;
            double norm = Math.sqrt(a * a + b * b + c * c);
            double d = (plane.d() / scale) / norm;
            if (!Double.isFinite(d)) {
                return err(Error.PLANE);
            }
            normalized[i] = new Plane(a / norm, b / norm, c / norm, d);
        }
        return ok(new SurveyFrustum(x, y, z, normalized));
    }

    /** Unit block outer faces, widened before adding one at signed-int extremes. */
    public boolean includesBlock(int x, int y, int z) {
        return includes(x, y, z, (double) x + 1, (double) y + 1, (double) z + 1);
    }

    /**
     * True means potentially visible. A plane rejects only if its maximum support
     * vertex is strictly outside, allowing contact and a conservative rounding margin.
     * Invalid or unrepresentable query geometry fails open. No per-query allocation.
     */
    public boolean includes(double minX, double minY, double minZ,
            double maxX, double maxY, double maxZ) {
        if (!finite(minX, minY, minZ) || !finite(maxX, maxY, maxZ)
                || minX > maxX || minY > maxY || minZ > maxZ) {
            return true;
        }
        double x0 = minX - originX;
        double y0 = minY - originY;
        double z0 = minZ - originZ;
        double x1 = maxX - originX;
        double y1 = maxY - originY;
        double z1 = maxZ - originZ;
        if (!finite(x0, y0, z0) || !finite(x1, y1, z1)) {
            return true;
        }
        for (var plane : planes) {
            double x = plane.a() * (plane.a() >= 0 ? x1 : x0);
            double y = plane.b() * (plane.b() >= 0 ? y1 : y0);
            double z = plane.c() * (plane.c() >= 0 ? z1 : z0);
            double distance = x + y + z + plane.d();
            double magnitude = Math.abs(x) + Math.abs(y) + Math.abs(z) + Math.abs(plane.d());
            if (Double.isFinite(distance) && Double.isFinite(magnitude)
                    && distance < -Math.max(BOUNDARY_MARGIN, ROUNDING_ULPS * Math.ulp(magnitude))) {
                return false;
            }
        }
        return true;
    }

    private static boolean finite(double x, double y, double z) {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
    }
}
