package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

/** Bounded first public works order: work from a parallel lane, never from soil about to be lowered. */
public final class TrailStrip {
    public static final int MAX_TILES = 6;
    public record Work(BlockPoint soil, BlockPoint stance) {}

    private TrailStrip() {}

    public static boolean validSelection(Cuboid selection) {
        var min = selection.min();
        var max = selection.max();
        long dx = (long) max.x() - min.x();
        long dz = (long) max.z() - min.z();
        return min.y() == max.y() && (dx == 0) != (dz == 0) && dx + dz < MAX_TILES;
    }

    /** At most two candidate lanes, neither of which modifies a route cell. */
    public static List<List<Work>> lanes(Cuboid selection, Cuboid territory) {
        if (!validSelection(selection) || !territory.contains(selection.min())
                || !territory.contains(selection.max()) || (long) selection.max().y() + 2 > territory.max().y()) {
            return List.of();
        }
        var min = selection.min();
        var max = selection.max();
        boolean alongX = min.z() == max.z();
        var result = new ArrayList<List<Work>>(2);
        for (int side : new int[]{-1, 1}) {
            long parallel = alongX ? (long) min.z() + side : (long) min.x() + side;
            if (alongX ? parallel < territory.min().z() || parallel > territory.max().z()
                    : parallel < territory.min().x() || parallel > territory.max().x()) continue;
            var lane = new ArrayList<Work>(MAX_TILES);
            int length = (alongX ? max.x() - min.x() : max.z() - min.z()) + 1;
            for (int i = 0; i < length; i++) {
                int x = min.x() + (alongX ? i : 0);
                int z = min.z() + (alongX ? 0 : i);
                lane.add(new Work(new BlockPoint(x, min.y(), z),
                        new BlockPoint(alongX ? x : (int) parallel, min.y() + 1, alongX ? (int) parallel : z)));
            }
            result.add(List.copyOf(lane));
        }
        return List.copyOf(result);
    }
}
