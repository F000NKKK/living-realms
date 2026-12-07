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
    void volumeAdmissionMatchesExactBigIntegerAtCoordinateExtremes() {
        var random = new java.util.Random(0x4c52L);
        var limits = new long[]{0, -1, 1, 48, 1L << 32, Long.MAX_VALUE};
        var single = new Cuboid(new BlockPoint(0, 0, 0), new BlockPoint(0, 0, 0));
        assertTrue(single.fitsVolume(1));
        assertFalse(single.fitsVolume(0));
        assertFalse(single.fitsVolume(-1));
        var exact = Cuboid.between(new BlockPoint(3, 5, 7), new BlockPoint(1, 2, 4));
        assertTrue(exact.fitsVolume(48));
        assertFalse(exact.fitsVolume(47));
        var line = new Cuboid(new BlockPoint(Integer.MIN_VALUE, 0, 0),
                new BlockPoint(Integer.MAX_VALUE, 0, 0));
        assertTrue(line.fitsVolume(1L << 32));
        assertFalse(line.fitsVolume((1L << 32) - 1));
        for (int i = 0; i < 2000; i++) {
            var box = Cuboid.between(new BlockPoint(random.nextInt(), random.nextInt(), random.nextInt()),
                    new BlockPoint(random.nextInt(), random.nextInt(), random.nextInt()));
            var volume = java.math.BigInteger.valueOf((long) box.max().x() - box.min().x() + 1)
                    .multiply(java.math.BigInteger.valueOf((long) box.max().y() - box.min().y() + 1))
                    .multiply(java.math.BigInteger.valueOf((long) box.max().z() - box.min().z() + 1));
            for (long limit : limits) {
                assertEquals(volume.compareTo(java.math.BigInteger.valueOf(limit)) <= 0, box.fitsVolume(limit));
            }
        }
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
