package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Some;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;

/** Loader-independent ray projection and finite axis-handle picking in world block units. */
public final class SpatialAxisManipulator {
    public static final double IDLE_LENGTH = 1.15;
    public static final double ACTIVE_LENGTH = 1.65;
    public static final double PICK_RADIUS = 0.15;
    private static final double PARALLEL_EPSILON = 1e-8;
    private static final Axis[] AXES = Axis.values();

    private SpatialAxisManipulator() {}

    public enum Axis {
        X, Y, Z
    }

    /** Discrete bounded world-space sizing: stable geometry within each distance band. */
    public enum GuideScale {
        NEAR(1), MEDIUM(2), FAR(4), DISTANT(8);

        private static final double BASE_DISTANCE = 16.0;
        private static final double EXPAND_THRESHOLD = 1.125;
        private static final double SHRINK_THRESHOLD = 0.875;
        private final int factor;

        GuideScale(int factor) {
            this.factor = factor;
        }

        public int factor() {
            return factor;
        }

        public static GuideScale forEye(Vector eye, BlockPoint anchor) {
            return select(distanceSquared(eye, anchor), BASE_DISTANCE, BASE_DISTANCE * MEDIUM.factor,
                    BASE_DISTANCE * FAR.factor);
        }

        /** Retain the current band within a 12.5% deadband; large jumps select their final band directly. */
        public static GuideScale forEye(Vector eye, BlockPoint anchor, GuideScale previous) {
            return select(distanceSquared(eye, anchor), boundary(NEAR, previous),
                    boundary(MEDIUM, previous), boundary(FAR, previous));
        }

        private static double distanceSquared(Vector eye, BlockPoint anchor) {
            if (!eye.finite()) {
                return Double.NaN;
            }
            double x = eye.x() - (anchor.x() + 0.5);
            double y = eye.y() - (anchor.y() + 0.5);
            double z = eye.z() - (anchor.z() + 0.5);
            // Overflow saturates to the distant band; no square root is needed.
            return x * x + y * y + z * z;
        }

        private static double boundary(GuideScale lower, GuideScale previous) {
            return BASE_DISTANCE * lower.factor * (previous.factor <= lower.factor
                    ? EXPAND_THRESHOLD : SHRINK_THRESHOLD);
        }

        private static GuideScale select(double squared, double near, double medium, double far) {
            if (Double.isNaN(squared) || squared <= near * near) {
                return NEAR;
            }
            if (squared <= medium * medium) {
                return MEDIUM;
            }
            return squared <= far * far ? FAR : DISTANT;
        }
    }

    public record Vector(double x, double y, double z) {
        double component(Axis axis) {
            return switch (axis) {
                case X -> x;
                case Y -> y;
                case Z -> z;
            };
        }

        double dot(Vector other) {
            return x * other.x + y * other.y + z * other.z;
        }

        boolean finite() {
            return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
        }
    }

    public record Ray(Vector origin, Vector direction) {}
    public record Hit(Axis axis, double coordinate) {}

    /** A normalized ray and local offset from the block centre. */
    private record LocalRay(Vector offset, Vector direction, double alongRay) {
        private static Option<LocalRay> from(Ray ray, BlockPoint point) {
            if (!ray.origin().finite() || !ray.direction().finite()) {
                return none();
            }
            var direction = ray.direction();
            double norm = Math.hypot(Math.hypot(direction.x(), direction.y()), direction.z());
            if (norm == 0 || !Double.isFinite(norm)) {
                return none();
            }
            var origin = ray.origin();
            var offset = new Vector(origin.x() - (point.x() + 0.5),
                    origin.y() - (point.y() + 0.5), origin.z() - (point.z() + 0.5));
            var unit = new Vector(direction.x() / norm, direction.y() / norm, direction.z() / norm);
            return some(new LocalRay(offset, unit, offset.dot(unit)));
        }

        // NaN is an internal primitive sentinel only; public callers receive Foundation Option.
        private double project(Axis axis) {
            double parallel = direction.component(axis);
            double denominator = 1 - parallel * parallel;
            if (denominator <= PARALLEL_EPSILON) {
                return Double.NaN;
            }
            double coordinate = (offset.component(axis) - parallel * alongRay) / denominator;
            double depth = coordinate * parallel - alongRay;
            return Double.isFinite(coordinate) && Double.isFinite(depth) && depth >= 0
                    ? coordinate : Double.NaN;
        }

        private double distanceSquared(Axis axis, double coordinate) {
            double depth = Math.max(0, coordinate * direction.component(axis) - alongRay);
            double x = offset.x() + depth * direction.x() - (axis == Axis.X ? coordinate : 0);
            double y = offset.y() + depth * direction.y() - (axis == Axis.Y ? coordinate : 0);
            double z = offset.z() + depth * direction.z() - (axis == Axis.Z ? coordinate : 0);
            return x * x + y * y + z * z;
        }
    }

    /** Closest signed coordinate on an infinite axis, rejecting parallel and behind-camera rays. */
    public static Option<Double> project(Ray ray, BlockPoint point, Axis axis) {
        if (!(LocalRay.from(ray, point) instanceof Some<LocalRay>(var local))) {
            return none();
        }
        double coordinate = local.project(axis);
        return Double.isNaN(coordinate) ? none() : some(coordinate);
    }

    /** Select a visible finite guide by smallest ray distance; ties prefer the active axis. */
    public static Option<Hit> pick(Ray ray, BlockPoint point, Axis active) {
        return pick(ray, point, active, GuideScale.NEAR);
    }

    public static Option<Hit> pick(Ray ray, BlockPoint point, Axis active, GuideScale scale) {
        if (!(LocalRay.from(ray, point) instanceof Some<LocalRay>(var local))) {
            return none();
        }
        int bestIndex = -1;
        double bestCoordinate = 0;
        double radius = PICK_RADIUS * scale.factor();
        double bestDistance = radius * radius;
        for (int i = 0; i < AXES.length; i++) {
            var axis = AXES[i];
            double coordinate = local.project(axis);
            if (Double.isNaN(coordinate)) {
                continue;
            }
            double length = (axis == active ? ACTIVE_LENGTH : IDLE_LENGTH) * scale.factor();
            double clamped = Math.clamp(coordinate, -length, length);
            double distance = local.distanceSquared(axis, clamped);
            if (distance < bestDistance || (distance == bestDistance && axis == active)) {
                bestIndex = i;
                bestCoordinate = coordinate;
                bestDistance = distance;
            }
        }
        return bestIndex < 0 ? none() : some(new Hit(AXES[bestIndex], bestCoordinate));
    }
}
