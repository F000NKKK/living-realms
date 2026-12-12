package io.github.f000nkkk.livingrealms.platform.minecraft.client.entity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.core.Direction;

/** A single connected volume. The baked mesh emits only exposed, coalesced voxel faces. */
final class LongVoxelHair {
    record Cell(int x, int y, int z) {
        Cell adjacent(Direction face) {
            return new Cell(x + face.getStepX(), y + face.getStepY(), z + face.getStepZ());
        }
    }

    private record Plane(Direction direction, int cut, int tone) {}
    private record Tile(int u, int v) {}
    record Patch(Direction face, int x, int y, int z, int w, int h, int d, int tone) {
        int area() {
            return switch (face.getAxis()) {
                case X -> d * h;
                case Y -> w * d;
                case Z -> w * h;
            };
        }
    }

    private static final Comparator<Tile> TILE_ORDER = Comparator.comparingInt(Tile::v)
            .thenComparingInt(Tile::u);
    private static final Comparator<Plane> PLANE_ORDER = Comparator.comparingInt((Plane p) -> p.direction.ordinal())
            .thenComparingInt(Plane::cut).thenComparingInt(Plane::tone);

    private LongVoxelHair() {}

    static Set<Cell> shape() {
        Set<Cell> cells = new HashSet<>();
        // Crown and smaller asymmetric crest; never a cube wrapped in flat quads.
        for (int x = -4; x <= 3; x++) for (int z = -4; z <= 3; z++) {
            if ((x == -4 || x == 3) && (z == -4 || z == 3)) continue;
            cells.add(new Cell(x, -9, z));
            if (x >= -2 && x <= 2 && z >= -2 && z <= 1
                    && (x >= 0 || z >= 0)) cells.add(new Cell(x, -10, z));
        }
        // Crown-to-temple links outside the head's 8×8 scalp.
        for (int y = -8; y <= 0; y++) {
            for (int z = -3; z <= 4; z++) {
                if (y <= -7 || (z >= -1 && y <= -3) || (z >= 2 && y <= 0)) {
                    cells.add(new Cell(-5, y, z));
                    cells.add(new Cell(4, y, z));
                }
            }
            for (int x = -4; x <= 3; x++) {
                if (y <= -2 || (x != -1 && x != 0)) cells.add(new Cell(x, y, 4));
            }
        }
        // A continuous swept fringe with a stepped off-centre part.
        for (int x = -4; x <= 3; x++) {
            int tip = x == -1 ? -8 : (x >= 1 ? -6 : -7);
            cells.add(new Cell(x, -9, -5));
            for (int y = -8; y <= tip; y++) cells.add(new Cell(x, y, -5));
            if (x >= 0) cells.add(new Cell(x, -9, -6));
            if (x >= 1 && x <= 2) cells.add(new Cell(x, -8, -6));
        }
        for (int z = -3; z <= 2; z++) {
            cells.add(new Cell(-5, -9, z));
            cells.add(new Cell(4, -9, z));
        }
        for (int x = -3; x <= 2; x++) cells.add(new Cell(x, -9, 4));
        // Tie the fringe across the temple corners; keep the eye row clear in front.
        for (int x : new int[]{-5, 4}) {
            for (int y = -8; y <= -6; y++) cells.add(new Cell(x, y, -4));
            for (int y = -7; y <= -5; y++) {
                cells.add(new Cell(x, y, -3));
                cells.add(new Cell(x, y, -2));
            }
        }
        // The rear is two voxels deep at the join and separates into tapered locks.
        for (int x = -4; x <= 3; x++) for (int y = -6; y <= 6; y++) {
            if (y <= 1 || (x <= -2 && y <= 4) || (x >= 1 && y <= 6)) {
                if (y < 0 || (x != 0 && x != -1)) cells.add(new Cell(x, y, 5));
                if (y >= 0 && (x <= -2 || x >= 1)) cells.add(new Cell(x, y, 4));
            }
        }
        // Keep only shallow ridges close to the back, without wide side projections.
        for (int y = -4; y <= -1; y++) cells.add(new Cell(-3, y, 6));
        for (int y = -3; y <= 0; y++) cells.add(new Cell(2, y, 6));
        closeHairline(cells);
        coverRearScalp(cells, -1, -1);
        return Set.copyOf(cells);
    }

    /** Join the forehead and side volumes with real voxels, outside the head.
     * Keep the crown height, silhouette details and eye row unchanged. */
    static void closeHairline(Set<Cell> cells) {
        for (int x = -4; x <= 3; x++) cells.add(new Cell(x, -7, -5));
        for (int side : new int[]{-1, 1}) {
            int sideX = side < 0 ? -5 : 4;
            int edgeX = side < 0 ? -4 : 3;
            for (int y = -9; y <= -7; y++) cells.add(new Cell(sideX, y, -4));
            for (int y = -8; y <= -7; y++) cells.add(new Cell(sideX, y, -5));
            cells.add(new Cell(edgeX, -6, -5));
            for (int y = -8; y <= -6; y++) cells.add(new Cell(edgeX, y, 4));
        }
    }

    /** A single voxel of scalp coverage; taper the short cuts at the sides.
     * This is fixed head geometry, not part of either moving long lock. */
    static void coverRearScalp(Set<Cell> cells, int edgeNape, int centerNape) {
        for (int x = -4; x <= 3; x++) {
            int nape = x == -4 || x == 3 ? edgeNape : centerNape;
            for (int y = -9; y <= nape; y++) cells.add(new Cell(x, y, 4));
        }
        // The narrow rear return closes the side-to-back seam at an oblique angle.
        // Leave the temples, crown height, front and centre nape unchanged.
        for (int side : new int[]{-5, 4}) {
            for (int y = -9; y <= edgeNape; y++) {
                cells.add(new Cell(side, y, 3));
                cells.add(new Cell(side, y, 4));
            }
        }
    }

    static boolean insideHead(Cell c) {
        return c.x >= -4 && c.x <= 3 && c.z >= -4 && c.z <= 3 && c.y >= -8 && c.y <= -1;
    }

    static List<Patch> patches(Set<Cell> cells) {
        Map<Plane, Set<Tile>> planes = new HashMap<>();
        for (Cell c : cells) for (Direction face : Direction.values()) {
            Cell next = c.adjacent(face);
            if (cells.contains(next) || insideHead(next)) continue;
            int tone = c.y <= -9 ? 1 : (c.z >= 5 ? (c.x <= -2 ? 2 : 3) : 0);
            Direction.Axis a = face.getAxis();
            int cut = a == Direction.Axis.X ? c.x : a == Direction.Axis.Y ? c.y : c.z;
            Tile tile = new Tile(a == Direction.Axis.X ? c.z : c.x, a == Direction.Axis.Y ? c.z : c.y);
            planes.computeIfAbsent(new Plane(face, cut, tone), ignored -> new HashSet<>()).add(tile);
        }
        List<Patch> out = new ArrayList<>();
        for (Plane p : planes.keySet().stream().sorted(PLANE_ORDER).toList()) {
            Set<Tile> tiles = planes.get(p);
            while (!tiles.isEmpty()) {
                Tile a = tiles.stream().min(TILE_ORDER).orElseThrow();
                int width = 1, height = 1;
                // Keep the entire cuboid UV rectangle inside its 32×24 tone tile.
                while (width < 10 && fits(p, width + 1, height)
                        && tiles.contains(new Tile(a.u + width, a.v))) width++;
                while (height < 13 && fits(p, width, height + 1)
                        && completeRow(tiles, a, width, height)) height++;
                for (int v = 0; v < height; v++) for (int u = 0; u < width; u++) {
                    tiles.remove(new Tile(a.u + u, a.v + v));
                }
                out.add(switch (p.direction.getAxis()) {
                    case X -> new Patch(p.direction, p.cut, a.v, a.u, 1, height, width, p.tone);
                    case Y -> new Patch(p.direction, a.u, p.cut, a.v, width, 1, height, p.tone);
                    case Z -> new Patch(p.direction, a.u, a.v, p.cut, width, height, 1, p.tone);
                });
            }
        }
        return List.copyOf(out);
    }

    private static boolean fits(Plane plane, int width, int height) {
        return switch (plane.direction.getAxis()) {
            case X -> 2 * (1 + width) <= 32 && height + width <= 24;
            case Y -> 2 * (width + height) <= 32 && 1 + height <= 24;
            case Z -> 2 * (width + 1) <= 32 && height + 1 <= 24;
        };
    }

    private static boolean completeRow(Set<Tile> tiles, Tile a, int width, int height) {
        for (int u = 0; u < width; u++) if (!tiles.contains(new Tile(a.u + u, a.v + height))) return false;
        return true;
    }

    static int section(Cell c) {
        if (c.y < 1 || c.z < 4 || (c.x >= -1 && c.x <= 0)) return 0;
        return c.x < 0 ? -1 : 1;
    }

    static CubeListBuilder bake() {
        return bakeShape(shape(), 0, 0, 0);
    }

    static CubeListBuilder bakeSection(int section, int pivotX, int pivotY, int pivotZ) {
        Set<Cell> cells = new HashSet<>();
        for (Cell c : shape()) if (section(c) == section) cells.add(c);
        return bakeShape(cells, pivotX, pivotY, pivotZ);
    }

    static CubeListBuilder bakeShape(Set<Cell> cells, int pivotX, int pivotY, int pivotZ) {
        CubeListBuilder builder = CubeListBuilder.create();
        for (Patch p : patches(cells)) {
            builder.texOffs((p.tone % 2) * 32, 16 + (p.tone / 2) * 24)
                    .addBox(p.x - pivotX, p.y - pivotY, p.z - pivotZ, p.w, p.h, p.d, Set.of(p.face));
        }
        return builder;
    }
}
