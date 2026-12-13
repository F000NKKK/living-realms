package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.List;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

import static java.util.Objects.requireNonNull;

/** Read-only housing advice: no reservations, placement permission or persistent state. */
public final class ShelterExpansion {
    private ShelterExpansion() {}

    public enum Need { UNKNOWN, ENOUGH, SHORTAGE }

    public record Demand(long residents, long expectedBirths, long beds, boolean verified) {
        public Demand {
            if (residents < 0 || expectedBirths < 0 || beds < 0) throw new IllegalArgumentException("Negative housing count");
            Math.addExact(residents, expectedBirths);
        }

        public long requiredBeds() { return residents + expectedBirths; }

        public long shortage() { return verified ? Math.max(0, requiredBeds() - beds) : 0; }

        public Need need() {
            if (!verified) return Need.UNKNOWN;
            return shortage() == 0 ? Need.ENOUGH : Need.SHORTAGE;
        }
    }

    /** Nearby non-overlapping-with-founder footprints, at current level or one below.
     * Each candidate is independently checked for support, clearance and entrance by ShelterSiteSearch. */
    public static List<BlockPoint> origins(BlockPoint near, Cuboid territory, int side, int wallHeight) {
        requireNonNull(near);
        requireNonNull(territory);
        if (!territory.contains(near) || side < ShelterPlan.MIN_SIDE || side > ShelterPlan.MAX_SIDE
                || wallHeight < ShelterPlan.MIN_WALL_HEIGHT || wallHeight > ShelterPlan.MAX_WALL_HEIGHT) return List.of();
        int half = side / 2;
        int radius = half + 3;
        int[][] directions = {{0, 1}, {1, 0}, {-1, 0}, {0, -1}, {1, 1}, {-1, 1}, {1, -1}, {-1, -1}};
        var result = new ArrayList<BlockPoint>(ShelterSiteSearch.MAX_CANDIDATES);
        for (int dy : new int[]{0, -1}) {
            for (var direction : directions) {
                long x = (long) near.x() + direction[0] * radius - half;
                long y = (long) near.y() + dy;
                long z = (long) near.z() + direction[1] * radius - half;
                if (x < territory.min().x() || x + side - 1 > territory.max().x()
                        || y <= territory.min().y() || y + wallHeight + 1 > territory.max().y()
                        || z <= territory.min().z() || z + side - 1 > territory.max().z()) continue;
                result.add(new BlockPoint((int) x, (int) y, (int) z));
            }
        }
        return List.copyOf(result);
    }
}
