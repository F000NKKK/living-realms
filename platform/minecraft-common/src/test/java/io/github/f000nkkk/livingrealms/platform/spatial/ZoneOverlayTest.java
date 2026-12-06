package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.core.spatial.SpatialZoneRegistry;
import io.github.f000nkkk.livingrealms.core.spatial.ZoneType;
import io.github.f000nkkk.livingrealms.foundation.identity.NamespacedId;
import io.github.f000nkkk.livingrealms.foundation.prelude.Prelude;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class ZoneOverlayTest {

    private static final NamespacedId WORLD = new NamespacedId("test", "world");
    private static final NamespacedId OTHER = new NamespacedId("test", "other");
    private static final NamespacedId ROAD = new NamespacedId("livingrealms", "roadway");
    private static final NamespacedId CURB = new NamespacedId("livingrealms", "curb");
    private static final NamespacedId CUSTOM = new NamespacedId("test", "custom");
    private static final UUID OWNER = new UUID(0, 1);
    private static final UUID OTHER_PLAYER = new UUID(0, 2);
    private static final Cuboid WORLD_BOUNDS = box(-100, -64, -100, 100, 319, 100);
    private static final Cuboid INTEREST = box(-8, -8, -8, 8, 8, 8);
    private static final Cuboid SELECTED = box(-2, -1, -3, 1, 2, 0);
    private static final Cuboid FAR = box(50, 0, 50, 51, 1, 51);

    private static Cuboid box(int x, int y, int z, int maxX, int maxY, int maxZ) {
        return new Cuboid(new BlockPoint(x, y, z), new BlockPoint(maxX, maxY, maxZ));
    }

    @Test
    void overlayIsPrivateLimitedAndImmutableWithStableColors() {
        var registry = new SpatialZoneRegistry(Map.of(WORLD, WORLD_BOUNDS, OTHER, WORLD_BOUNDS),
                Map.of(ROAD, new ZoneType(ROAD, false), CURB, new ZoneType(CURB, false),
                        CUSTOM, new ZoneType(CUSTOM, false)), 12, 1000);
        var access = new PlayerZoneAccess(registry, OWNER, WORLD);
        var other = new PlayerZoneAccess(registry, OTHER_PLAYER, WORLD);
        var differentDimension = new PlayerZoneAccess(registry, OWNER, OTHER);
        assertTrue(other.create(new UUID(0, 0), ROAD, SELECTED).isOk());
        assertTrue(differentDimension.create(new UUID(0, 1), ROAD, SELECTED).isOk());
        assertTrue(access.create(new UUID(0, 2), ROAD, FAR).isOk());
        assertTrue(access.create(new UUID(0, 3), ROAD, SELECTED).isOk());
        assertTrue(access.create(new UUID(0, 4), CURB, SELECTED).isOk());
        assertTrue(access.create(new UUID(0, 5), CUSTOM, SELECTED).isOk());
        assertTrue(access.create(new UUID(0, 6), ROAD, SELECTED).isOk());
        assertTrue(access.create(new UUID(0, 7), ROAD, SELECTED).isOk());
        var frame = ZoneOverlay.capture(access, Prelude.some(SELECTED), INTEREST);
        assertEquals(List.of(
                new ZoneOverlay.Outline(SELECTED, 0xffd34d),
                new ZoneOverlay.Outline(SELECTED, 0x55caff),
                new ZoneOverlay.Outline(SELECTED, 0xff963c),
                new ZoneOverlay.Outline(SELECTED, 0xb69bff),
                new ZoneOverlay.Outline(SELECTED, 0x55caff)), frame.outlines());
        assertEquals(ZoneOverlay.MAX_ZONES, ZoneOverlay.capture(access, Prelude.none(), INTEREST).outlines().size());
        assertEquals(ZoneOverlay.MAX_ZONES, ZoneOverlay.capture(access, Prelude.some(FAR), INTEREST).outlines().size());
        assertEquals(List.of(new ZoneOverlay.Outline(SELECTED, 0x55caff)),
                ZoneOverlay.capture(other, Prelude.none(), INTEREST).outlines());
        assertEquals(List.of(new ZoneOverlay.Outline(SELECTED, 0x55caff)),
                ZoneOverlay.capture(differentDimension, Prelude.none(), INTEREST).outlines());
        assertThrows(UnsupportedOperationException.class, () -> frame.outlines().clear());
        var mutable = new java.util.ArrayList<>(frame.outlines());
        var copy = new ZoneOverlay(mutable);
        mutable.clear();
        assertEquals(frame, copy);
    }

    @Test
    void hiddenZonesDoNotConsumeBudgetAndSelectionIsIndependent() {
        var registry = new SpatialZoneRegistry(Map.of(WORLD, WORLD_BOUNDS),
                Map.of(ROAD, new ZoneType(ROAD, false), CURB, new ZoneType(CURB, false)), 12, 1000);
        var access = new PlayerZoneAccess(registry, OWNER, WORLD);
        var other = new PlayerZoneAccess(registry, OTHER_PLAYER, WORLD);
        assertTrue(other.create(new UUID(0, 0), CURB, SELECTED).isOk());
        for (int id = 1; id <= ZoneOverlay.MAX_ZONES; id++) {
            assertTrue(access.create(new UUID(0, id), ROAD, SELECTED).isOk());
        }
        assertTrue(access.create(new UUID(0, 5), CURB, SELECTED).isOk());
        assertEquals(List.of(new ZoneOverlay.Outline(SELECTED, 0xffd34d),
                new ZoneOverlay.Outline(SELECTED, 0xff963c)),
                ZoneOverlay.capture(access, Prelude.some(SELECTED), INTEREST,
                        zone -> zone.definition().type().equals(CURB)).outlines());
        assertEquals(List.of(new ZoneOverlay.Outline(SELECTED, 0xffd34d)),
                ZoneOverlay.capture(access, Prelude.some(SELECTED), INTEREST, zone -> false).outlines());
    }

    @Test
    void wireframeSamplesExactlyTwelveEdgesAndEightCornersWithoutOverflow() {
        for (var bounds : List.of(SELECTED, box(0, 0, 0, 0, 0, 0),
                box(Integer.MIN_VALUE, -2, -3, Integer.MAX_VALUE, 2, 3))) {
            var points = ZoneWireframe.points(bounds);
            assertEquals(44, ZoneWireframe.POINTS_PER_BOX);
            assertEquals(44, points.size());
            var expected = new HashSet<ZoneWireframe.Point>();
            double[] fractions = {0, 0.25, 0.5, 0.75, 1};
            for (int i = 0; i < fractions.length; i++) {
                for (int j = 0; j < fractions.length; j++) {
                    for (int k = 0; k < fractions.length; k++) {
                        int endpoints = (i == 0 || i == 4 ? 1 : 0)
                                + (j == 0 || j == 4 ? 1 : 0) + (k == 0 || k == 4 ? 1 : 0);
                        if (endpoints >= 2) {
                            expected.add(new ZoneWireframe.Point(
                                    coordinate(bounds.min().x(), bounds.max().x(), fractions[i]),
                                    coordinate(bounds.min().y(), bounds.max().y(), fractions[j]),
                                    coordinate(bounds.min().z(), bounds.max().z(), fractions[k])));
                        }
                    }
                }
            }
            assertEquals(expected, new HashSet<>(points));
            assertEquals(points.size(), new HashSet<>(points).size());
            assertThrows(UnsupportedOperationException.class, () -> points.clear());
        }
    }

    private static double coordinate(int low, int high, double fraction) {
        return low * (1 - fraction) + ((double) high + 1) * fraction;
    }
}
