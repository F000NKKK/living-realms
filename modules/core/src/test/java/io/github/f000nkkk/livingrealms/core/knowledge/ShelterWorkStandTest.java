package io.github.f000nkkk.livingrealms.core.knowledge;

import java.util.ArrayList;
import java.util.HashSet;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ShelterWorkStandTest {
    private static final BlockPoint TARGET = new BlockPoint(10, 64, 10);
    private static final Cuboid FOOTPRINT = new Cuboid(TARGET, new BlockPoint(14, 68, 14));
    private static final Cuboid TERRITORY = new Cuboid(new BlockPoint(0, 60, 0), new BlockPoint(20, 72, 20));

    @Test
    void picksNearestDeterministicOutsideStandAndFallsThroughOccupiedCandidate() {
        var worker = new BlockPoint(7, 64, 8);
        var read = new ArrayList<BlockPoint>();
        var closest = new BlockPoint(7, 64, 10);
        var next = new BlockPoint(8, 64, 9);
        assertEquals(closest, ShelterWorkStand.find(TARGET, worker, FOOTPRINT, TERRITORY,
                point -> { read.add(point); return true; }).toOptional().orElseThrow());
        assertEquals(next, ShelterWorkStand.find(TARGET, worker, FOOTPRINT, TERRITORY,
                point -> !point.equals(closest)).toOptional().orElseThrow());
        assertEquals(next, ShelterWorkStand.find(TARGET, next, FOOTPRINT, TERRITORY,
                point -> true).toOptional().orElseThrow());
        assertEquals(read.size(), new HashSet<>(read).size());
        assertTrue(read.size() <= 25);
        assertTrue(read.stream().allMatch(p -> !FOOTPRINT.contains(p)));
    }

    @Test
    void rejectsGoalsOutsideTheWorkersRouteWindowBeforeReadingTerrain() {
        var edge = new BlockPoint(7, 64, 10);
        assertEquals(edge, ShelterWorkStand.find(TARGET, new BlockPoint(3, 64, 10), FOOTPRINT, TERRITORY,
                point -> { assertEquals(edge, point); return true; }).toOptional().orElseThrow());
        assertTrue(ShelterWorkStand.find(TARGET, new BlockPoint(2, 64, 10), FOOTPRINT, TERRITORY,
                point -> fail("outside the routing window must not read terrain")).isNone());
        assertTrue(ShelterWorkStand.find(TARGET, new BlockPoint(10, 64, 2), FOOTPRINT, TERRITORY,
                point -> fail("outside the routing window on Z must not read terrain")).isNone());
    }

    @Test
    void rejectsHeadInsideFootprintAndReducesReachByVerticalDistance() {
        var worker = new BlockPoint(10, 63, 10);
        var read = new ArrayList<BlockPoint>();
        assertTrue(ShelterWorkStand.find(TARGET, worker, FOOTPRINT, TERRITORY, point -> {
            read.add(point); return false;
        }).isNone());
        assertFalse(read.isEmpty());
        for (var point : read) {
            assertFalse(FOOTPRINT.contains(new BlockPoint(point.x(), point.y() + 1, point.z())));
            assertTrue(Math.abs(point.x() - 10) + Math.abs(point.z() - 10) <= 2);
        }
    }

    @Test
    void rejectsOutOfBoundsAndHandlesExtremeCoordinatesWithoutWrapping() {
        assertTrue(ShelterWorkStand.find(TARGET, new BlockPoint(5, 60, 5), FOOTPRINT, TERRITORY,
                p -> fail("vertical bound must reject before querying")).isNone());
        var corner = new BlockPoint(Integer.MAX_VALUE, 64, Integer.MAX_VALUE);
        var area = new Cuboid(new BlockPoint(Integer.MAX_VALUE - 10, 60, Integer.MAX_VALUE - 10),
                new BlockPoint(Integer.MAX_VALUE, 70, Integer.MAX_VALUE));
        var footprint = new Cuboid(new BlockPoint(Integer.MAX_VALUE - 4, 64, Integer.MAX_VALUE - 4),
                new BlockPoint(Integer.MAX_VALUE, 68, Integer.MAX_VALUE));
        assertTrue(ShelterWorkStand.find(corner, new BlockPoint(Integer.MAX_VALUE - 5, 64, Integer.MAX_VALUE - 5),
                footprint, area, p -> fail("no point outside the plan can be reached from this corner")).isNone());
    }
}
