package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

/** Fixed-size sampling of the twelve actual edges of an inclusive block cuboid. */
public final class ZoneWireframe {

    public static final int POINTS_PER_BOX = 44;
    private static final double[] FRACTIONS = {0.25, 0.5, 0.75};

    public record Point(double x, double y, double z) {}

    private ZoneWireframe() {}

    public static List<Point> points(Cuboid bounds) {
        double x = bounds.min().x();
        double y = bounds.min().y();
        double z = bounds.min().z();
        // Convert inclusive blocks to the outer block faces; widen before adding.
        double maxX = (double) bounds.max().x() + 1;
        double maxY = (double) bounds.max().y() + 1;
        double maxZ = (double) bounds.max().z() + 1;
        var a = new Point(x, y, z);
        var b = new Point(maxX, y, z);
        var c = new Point(maxX, y, maxZ);
        var d = new Point(x, y, maxZ);
        var e = new Point(x, maxY, z);
        var f = new Point(maxX, maxY, z);
        var g = new Point(maxX, maxY, maxZ);
        var h = new Point(x, maxY, maxZ);
        var points = new ArrayList<>(List.of(a, b, c, d, e, f, g, h));
        edge(points, a, b);
        edge(points, b, c);
        edge(points, c, d);
        edge(points, d, a);
        edge(points, e, f);
        edge(points, f, g);
        edge(points, g, h);
        edge(points, h, e);
        edge(points, a, e);
        edge(points, b, f);
        edge(points, c, g);
        edge(points, d, h);
        return List.copyOf(points);
    }

    private static void edge(List<Point> points, Point start, Point end) {
        for (double t : FRACTIONS) {
            points.add(new Point(interpolate(start.x(), end.x(), t), interpolate(start.y(), end.y(), t),
                    interpolate(start.z(), end.z(), t)));
        }
    }

    private static double interpolate(double from, double to, double t) {
        return from + (to - from) * t;
    }
}
