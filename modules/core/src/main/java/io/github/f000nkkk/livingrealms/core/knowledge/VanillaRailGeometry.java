package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Conservative loader-neutral geometry for ordinary vanilla minecart rails.
 * Does not authorize placement or assert that native neighbor updates preserve
 * the proposal. Curves adjacent to elevation changes are deliberately refused.
 */
public final class VanillaRailGeometry {
    public static final int MAX_CELLS = 64;

    public enum Failure { INVALID_LENGTH, REPEATED_CELL, INVALID_STEP, INVALID_SLOPE }
    public enum Shape {
        NORTH_SOUTH, EAST_WEST,
        ASCENDING_EAST, ASCENDING_WEST, ASCENDING_NORTH, ASCENDING_SOUTH,
        SOUTH_EAST, SOUTH_WEST, NORTH_WEST, NORTH_EAST
    }

    private record Direction(int mask, Shape straight, Shape ascending) {}
    private static final Direction EAST = new Direction(1, Shape.EAST_WEST, Shape.ASCENDING_EAST);
    private static final Direction WEST = new Direction(2, Shape.EAST_WEST, Shape.ASCENDING_WEST);
    private static final Direction SOUTH = new Direction(4, Shape.NORTH_SOUTH, Shape.ASCENDING_SOUTH);
    private static final Direction NORTH = new Direction(8, Shape.NORTH_SOUTH, Shape.ASCENDING_NORTH);
    private static final Map<Integer, Direction> DIRECTIONS = Map.of(1, EAST, -1, WEST, 2, SOUTH, -2, NORTH);
    private static final Map<Integer, Shape> FLAT = Map.of(
            3, Shape.EAST_WEST, 12, Shape.NORTH_SOUTH,
            5, Shape.SOUTH_EAST, 6, Shape.SOUTH_WEST,
            9, Shape.NORTH_EAST, 10, Shape.NORTH_WEST);

    public record Segment(BlockPoint point, Shape shape) {}

    private VanillaRailGeometry() {}

    /**
     * Validate all cells before producing an immutable list. Two neighbors
     * above the current cell cannot be served by one ascending rail.
     * Endpoints extrapolate straight track toward the single neighbor.
     * Junctions, powered rails, track spacing and external connections are
     * separate design and live-world validation stages.
     */
    public static Result<List<Segment>, Failure> plan(List<BlockPoint> cells) {
        requireNonNull(cells);
        if (cells.size() < 2 || cells.size() > MAX_CELLS) {
            return err(Failure.INVALID_LENGTH);
        }
        var seen = new HashSet<BlockPoint>();
        for (var point : cells) {
            if (!seen.add(requireNonNull(point))) {
                return err(Failure.REPEATED_CELL);
            }
        }
        for (int i = 1; i < cells.size(); i++) {
            var a = cells.get(i - 1);
            var b = cells.get(i);
            if (Math.abs((long) a.x() - b.x()) + Math.abs((long) a.z() - b.z()) != 1
                    || Math.abs((long) a.y() - b.y()) > 1) {
                return err(Failure.INVALID_STEP);
            }
        }
        var segments = new ArrayList<Segment>(cells.size());
        segments.add(endpoint(cells.getFirst(), cells.get(1)));
        for (int i = 1; i < cells.size() - 1; i++) {
            var point = cells.get(i);
            var previous = cells.get(i - 1);
            var next = cells.get(i + 1);
            var shape = turnShape(previous, point, next);
            if (shape == null) {
                return err(Failure.INVALID_SLOPE);
            }
            segments.add(new Segment(point, shape));
        }
        segments.add(endpoint(cells.getLast(), cells.get(cells.size() - 2)));
        return ok(List.copyOf(segments));
    }

    /**
     * Shared local geometry rule. Caller has validated adjacent cardinal
     * steps and elevation differences. Null denotes an impossible shape.
     * Avoids constructing a temporary route and collection per search edge.
     */
    static Shape turnShape(BlockPoint previous, BlockPoint point, BlockPoint next) {
        var a = direction(point, previous);
        var b = direction(point, next);
        if (a == b) return null;
        boolean higherA = previous.y() > point.y();
        boolean higherB = next.y() > point.y();
        if (higherA && higherB) return null;
        var flat = FLAT.get(a.mask() | b.mask());
        if (a.straight() != b.straight()) {
            return previous.y() == point.y() && next.y() == point.y() ? flat : null;
        }
        return higherA ? a.ascending() : higherB ? b.ascending() : flat;
    }

    private static Segment endpoint(BlockPoint point, BlockPoint neighbor) {
        var direction = direction(point, neighbor);
        return new Segment(point, neighbor.y() > point.y() ? direction.ascending() : direction.straight());
    }

    private static Direction direction(BlockPoint from, BlockPoint to) {
        // Validated adjacent cardinal coordinates; subtraction cannot overflow.
        return DIRECTIONS.get(to.x() - from.x() + 2 * (to.z() - from.z()));
    }
}
