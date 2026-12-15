package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.types.Option;
import io.github.f000nkkk.livingrealms.foundation.types.Result;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;
import static java.util.Objects.requireNonNull;

/** Read-only admission for a small straight oak in an authorized grove. No native mutation rights. */
public final class StarterWoodSearch {
    public static final int MAX_ROOTS = 16;
    public static final int MIN_TRUNK = 4;
    public static final int MAX_TRUNK = 5;
    public static final int DROP_SCAN_LIMIT = 32;
    // Soil + trunk/potential cap + four columns alongside the trunk/stand.
    public static final int MAX_TERRAIN_READS = MAX_ROOTS * (1 + MAX_TRUNK + 1 + 4 * (MAX_TRUNK + 2));
    private static final int DIRECTIONS = 4;

    public enum Cell { AIR, ROOT_SOIL, SOLID, OAK_TRUNK, NATURAL_OAK_LEAVES, BLOCKED, UNAVAILABLE }
    public enum Access { REACHABLE, BLOCKED, UNAVAILABLE }
    public enum Failure { BAD_ROOTS, STOCK_UNKNOWN, NO_DEMAND, NO_ROOM, NO_TREE, INCOMPLETE }
    private enum Evidence { READY, BLOCKED, UNAVAILABLE }

    @FunctionalInterface
    public interface Terrain {
        Cell read(BlockPoint point);
    }

    /** Access must verify both reaching the stance and carrying cargo to the assigned stock. */
    @FunctionalInterface
    public interface Route {
        Access read(BlockPoint stance, BlockPoint stock);
    }

    public record Stock(BlockPoint position, int logsOnHand, int freeLogSpace) {
        public Stock {
            requireNonNull(position);
            if (logsOnHand < 0 || freeLogSpace < 0) throw new IllegalArgumentException("Invalid wood stock");
        }
    }

    /** Demand for another complete tree, based only on observed physical stock. */
    public static boolean needsRestock(Stock stock, int targetLogs) {
        requireNonNull(stock);
        if (targetLogs <= 0) throw new IllegalArgumentException("Nonpositive wood target");
        return stock.logsOnHand() < targetLogs && stock.freeLogSpace() >= MIN_TRUNK;
    }

    public record Work(BlockPoint root, int logCount, BlockPoint stance, BlockPoint stock) {}

    private record Inspection(Evidence evidence, int logs, BlockPoint stance) {}

    private StarterWoodSearch() {}

    /** Number of geometrically possible root cells, without enumerating the selection.
     * Each position has room for the soil, trunk, crown and adjacent stance. */
    public static long rootCount(Cuboid grove) {
        var min = requireNonNull(grove).min();
        var max = grove.max();
        long width = (long) max.x() - min.x() - 1;
        long depth = (long) max.z() - min.z() - 1;
        long layers = (long) max.y() - min.y() - MAX_TRUNK;
        if (width <= 0 || depth <= 0 || layers <= 0 || width > Long.MAX_VALUE / depth) return 0;
        long columns = width * depth;
        return columns > Long.MAX_VALUE / layers ? 0 : columns * layers;
    }

    /** Test one live candidate geometrically without building a root list. */
    public static boolean rootCandidate(Cuboid grove, BlockPoint root) {
        return rootCount(grove) > 0 && inside(grove, requireNonNull(root));
    }

    /** First bounded page, for callers that do not retain a survey cursor. */
    public static List<BlockPoint> roots(Cuboid grove) {
        return roots(grove, 0);
    }

    /**
     * Enumerate at most MAX_ROOTS cells per survey, independently of selection size.
     * Scan all horizontal positions and eligible heights; rotate within a page on
     * successive sweeps so a route budget cannot permanently favor its first cell.
     * The sweep counter is transient, not a saved observation of Minecraft terrain.
     */
    public static List<BlockPoint> roots(Cuboid grove, long sweep) {
        long count = rootCount(grove);
        if (count == 0) return List.of();
        long pages = 1 + (count - 1) / MAX_ROOTS;
        long start = Math.floorMod(sweep, pages) * MAX_ROOTS;
        int size = (int) Math.min(MAX_ROOTS, count - start);
        int rotation = Math.floorMod(Math.floorDiv(sweep, pages), size);
        var min = grove.min();
        long width = (long) grove.max().x() - min.x() - 1;
        long depth = (long) grove.max().z() - min.z() - 1;
        var result = new ArrayList<BlockPoint>(size);
        for (int i = 0; i < size; i++) {
            long index = start + (i + rotation) % size;
            long row = index / width;
            result.add(new BlockPoint((int) (min.x() + 1L + index % width),
                    (int) (min.y() + 1L + row / depth), (int) (min.z() + 1L + row % depth)));
        }
        return List.copyOf(result);
    }

    /**
     * Roots are supplied in stable caller priority order. Calls are bounded and
     * only inside an expressly designated grove. Tree evidence is deliberately
     * conservative, not proof that a player never planted or touched the tree.
     */
    public static Result<Work, Failure> find(List<BlockPoint> roots, Cuboid grove, Cuboid territory,
            Option<Stock> observedStock, int targetLogs, Terrain terrain, Route route) {
        requireNonNull(roots);
        requireNonNull(grove);
        requireNonNull(territory);
        requireNonNull(observedStock);
        requireNonNull(terrain);
        requireNonNull(route);
        if (targetLogs <= 0) throw new IllegalArgumentException("Nonpositive wood target");
        if (roots.isEmpty() || roots.size() > MAX_ROOTS) return err(Failure.BAD_ROOTS);
        var stock = observedStock.toOptional().orElse(null);
        if (stock == null || !territory.contains(stock.position())) return err(Failure.STOCK_UNKNOWN);
        if (stock.logsOnHand() >= targetLogs) return err(Failure.NO_DEMAND);
        if (stock.freeLogSpace() < MIN_TRUNK) return err(Failure.NO_ROOM);
        boolean incomplete = false;
        for (var root : roots) {
            requireNonNull(root);
            if (!inside(grove, root) || !inside(territory, root)) continue;
            var inspection = inspect(root, stock, terrain, route);
            if (inspection.evidence() == Evidence.READY) {
                return ok(new Work(root, inspection.logs(), inspection.stance(), stock.position()));
            }
            if (inspection.evidence() == Evidence.UNAVAILABLE) incomplete = true;
        }
        return err(incomplete ? Failure.INCOMPLETE : Failure.NO_TREE);
    }

    /**
     * Identify the exact materialized output of a completed vanilla felling.
     * A truncated or mismatched observation, or duplicate new ID, cannot claim cargo.
     */
    public static List<UUID> freshDropIds(List<UUID> before, List<UUID> after, int felled, int expected) {
        requireNonNull(before);
        requireNonNull(after);
        if (felled != expected || expected < MIN_TRUNK || expected > MAX_TRUNK
                || before.size() >= DROP_SCAN_LIMIT || after.size() >= DROP_SCAN_LIMIT) return List.of();
        var fresh = new ArrayList<UUID>(MAX_TRUNK);
        for (var id : after) {
            requireNonNull(id);
            if (before.contains(id)) continue;
            if (fresh.contains(id) || fresh.size() == expected) return List.of();
            fresh.add(id);
        }
        return fresh.size() == expected ? List.copyOf(fresh) : List.of();
    }

    /** Bounded standing positions within reach of the actual drop, not just its block cell. */
    public static List<BlockPoint> pickupStances(BlockPoint here, double x, double y, double z, double reachSquared) {
        requireNonNull(here);
        int px = (int) Math.floor(x), py = (int) Math.floor(y), pz = (int) Math.floor(z);
        var candidates = new ArrayList<BlockPoint>(28);
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    var stand = new BlockPoint(px + dx, py + dy, pz + dz);
                    if (pickupDistance(stand, x, y, z) <= reachSquared) candidates.add(stand);
                }
            }
        }
        candidates.sort(java.util.Comparator.comparingDouble(stand -> pickupDistance(stand, x, y, z)));
        if (pickupDistance(here, x, y, z) <= reachSquared) {
            candidates.remove(here);
            candidates.addFirst(here);
        }
        return List.copyOf(candidates);
    }

    private static double pickupDistance(BlockPoint stand, double x, double y, double z) {
        double dx = stand.x() + .5 - x, dy = stand.y() - y, dz = stand.z() + .5 - z;
        return dx * dx + dy * dy + dz * dz;
    }

    /** Stock must be adjacent; a point above the barrel is not an unloading stance. */
    public static boolean stockAdjacent(BlockPoint stance, BlockPoint stock) {
        requireNonNull(stance);
        requireNonNull(stock);
        return Math.abs((long) stance.y() - stock.y()) <= 1
                && Math.abs((long) stance.x() - stock.x()) + Math.abs((long) stance.z() - stock.z()) == 1;
    }

    /** Recheck a previously approved job without retargeting its tree, stance or stock. */
    public static boolean matches(Work expected, Cuboid grove, Cuboid territory, Option<Stock> observedStock,
            int targetLogs, Terrain terrain, Route route) {
        requireNonNull(expected);
        requireNonNull(route);
        return find(List.of(expected.root()), grove, territory, observedStock, targetLogs, terrain,
                (stance, stock) -> stance.equals(expected.stance()) && stock.equals(expected.stock())
                        ? route.read(stance, stock) : Access.BLOCKED).ok().isSomeAnd(expected::equals);
    }

    private static boolean inside(Cuboid bounds, BlockPoint root) {
        return root.x() > bounds.min().x() && root.x() < bounds.max().x()
                && root.z() > bounds.min().z() && root.z() < bounds.max().z()
                && root.y() > bounds.min().y() && (long) root.y() + MAX_TRUNK <= bounds.max().y();
    }

    private static Inspection inspect(BlockPoint root, Stock stock, Terrain terrain, Route route) {
        var soil = read(terrain, above(root, -1), Cell.ROOT_SOIL);
        if (soil != Evidence.READY) return failed(soil);
        int height = 0;
        for (; height < MAX_TRUNK; height++) {
            var trunk = requireNonNull(terrain.read(above(root, height)));
            if (trunk == Cell.UNAVAILABLE) return failed(Evidence.UNAVAILABLE);
            if (trunk != Cell.OAK_TRUNK) break;
        }
        if (height < MIN_TRUNK || height > stock.freeLogSpace()) return failed(Evidence.BLOCKED);
        var crown = read(terrain, above(root, height), Cell.NATURAL_OAK_LEAVES);
        if (crown != Evidence.READY) return failed(crown);

        // A straight trunk cannot be part of a wall, branch or larger trunk.
        // Also require canopy on two sides, not just a single leaf over a post.
        int foliage = 0;
        int obstructedStances = 0;
        for (int direction = 0; direction < DIRECTIONS; direction++) {
            var neighbor = side(root, direction);
            for (int level = 0; level < height; level++) {
                var cell = requireNonNull(terrain.read(above(neighbor, level)));
                if (cell == Cell.UNAVAILABLE) return failed(Evidence.UNAVAILABLE);
                if (cell == Cell.NATURAL_OAK_LEAVES) {
                    if (level <= 1) obstructedStances |= 1 << direction;
                } else if (cell != Cell.AIR) return failed(Evidence.BLOCKED);
            }
            var cap = requireNonNull(terrain.read(above(neighbor, height)));
            if (cap == Cell.UNAVAILABLE) return failed(Evidence.UNAVAILABLE);
            if (cap == Cell.NATURAL_OAK_LEAVES) foliage++;
        }
        if (foliage < 2) return failed(Evidence.BLOCKED);

        boolean incomplete = false;
        for (int direction = 0; direction < DIRECTIONS; direction++) {
            if ((obstructedStances & (1 << direction)) != 0) continue;
            var stand = side(root, direction);
            var support = requireNonNull(terrain.read(above(stand, -1)));
            if (support == Cell.UNAVAILABLE) {
                incomplete = true;
                continue;
            }
            if (support != Cell.SOLID && support != Cell.ROOT_SOIL) continue;
            switch (requireNonNull(route.read(stand, stock.position()))) {
                case REACHABLE -> { return new Inspection(Evidence.READY, height, stand); }
                case UNAVAILABLE -> incomplete = true;
                case BLOCKED -> { }
            }
        }
        return failed(incomplete ? Evidence.UNAVAILABLE : Evidence.BLOCKED);
    }

    private static Evidence read(Terrain terrain, BlockPoint at, Cell expected) {
        var cell = requireNonNull(terrain.read(at));
        if (cell == Cell.UNAVAILABLE) return Evidence.UNAVAILABLE;
        return cell == expected ? Evidence.READY : Evidence.BLOCKED;
    }

    private static Inspection failed(Evidence evidence) {
        return new Inspection(evidence, 0, null);
    }

    private static BlockPoint above(BlockPoint at, int dy) {
        return new BlockPoint(at.x(), at.y() + dy, at.z());
    }

    private static BlockPoint side(BlockPoint at, int direction) {
        return switch (direction) {
            case 0 -> new BlockPoint(at.x() + 1, at.y(), at.z());
            case 1 -> new BlockPoint(at.x() - 1, at.y(), at.z());
            case 2 -> new BlockPoint(at.x(), at.y(), at.z() + 1);
            default -> new BlockPoint(at.x(), at.y(), at.z() - 1);
        };
    }
}
