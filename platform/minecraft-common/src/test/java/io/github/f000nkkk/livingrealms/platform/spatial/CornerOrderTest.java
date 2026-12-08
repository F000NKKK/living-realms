package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class CornerOrderTest {
    @Test
    void roundTripsEveryOrientationAcrossExtremeSignedBounds() {
        var bounds = new Cuboid(new BlockPoint(Integer.MIN_VALUE, -64, -123),
                new BlockPoint(Integer.MAX_VALUE, 319, 456));
        var expected = new CornerOrder[]{CornerOrder.NORMAL, CornerOrder.X, CornerOrder.Y, CornerOrder.XY,
                CornerOrder.Z, CornerOrder.XZ, CornerOrder.YZ, CornerOrder.XYZ};
        for (int mask = 0; mask <= CornerOrder.MASK; mask++) {
            var order = expected[mask];
            assertEquals(mask, order.bits());
            assertEquals(order, CornerOrder.fromLowBits(mask | 0xA8));
            var first = new BlockPoint((mask & 1) == 0 ? bounds.min().x() : bounds.max().x(),
                    (mask & 2) == 0 ? bounds.min().y() : bounds.max().y(),
                    (mask & 4) == 0 ? bounds.min().z() : bounds.max().z());
            var second = new BlockPoint((mask & 1) == 0 ? bounds.max().x() : bounds.min().x(),
                    (mask & 2) == 0 ? bounds.max().y() : bounds.min().y(),
                    (mask & 4) == 0 ? bounds.max().z() : bounds.min().z());
            assertEquals(first, order.first(bounds));
            assertEquals(second, order.second(bounds));
            assertEquals(order, CornerOrder.between(first, second));
            assertEquals(bounds, Cuboid.between(first, second));
        }
    }

    @Test
    void equalAxesAreCanonicalAndDoNotChangeGeometry() {
        var first = new BlockPoint(-10, 5, 9);
        var second = new BlockPoint(-10, -5, 9);
        assertEquals(CornerOrder.Y, CornerOrder.between(first, second));
        var point = new Cuboid(first, first);
        for (var order : CornerOrder.values()) {
            assertEquals(first, order.first(point));
            assertEquals(first, order.second(point));
        }
        assertEquals(CornerOrder.NORMAL, CornerOrder.between(first, first));
    }
}
