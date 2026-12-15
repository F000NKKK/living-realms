package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.HashSet;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ShelterExpansionTest {
    @Test
    void housingDemandIncludesExpectedBirthsAndDoesNotInventMissingBeds() {
        var unknown = new ShelterExpansion.Demand(4, 2, 0, false);
        assertEquals(6, unknown.requiredBeds());
        assertEquals(ShelterExpansion.Need.UNKNOWN, unknown.need());
        assertEquals(0, unknown.shortage());
        var shortfall = new ShelterExpansion.Demand(4, 2, 3, true);
        assertEquals(ShelterExpansion.Need.SHORTAGE, shortfall.need());
        assertEquals(3, shortfall.shortage());
        assertEquals(ShelterExpansion.Need.ENOUGH, new ShelterExpansion.Demand(4, 2, 6, true).need());
        assertEquals(0, new ShelterExpansion.Demand(4, 2, 7, true).shortage());
        assertThrows(IllegalArgumentException.class, () -> new ShelterExpansion.Demand(-1, 0, 0, true));
        assertThrows(IllegalArgumentException.class, () -> new ShelterExpansion.Demand(0, -1, 0, true));
        assertThrows(IllegalArgumentException.class, () -> new ShelterExpansion.Demand(0, 0, -1, true));
        assertThrows(ArithmeticException.class, () -> new ShelterExpansion.Demand(Long.MAX_VALUE, 1, 0, true));
    }

    @Test
    void nearbyOriginsAreDeterministicBoundedAndDoNotCoverFounder() {
        var near = new BlockPoint(0, 64, 0);
        var plot = new Cuboid(new BlockPoint(-32, 50, -32), new BlockPoint(32, 90, 32));
        var origins = ShelterExpansion.origins(near, plot, 5, 3);
        assertEquals(ShelterSiteSearch.MAX_CANDIDATES, origins.size());
        assertEquals(origins.size(), new HashSet<>(origins).size());
        assertEquals(origins, ShelterExpansion.origins(near, plot, 5, 3));
        assertEquals(new BlockPoint(-2, 64, 3), origins.getFirst());
        for (var origin : origins) {
            var plan = ShelterPlan.create(origin, 5, 5, 3, plot).ok().toOptional().orElseThrow();
            assertFalse(plan.bounds().contains(near));
            assertTrue(plot.contains(new BlockPoint(origin.x(), origin.y() - 1, origin.z())));
            assertTrue(plot.contains(new BlockPoint(origin.x() + 2, origin.y(), origin.z() - 1)));
        }
        assertThrows(UnsupportedOperationException.class, origins::clear);
        var site = ShelterSiteSearch.find(origins, 5, 5, 3, plot, point ->
                point.y() == 63 ? ShelterSiteSearch.Observation.SUPPORT : ShelterSiteSearch.Observation.CLEAR);
        assertEquals(origins.getFirst(), site.ok().toOptional().orElseThrow().bounds().min());
        assertTrue(ShelterSiteSearch.find(origins, 5, 5, 3, plot, point ->
                ShelterSiteSearch.Observation.UNAVAILABLE).isErr());
    }

    @Test
    void candidateSearchRejectsInvalidSizesAndClipsAtIntegerWorldEdges() {
        var near = new BlockPoint(Integer.MAX_VALUE, 64, Integer.MIN_VALUE);
        var plot = new Cuboid(new BlockPoint(Integer.MAX_VALUE - 20, 50, Integer.MIN_VALUE),
                new BlockPoint(Integer.MAX_VALUE, 90, Integer.MIN_VALUE + 20));
        var origins = ShelterExpansion.origins(near, plot, 5, 3);
        assertFalse(origins.isEmpty());
        for (var origin : origins) {
            assertTrue(ShelterPlan.create(origin, 5, 5, 3, plot).isOk());
            assertTrue(origin.z() > plot.min().z());
        }
        assertTrue(ShelterExpansion.origins(near, plot, 4, 3).isEmpty());
        assertTrue(ShelterExpansion.origins(near, plot, 12, 3).isEmpty());
        assertTrue(ShelterExpansion.origins(near, plot, 5, 2).isEmpty());
        assertTrue(ShelterExpansion.origins(near, plot, 5, 6).isEmpty());
        assertTrue(ShelterExpansion.origins(new BlockPoint(0, 0, 0), plot, 5, 3).isEmpty());
    }

    @Test
    void clipsEveryFootprintEdgeAndBothVerticalLevels() {
        var plot = new Cuboid(new BlockPoint(-8, 63, -8), new BlockPoint(8, 68, 8));
        for (int x : new int[]{-8, 0, 8}) {
            for (int z : new int[]{-8, 0, 8}) {
                for (int y : new int[]{63, 64, 65, 68}) {
                    var near = new BlockPoint(x, y, z);
                    var actual = ShelterExpansion.origins(near, plot, 5, 3);
                    var expected = new java.util.ArrayList<BlockPoint>();
                    for (int level : new int[]{y, y - 1}) {
                        for (int[] direction : new int[][]{{0,1},{1,0},{-1,0},{0,-1},
                                {1,1},{-1,1},{1,-1},{-1,-1}}) {
                            var origin = new BlockPoint(x + direction[0] * 5 - 2, level,
                                    z + direction[1] * 5 - 2);
                            if (plot.contains(new BlockPoint(origin.x(), level - 1, origin.z()))
                                    && plot.contains(new BlockPoint(origin.x() + 4, level + 4, origin.z() + 4))
                                    && plot.contains(new BlockPoint(origin.x(), level, origin.z() - 1))) {
                                expected.add(origin);
                            }
                        }
                    }
                    assertEquals(expected, actual, near.toString());
                }
            }
        }
    }
}
