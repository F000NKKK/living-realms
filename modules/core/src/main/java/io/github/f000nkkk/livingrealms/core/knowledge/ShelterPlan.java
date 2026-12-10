package io.github.f000nkkk.livingrealms.core.knowledge;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/**
 * Baseline procedural shelter, generated from functional rules rather than
 * a stored building. Immutable constant-size proposal; no world access,
 * material creation, permission or construction authority.
 */
public final class ShelterPlan {

    public static final int MIN_SIDE = 5;
    public static final int MAX_SIDE = 11;
    public static final int MIN_WALL_HEIGHT = 3;
    public static final int MAX_WALL_HEIGHT = 5;

    public enum Failure { INVALID_SIZE, OUTSIDE_PLOT }
    public enum Role { FLOOR, WALL, ROOF, ENTRANCE, CLEARANCE }

    private final Cuboid bounds;
    private final int width;
    private final int depth;
    private final int wallHeight;

    private ShelterPlan(Cuboid bounds, int width, int depth, int wallHeight) {
        this.bounds = bounds;
        this.width = width;
        this.depth = depth;
        this.wallHeight = wallHeight;
    }

    /** Origin is the floor's minimum corner. Roof is one block above the walls. */
    public static Result<ShelterPlan, Failure> create(BlockPoint origin, int width, int depth,
            int wallHeight, Cuboid plot) {
        requireNonNull(origin);
        requireNonNull(plot);
        if (width < MIN_SIDE || width > MAX_SIDE || depth < MIN_SIDE || depth > MAX_SIDE
                || wallHeight < MIN_WALL_HEIGHT || wallHeight > MAX_WALL_HEIGHT) {
            return err(Failure.INVALID_SIZE);
        }
        long maxX = (long) origin.x() + width - 1;
        long maxY = (long) origin.y() + wallHeight + 1;
        long maxZ = (long) origin.z() + depth - 1;
        if (!plot.contains(origin) || maxX > plot.max().x() || maxY > plot.max().y()
                || maxZ > plot.max().z()) {
            return err(Failure.OUTSIDE_PLOT);
        }
        return ok(new ShelterPlan(new Cuboid(origin, new BlockPoint((int) maxX, (int) maxY, (int) maxZ)),
                width, depth, wallHeight));
    }

    public Cuboid bounds() {
        return bounds;
    }

    public int cellCount() {
        return width * depth * (wallHeight + 2);
    }

    /** X fastest, then Z, then Y. The entrance faces minimum Z. */
    public Role roleAt(int index) {
        if (index < 0 || index >= cellCount()) {
            throw new IndexOutOfBoundsException(index);
        }
        int x = index % width;
        int slice = index / width;
        int z = slice % depth;
        int y = slice / depth;
        if (y == 0) {
            return Role.FLOOR;
        }
        if (y == wallHeight + 1) {
            return Role.ROOF;
        }
        if (z == 0 && x == width / 2 && y <= 2) {
            return Role.ENTRANCE;
        }
        if (x == 0 || x == width - 1 || z == 0 || z == depth - 1) {
            return Role.WALL;
        }
        return Role.CLEARANCE;
    }

    /** Zero-based ordinal within the cell's role, in canonical construction order.
     * Constant space and time; entrance cells are excluded from wall ordinals. */
    public int roleOrdinalAt(int index) {
        var role = roleAt(index);
        int x = index % width;
        int slice = index / width;
        int z = slice % depth;
        int y = slice / depth;
        int horizontal = z * width + x;
        return switch (role) {
            case FLOOR, ROOF -> horizontal;
            case ENTRANCE -> y - 1;
            case CLEARANCE -> (y - 1) * (width - 2) * (depth - 2)
                    + (z - 1) * (width - 2) + x - 1;
            case WALL -> {
                int perimeter = 2 * width + 2 * depth - 4;
                int before = z == 0 ? x : z == depth - 1
                        ? width + 2 * (depth - 2) + x
                        : width + 2 * (z - 1) + (x == 0 ? 0 : 1);
                int priorEntrances = Math.min(y - 1, 2);
                if (y <= 2 && horizontal > width / 2) priorEntrances++;
                yield (y - 1) * perimeter + before - priorEntrances;
            }
        };
    }

    public BlockPoint positionAt(int index) {
        if (index < 0 || index >= cellCount()) {
            throw new IndexOutOfBoundsException(index);
        }
        int slice = index / width;
        var origin = bounds.min();
        return new BlockPoint(origin.x() + index % width, origin.y() + slice / depth,
                origin.z() + slice % depth);
    }
}
