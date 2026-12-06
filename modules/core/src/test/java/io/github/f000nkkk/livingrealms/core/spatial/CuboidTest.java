package io.github.f000nkkk.livingrealms.core.spatial;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CuboidTest {
    @Test
    void normalizesCornersAndUsesInclusiveBounds() {
        var zone = Cuboid.between(new BlockPoint(3, 5, 7), new BlockPoint(1, 2, 4));
        assertEquals(48, zone.volume());
        assertTrue(zone.contains(new BlockPoint(1, 2, 4)));
        assertTrue(zone.contains(new BlockPoint(3, 5, 7)));
        assertFalse(zone.contains(new BlockPoint(4, 5, 7)));
    }

    @Test
    void detectsSharedBoundaryBlockButNotAdjacentBlocks() {
        var zone = Cuboid.between(new BlockPoint(-2, 0, 0), new BlockPoint(0, 1, 1));
        assertTrue(zone.intersects(Cuboid.between(new BlockPoint(0, 0, 0), new BlockPoint(2, 1, 1))));
        assertFalse(zone.intersects(Cuboid.between(new BlockPoint(1, 0, 0), new BlockPoint(2, 1, 1))));
    }

    @Test
    void eachAxisContributesToBoundsAndIntersection() {
        var zone = Cuboid.between(new BlockPoint(3, 5, 7), new BlockPoint(1, 2, 4));
        for (var point : new BlockPoint[]{new BlockPoint(0, 3, 5), new BlockPoint(4, 3, 5),
                new BlockPoint(2, 1, 5), new BlockPoint(2, 6, 5),
                new BlockPoint(2, 3, 3), new BlockPoint(2, 3, 8)}) {
            assertFalse(zone.contains(point));
            assertFalse(zone.intersects(new Cuboid(point, point)));
        }
        assertTrue(zone.intersects(zone));
        assertThrows(IllegalArgumentException.class, () -> new Cuboid(new BlockPoint(0, 1, 0), new BlockPoint(0, 0, 0)));
        assertThrows(IllegalArgumentException.class, () -> new Cuboid(new BlockPoint(0, 0, 1), new BlockPoint(0, 0, 0)));
    }

    @Test
    void rejectsInvalidBoundsAndVolumeOverflow() {
        assertThrows(IllegalArgumentException.class,
                () -> new Cuboid(new BlockPoint(1, 0, 0), new BlockPoint(0, 0, 0)));
        var huge = Cuboid.between(new BlockPoint(Integer.MIN_VALUE, Integer.MIN_VALUE, 0),
                new BlockPoint(Integer.MAX_VALUE, Integer.MAX_VALUE, 0));
        assertThrows(ArithmeticException.class, huge::volume);
    }
}
