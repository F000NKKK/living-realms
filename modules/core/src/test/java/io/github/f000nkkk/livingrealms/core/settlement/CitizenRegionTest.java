package io.github.f000nkkk.livingrealms.core.settlement;

import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.memory.MemoryBudget;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenRegionTest {
    private static final NamespacedId WORLD = new NamespacedId("minecraft", "overworld");
    private static final NamespacedId NETHER = new NamespacedId("minecraft", "the_nether");

    @Test
    void floorDivisionHandlesBoundariesAndFullCoordinateRange() {
        int[] points = {Integer.MIN_VALUE, -257, -256, -255, -1, 0, 1, 255, 256, 257, Integer.MAX_VALUE};
        int[] cells = {-8388608, -2, -1, -1, -1, 0, 0, 0, 1, 1, 8388607};
        for (int i = 0; i < points.length; i++) {
            var key = CitizenRegion.at(WORLD, new BlockPoint(points[i], 64, points[i]), 256);
            assertEquals(new CitizenRegion(WORLD, 256, cells[i], cells[i]), key);
            assertEquals(key, CitizenRegion.at(WORLD, new BlockPoint(points[i], -64, points[i]), 256));
        }
        assertEquals(new CitizenRegion(WORLD, 16, -1, 2),
                CitizenRegion.at(WORLD, new BlockPoint(-1, 64, 32), 16));
        assertEquals(new CitizenRegion(WORLD, 1, Integer.MIN_VALUE, Integer.MAX_VALUE),
                CitizenRegion.at(WORLD, new BlockPoint(Integer.MIN_VALUE, 0, Integer.MAX_VALUE), 1));
        assertNotEquals(CitizenRegion.at(WORLD, new BlockPoint(0, 0, 0), 256),
                CitizenRegion.at(NETHER, new BlockPoint(0, 0, 0), 256));
        assertNotEquals(CitizenRegion.at(WORLD, new BlockPoint(0, 0, 0), 256),
                CitizenRegion.at(WORLD, new BlockPoint(0, 0, 0), 128));
        assertThrows(IllegalArgumentException.class, () -> new CitizenRegion(WORLD, 0, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> CitizenRegion.at(WORLD, new BlockPoint(0, 0, 0), -1));
        assertThrows(NullPointerException.class, () -> CitizenRegion.at(null, new BlockPoint(0, 0, 0), 1));
        assertThrows(NullPointerException.class, () -> CitizenRegion.at(WORLD, null, 1));
    }

    @Test
    void resolutionRejectsOrphansUnplacedAndOutsideTerritory() {
        var budget = new MemoryBudget(65536);
        var home = new UUID(0, 1);
        var citizen = new UUID(0, 2);
        try (var settlements = SettlementRegistry.create(Map.of(WORLD,
                new Cuboid(new BlockPoint(-100, -64, -100), new BlockPoint(100, 319, 100))), 1, budget)
                .ok().toOptional().orElseThrow()) {
            settlements.found(home, citizen, WORLD, new BlockPoint(0, 64, 0)).ok().toOptional().orElseThrow();
            var identity = new CitizenPopulation.Identity(citizen, home);
            var unplaced = new CitizenPosition.State(identity, none());
            var orphan = new CitizenPosition.State(new CitizenPopulation.Identity(citizen, new UUID(0, 3)), none());
            var outside = new CitizenPosition.State(identity, some(new BlockPoint(100, 64, 100)));
            var left = new CitizenPosition.State(identity, some(new BlockPoint(-1, 64, 0)));
            var right = new CitizenPosition.State(identity, some(new BlockPoint(0, 64, -1)));
            assertTrue(CitizenRegion.resolve(settlements, orphan, 16).isErrAnd(CitizenRegion.Rejection.UNKNOWN_SETTLEMENT::equals));
            assertTrue(CitizenRegion.resolve(settlements, unplaced, 16).isErrAnd(CitizenRegion.Rejection.UNPLACED::equals));
            assertTrue(CitizenRegion.resolve(settlements, outside, 16).isErrAnd(CitizenRegion.Rejection.OUTSIDE_TERRITORY::equals));
            assertEquals(new CitizenRegion(WORLD, 16, -1, 0), CitizenRegion.resolve(settlements, left, 16).ok().toOptional().orElseThrow());
            assertEquals(new CitizenRegion(WORLD, 16, 0, -1), CitizenRegion.resolve(settlements, right, 16).ok().toOptional().orElseThrow());
            assertThrows(IllegalArgumentException.class, () -> CitizenRegion.resolve(settlements, left, 0));
            assertThrows(NullPointerException.class, () -> CitizenRegion.resolve(null, left, 16));
            assertThrows(NullPointerException.class, () -> CitizenRegion.resolve(settlements, null, 16));
        }
        assertEquals(0, budget.reservedBytes());
    }
}
