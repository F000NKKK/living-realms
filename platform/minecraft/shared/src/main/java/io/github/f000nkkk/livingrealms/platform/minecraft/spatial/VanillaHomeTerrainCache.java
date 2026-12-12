package io.github.f000nkkk.livingrealms.platform.minecraft.spatial;

import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch;
import io.github.f000nkkk.livingrealms.core.settlement.CitizenPathSearch.Edge;
import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;

/** One-tick physical walking observations. Planned obstacles are applied above this cache. */
final class VanillaHomeTerrainCache implements CitizenPathSearch.Reader {
    // Every working stance is inside the refuge's first search window. Its retreat
    // window can extend another radius from there, but not a single cell farther.
    private static final int RADIUS = CitizenPathSearch.CONSTRUCTION_RADIUS * 2;
    private static final int SIDE = 2 * RADIUS + 1;
    private static final int DIRECTIONS = 4;
    static final int SCRATCH_BYTES = SIDE * SIDE * DIRECTIONS;
    static final int MAX_LIVE_PROBES = 1536;

    private final BlockPoint refuge;
    private final CitizenPathSearch.Reader terrain;
    private final byte[] edges = new byte[SCRATCH_BYTES];
    private int remaining;

    VanillaHomeTerrainCache(BlockPoint refuge, CitizenPathSearch.Reader terrain) {
        this(refuge, terrain, MAX_LIVE_PROBES);
    }

    VanillaHomeTerrainCache(BlockPoint refuge, CitizenPathSearch.Reader terrain, int probeLimit) {
        this.refuge = refuge;
        this.terrain = terrain;
        remaining = probeLimit;
    }

    @Override
    public Edge read(BlockPoint from, BlockPoint to) {
        if (from.y() != refuge.y() || to.y() != refuge.y()) return Edge.BLOCKED;
        long dx = (long) to.x() - from.x();
        long dz = (long) to.z() - from.z();
        if (Math.abs(dx) + Math.abs(dz) != 1) return Edge.BLOCKED;
        long x = (long) from.x() - refuge.x() + RADIUS;
        long z = (long) from.z() - refuge.z() + RADIUS;
        if (x < 0 || x >= SIDE || z < 0 || z >= SIDE || x + dx < 0 || x + dx >= SIDE
                || z + dz < 0 || z + dz >= SIDE) return Edge.UNAVAILABLE;
        int direction = dx == 1 ? 0 : dx == -1 ? 1 : dz == 1 ? 2 : 3;
        int key = ((int) x + SIDE * (int) z) * DIRECTIONS + direction;
        return switch (edges[key]) {
            case 1 -> Edge.PASSABLE;
            case 2 -> Edge.BLOCKED;
            case 3 -> Edge.UNAVAILABLE;
            default -> observe(key, from, to);
        };
    }

    private Edge observe(int key, BlockPoint from, BlockPoint to) {
        if (remaining <= 0) return Edge.UNAVAILABLE;
        remaining--;
        var edge = terrain.read(from, to);
        edges[key] = switch (edge) {
            case PASSABLE -> 1;
            case BLOCKED -> 2;
            case UNAVAILABLE -> 3;
        };
        return edge;
    }
}
