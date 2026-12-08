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
    private record LocalRay(Vector offset, Vector direction) {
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
            return some(new LocalRay(new Vector(origin.x() - (point.x() + 0.5),
                    origin.y() - (point.y() + 0.5), origin.z() - (point.z() + 0.5)),
                    new Vector(direction.x() / norm, direction.y() / norm, direction.z() / norm)));
        }

        private Option<Double> project(Axis axis) {
            double parallel = direction.component(axis);
            double denominator = 1 - parallel * parallel;
            if (denominator <= PARALLEL_EPSILON) {
                return none();
            }
            double alongRay = offset.dot(direction);
            double coordinate = (offset.component(axis) - parallel * alongRay) / denominator;
            double depth = coordinate * parallel - alongRay;
            return Double.isFinite(coordinate) && Double.isFinite(depth) && depth >= 0
                    ? some(coordinate) : none();
        }

        private double distanceSquared(Axis axis, double coordinate) {
            double depth = Math.max(0, coordinate * direction.component(axis) - offset.dot(direction));
            double x = offset.x() + depth * direction.x() - (axis == Axis.X ? coordinate : 0);
            double y = offset.y() + depth * direction.y() - (axis == Axis.Y ? coordinate : 0);
            double z = offset.z() + depth * direction.z() - (axis == Axis.Z ? coordinate : 0);
            return x * x + y * y + z * z;
        }
    }

    /** Closest signed coordinate on an infinite axis, rejecting parallel and behind-camera rays. */
    public static Option<Double> project(Ray ray, BlockPoint point, Axis axis) {
        return LocalRay.from(ray, point).andThen(local -> local.project(axis));
    }

    /** Select a visible finite guide by smallest ray distance; ties prefer the active axis. */
    public static Option<Hit> pick(Ray ray, BlockPoint point, Axis active) {
        if (!(LocalRay.from(ray, point) instanceof Some<LocalRay>(var local))) {
            return none();
        }
        Option<Hit> best = none();
        double bestDistance = PICK_RADIUS * PICK_RADIUS;
        for (var axis : AXES) {
            if (!(local.project(axis) instanceof Some<Double>(var coordinate))) {
                continue;
            }
            double length = axis == active ? ACTIVE_LENGTH : IDLE_LENGTH;
            double clamped = Math.clamp(coordinate, -length, length);
            double distance = local.distanceSquared(axis, clamped);
            if (distance < bestDistance || (distance == bestDistance && axis == active)) {
                best = some(new Hit(axis, coordinate));
                bestDistance = distance;
            }
        }
        return best;
    }
}
