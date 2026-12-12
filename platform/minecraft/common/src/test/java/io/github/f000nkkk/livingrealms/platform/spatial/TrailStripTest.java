package io.github.f000nkkk.livingrealms.platform.spatial;

import org.junit.jupiter.api.Test;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;

import static org.junit.jupiter.api.Assertions.*;

final class TrailStripTest {
    private static BlockPoint p(int x, int y, int z) {
        return new BlockPoint(x, y, z);
    }

    private static Cuboid area(int x, int y, int z, int X, int Y, int Z) {
        return new Cuboid(p(x, y, z), p(X, Y, Z));
    }

    @Test
    void createsExactlyTwoParallelLanesInStableOrder() {
        var selection = area(3, 60, 4, 8, 60, 4);
        var lanes = TrailStrip.lanes(selection, area(0, 0, 0, 12, 100, 12));
        assertEquals(2, lanes.size());
        for (int i = 0; i < TrailStrip.MAX_TILES; i++) {
            assertEquals(new TrailStrip.Work(p(i + 3, 60, 4), p(i + 3, 61, 3)), lanes.getFirst().get(i));
            assertEquals(new TrailStrip.Work(p(i + 3, 60, 4), p(i + 3, 61, 5)), lanes.getLast().get(i));
        }
    }

    @Test
    void atTerritoryEdgeOnlyTheInwardSideSurvivesAndCoordinatesDoNotWrap() {
        int max = Integer.MAX_VALUE;
        var territory = area(max - 4, 60, 0, max, 62, 3);
        var selected = area(max, 60, 0, max, 60, 2);
        var lanes = TrailStrip.lanes(selected, territory);
        assertEquals(1, lanes.size());
        assertEquals(new TrailStrip.Work(p(max, 60, 2), p(max - 1, 61, 2)), lanes.getFirst().getLast());
        assertTrue(TrailStrip.lanes(selected, area(max - 4, 60, 0, max, 61, 3)).isEmpty());
        assertTrue(TrailStrip.lanes(selected, area(max - 4, 60, 0, max - 1, 62, 3)).isEmpty());
    }

    @Test
    void clipsBothAxesAndDoesNotTruncateASelectionOutsideTheTerritory() {
        var territory = area(0, 0, 0, 8, 10, 8);
        var xLine = area(2, 4, 8, 4, 4, 8);
        var zLine = area(0, 4, 2, 0, 4, 4);
        assertEquals(1, TrailStrip.lanes(xLine, territory).size());
        assertEquals(p(2, 5, 7), TrailStrip.lanes(xLine, territory).getFirst().getFirst().stance());
        assertEquals(1, TrailStrip.lanes(zLine, territory).size());
        assertEquals(p(1, 5, 2), TrailStrip.lanes(zLine, territory).getFirst().getFirst().stance());
        var lowXLine = area(0, 4, 0, 3, 4, 0);
        assertEquals(p(0, 5, 1), TrailStrip.lanes(lowXLine, territory).getFirst().getFirst().stance());
        assertTrue(TrailStrip.lanes(area(7, 4, 1, 9, 4, 1), territory).isEmpty());
    }

    @Test
    void refusesSingletonsDiagonalsExcessLengthAndMixedHeights() {
        for (var selection : new Cuboid[]{area(0, 4, 0, 0, 4, 0), area(0, 4, 0, 1, 4, 1),
                area(0, 4, 0, 0, 4, 6), area(0, 4, 0, 0, 5, 1)}) {
            assertFalse(TrailStrip.validSelection(selection));
            assertTrue(TrailStrip.lanes(selection, area(0, 0, 0, 10, 10, 10)).isEmpty());
        }
    }
}
