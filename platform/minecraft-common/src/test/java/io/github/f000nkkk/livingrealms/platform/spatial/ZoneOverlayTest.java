package io.github.f000nkkk.livingrealms.platform.spatial;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import io.github.f000nkkk.livingrealms.core.knowledge.StraightSamplePlan;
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
    void railPreviewProjectsOnlyVisibleCellsAndKeepsExistingZoneBudget() {
        var route = new java.util.ArrayList<BlockPoint>();
        for (int x = 0; x < ZoneOverlay.MAX_FRAME_OUTLINES; x++) {
            route.add(new BlockPoint(x, 0, 0));
        }
        var all = ZoneOverlay.railRoute(route, WORLD_BOUNDS);
        assertEquals(32, all.outlines().size());
        var visible = ZoneOverlay.railRoute(route, INTEREST);
        assertEquals(9, visible.outlines().size());
        for (int i = 0; i < visible.outlines().size(); i++) {
            var point = route.get(i);
            assertEquals(new ZoneOverlay.Outline(new Cuboid(point, point), ZoneOverlay.RAIL_COLOR),
                    visible.outlines().get(i));
        }
        assertTrue(ZoneOverlay.railRoute(route, FAR).outlines().isEmpty());
        var frame = new ZoneOverlayFrame(WORLD, all, 7);
        assertEquals(frame, ZoneOverlayCodec.decode(ZoneOverlayCodec.encode(frame)));
        assertEquals(4, ZoneOverlay.MAX_ZONES);
        route.add(new BlockPoint(32, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlay.railRoute(route, INTEREST));
        route.clear();
        assertEquals(32, all.outlines().size());
        assertThrows(UnsupportedOperationException.class, () -> all.outlines().clear());
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlay.railRoute(route, INTEREST));
        assertThrows(IllegalArgumentException.class, () -> ZoneOverlay.railRoute(List.of(SELECTED.min()), INTEREST));
        assertThrows(NullPointerException.class, () -> ZoneOverlay.railRoute(null, INTEREST));
        assertThrows(NullPointerException.class, () -> ZoneOverlay.railRoute(List.of(SELECTED.min(), SELECTED.max()), null));
        assertThrows(NullPointerException.class, () -> ZoneOverlay.railRoute(java.util.Arrays.asList(SELECTED.min(), null), INTEREST));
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
    void overlayKeepsNearestBoundsWithStableTiesAndSelectionOutsideBudget() {
        var registry = new SpatialZoneRegistry(Map.of(WORLD, WORLD_BOUNDS),
                Map.of(ROAD, new ZoneType(ROAD, false)), 12, 1000);
        var access = new PlayerZoneAccess(registry, OWNER, WORLD);
        var distant = box(8, 0, 0, 8, 0, 0);
        var middle = box(-4, 0, 0, -4, 0, 0);
        var tieFirst = box(0, 2, 0, 0, 2, 0);
        var tieSecond = box(0, 0, -2, 0, 0, -2);
        var nearer = box(1, 0, 0, 1, 0, 0);
        var containsOrigin = box(-2, -2, -2, 4, 4, 4);
        var laterFar = box(-8, 0, 0, -8, 0, 0);
        var candidates = List.of(distant, middle, tieFirst, tieSecond, nearer, containsOrigin, laterFar);
        for (int i = 0; i < candidates.size(); i++) {
            assertTrue(access.create(new UUID(0, i), ROAD, candidates.get(i)).isOk());
        }
        var actual = ZoneOverlay.capture(access, Prelude.some(SELECTED), INTEREST).outlines();
        assertEquals(List.of(SELECTED, containsOrigin, nearer, tieFirst, tieSecond),
                actual.stream().map(ZoneOverlay.Outline::bounds).toList());
    }

    @Test
    void unorderedTraversalKeepsTopFourWithSignedUuidTiesAndVisitsEachVisibleZoneOnce() {
        try (var registry = new SpatialZoneRegistry(Map.of(WORLD, WORLD_BOUNDS),
                Map.of(ROAD, new ZoneType(ROAD, false)), 12, 1000)) {
            var access = new PlayerZoneAccess(registry, OWNER, WORLD);
            var expected = new java.util.TreeMap<UUID, Cuboid>();
            for (int i = 0; i < 8; i++) {
                var id = new UUID(i % 2 == 0 ? Long.MAX_VALUE : Long.MIN_VALUE, 8 - i);
                var bounds = box(-1, -1, -1, i, 1, 1);
                assertTrue(access.create(id, ROAD, bounds).isOk());
                expected.put(id, bounds);
            }
            var seen = new HashSet<UUID>();
            var result = ZoneOverlay.capture(access, Prelude.none(), INTEREST,
                    zone -> { assertTrue(seen.add(zone.id())); return true; });
            assertEquals(expected.keySet(), seen);
            assertEquals(expected.values().stream().limit(ZoneOverlay.MAX_ZONES).toList(),
                    result.outlines().stream().map(ZoneOverlay.Outline::bounds).toList());
        }
    }

    @Test
    void currentTargetGetsPriorityWithoutExpandingBudgetOrBypassingVisibility() {
        var registry = new SpatialZoneRegistry(Map.of(WORLD, WORLD_BOUNDS, OTHER, WORLD_BOUNDS),
                Map.of(ROAD, new ZoneType(ROAD, false)), 12, 1000);
        var access = new PlayerZoneAccess(registry, OWNER, WORLD);
        for (int id = 1; id <= ZoneOverlay.MAX_ZONES; id++) {
            assertTrue(access.create(new UUID(0, id), ROAD, box(id, 0, 0, id, 0, 0)).isOk());
        }
        var bounds = box(8, 0, 0, 8, 0, 0);
        var selected = access.create(new UUID(0, 5), ROAD, bounds)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var foreign = new PlayerZoneAccess(registry, OTHER_PLAYER, WORLD).create(new UUID(0, 6), ROAD, bounds)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var far = access.create(new UUID(0, 7), ROAD, FAR)
                .unwrapOrElse(error -> { throw new AssertionError(error); });
        var target = new RealmZoneTargets.Target(selected.id(), WORLD, selected.revision());
        assertThrows(NullPointerException.class, () -> ZoneOverlay.capture(access, Prelude.some(SELECTED),
                INTEREST, zone -> true, null));
        var ordinary = ZoneOverlay.capture(access, Prelude.some(SELECTED), INTEREST);
        var highlighted = ZoneOverlay.capture(access, Prelude.some(SELECTED), INTEREST, zone -> true,
                Prelude.some(target));
        assertEquals(ZoneOverlay.MAX_ZONES + 1, highlighted.outlines().size());
        assertEquals(new ZoneOverlay.Outline(SELECTED, ZoneOverlay.SELECTION_COLOR), highlighted.outlines().getFirst());
        assertEquals(new ZoneOverlay.Outline(bounds, ZoneOverlay.TARGET_COLOR), highlighted.outlines().get(1));
        assertEquals(ordinary.outlines().subList(1, 4), highlighted.outlines().subList(2, 5));
        assertEquals(ordinary, ZoneOverlay.capture(access, Prelude.some(SELECTED), INTEREST,
                zone -> !zone.id().equals(selected.id()), Prelude.some(target)));
        for (var invalid : List.of(
                new RealmZoneTargets.Target(selected.id(), OTHER, selected.revision()),
                new RealmZoneTargets.Target(foreign.id(), WORLD, foreign.revision()),
                new RealmZoneTargets.Target(far.id(), WORLD, far.revision()))) {
            assertEquals(ordinary, ZoneOverlay.capture(access, Prelude.some(SELECTED), INTEREST,
                    zone -> true, Prelude.some(invalid)));
        }
        assertTrue(access.refresh(selected.id(), selected.revision()).isOk());
        assertEquals(ordinary, ZoneOverlay.capture(access, Prelude.some(SELECTED), INTEREST,
                zone -> true, Prelude.some(target)));
        assertEquals(highlighted, ZoneOverlayCodec.decode(ZoneOverlayCodec.encode(
                new ZoneOverlayFrame(WORLD, highlighted))).overlay());
    }

    @Test
    void distanceUsesAllAxesAndWidenedArithmetic() {
        var origin = new BlockPoint(0, 0, 0);
        assertEquals(0, OverlayDistance.toBounds(origin, SELECTED));
        assertEquals(7, OverlayDistance.toBounds(origin, box(7, -1, -2, 8, 1, 2)));
        assertEquals(9, OverlayDistance.toBounds(origin, box(-1, -10, -2, 1, -9, 2)));
        assertEquals(6, OverlayDistance.toBounds(origin, box(-1, -2, 6, 1, 2, 7)));
        assertEquals(4_294_967_295L, OverlayDistance.toBounds(
                new BlockPoint(Integer.MIN_VALUE, 0, 0),
                box(Integer.MAX_VALUE, 0, 0, Integer.MAX_VALUE, 0, 0)));
        assertEquals(4_294_967_295L, OverlayDistance.toBounds(
                new BlockPoint(Integer.MAX_VALUE, 0, 0),
                box(Integer.MIN_VALUE, 0, 0, Integer.MIN_VALUE, 0, 0)));
        assertEquals(new BlockPoint(-1, -3, 5), OverlayDistance.center(
                box(Integer.MIN_VALUE, -5, 2, Integer.MAX_VALUE, 0, 8)));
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

    @Test
    void authorizedProjectUsesOneSlotWithoutDisplacingCurrentTargetOrSelection() {
        try (var registry = new SpatialZoneRegistry(Map.of(WORLD, WORLD_BOUNDS),
                Map.of(ROAD, new ZoneType(ROAD, false)), 12, 1000)) {
            var access = new PlayerZoneAccess(registry, OWNER, WORLD);
            for (int i = 1; i <= ZoneOverlay.MAX_ZONES; i++) {
                assertTrue(access.create(new UUID(0, i), ROAD, box(i, 0, 0, i, 0, 0)).isOk());
            }
            var targetBounds = box(8, 0, 0, 8, 0, 0);
            var zone = access.create(new UUID(0, 5), ROAD, targetBounds)
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var target = Prelude.some(new RealmZoneTargets.Target(zone.id(), WORLD, zone.revision()));
            var selection = Prelude.some(SELECTED);
            var project = box(-8, 0, 0, -4, 1, 1);
            var ordinary = ZoneOverlay.capture(access, selection, INTEREST, ignored -> true, target);
            var preview = ZoneOverlay.capture(access, selection, INTEREST, ignored -> true, target, Prelude.some(project));
            assertEquals(ZoneOverlay.MAX_ZONES + 1, preview.outlines().size());
            assertEquals(new ZoneOverlay.Outline(SELECTED, ZoneOverlay.SELECTION_COLOR), preview.outlines().get(0));
            assertEquals(new ZoneOverlay.Outline(project, ZoneOverlay.PROJECT_COLOR), preview.outlines().get(1));
            assertEquals(new ZoneOverlay.Outline(targetBounds, ZoneOverlay.TARGET_COLOR), preview.outlines().get(2));
            assertEquals(ordinary.outlines().subList(1, 4), preview.outlines().subList(2, 5));
            assertEquals(preview, ZoneOverlayCodec.decode(ZoneOverlayCodec.encode(
                    new ZoneOverlayFrame(WORLD, preview))).overlay());
            var projected = ZoneRenderGeometry.from(preview).boxes().get(1);
            assertEquals(0xff37e0d1, projected.strokeArgb());
            assertEquals(0x2437e0d1, projected.fillArgb());
            assertEquals(-8.0, projected.minX());
            assertEquals(-3.0, projected.maxX());
            assertEquals(ordinary, ZoneOverlay.capture(access, selection, INTEREST, ignored -> true,
                    target, Prelude.some(FAR)));
            assertEquals(ordinary, ZoneOverlay.capture(access, selection, INTEREST, ignored -> true,
                    target, Prelude.none()));
            assertEquals(List.of(new ZoneOverlay.Outline(project, ZoneOverlay.PROJECT_COLOR)),
                    ZoneOverlay.capture(access, Prelude.none(), INTEREST, ignored -> false,
                            target, Prelude.some(project)).outlines());
            assertEquals(ZoneOverlay.MAX_ZONES, ZoneOverlay.capture(access, Prelude.none(), INTEREST,
                    ignored -> true, target, Prelude.some(project)).outlines().size());
            assertThrows(NullPointerException.class, () -> ZoneOverlay.capture(access, selection, INTEREST,
                    ignored -> true, target, null));
        }
    }

    @Test
    void projectMarkersStayWithinInterestAndFrameBudget() {
        try (var registry = new SpatialZoneRegistry(Map.of(WORLD, WORLD_BOUNDS),
                Map.of(ROAD, new ZoneType(ROAD, false)), 8, 1000)) {
            var access = new PlayerZoneAccess(registry, OWNER, WORLD);
            for (int i = 1; i <= ZoneOverlay.MAX_ZONES; i++) {
                assertTrue(access.create(new UUID(0, i), ROAD, box(i, 0, 0, i, 0, 0)).isOk());
            }
            var selected = access.create(new UUID(0, 5), ROAD, box(8, 0, 0, 8, 0, 0))
                    .unwrapOrElse(error -> { throw new AssertionError(error); });
            var target = Prelude.some(new RealmZoneTargets.Target(selected.id(), WORLD, selected.revision()));
            var project = box(-10, 0, 0, -4, 1, 1);
            var placement = new BlockPoint(-8, 0, 0);
            var conflict = new BlockPoint(-4, 1, 1);
            var markers = new StraightSamplePlan.Markers(Prelude.some(placement), Prelude.some(conflict));
            var selection = Prelude.some(SELECTED);
            var preview = ZoneOverlay.capture(access, selection, INTEREST, ignored -> true, target,
                    Prelude.some(project), markers);
            assertEquals(List.of(
                    new ZoneOverlay.Outline(SELECTED, ZoneOverlay.SELECTION_COLOR),
                    new ZoneOverlay.Outline(project, ZoneOverlay.PROJECT_COLOR),
                    new ZoneOverlay.Outline(new Cuboid(placement, placement), ZoneOverlay.PLACEMENT_COLOR),
                    new ZoneOverlay.Outline(new Cuboid(conflict, conflict), ZoneOverlay.CONFLICT_COLOR),
                    new ZoneOverlay.Outline(selected.definition().bounds(), ZoneOverlay.TARGET_COLOR)), preview.outlines());
            assertEquals(preview, ZoneOverlayCodec.decode(ZoneOverlayCodec.encode(new ZoneOverlayFrame(WORLD, preview))).overlay());
            var noMarkers = ZoneOverlay.capture(access, selection, INTEREST, ignored -> true, target, Prelude.some(project));
            assertEquals(noMarkers, ZoneOverlay.capture(access, selection, INTEREST, ignored -> true, target,
                    Prelude.some(project), new StraightSamplePlan.Markers(Prelude.some(new BlockPoint(-10, 0, 0)),
                            Prelude.some(new BlockPoint(0, 0, 0)))));
            assertEquals(ZoneOverlay.capture(access, selection, INTEREST, ignored -> true, target),
                    ZoneOverlay.capture(access, selection, INTEREST, ignored -> true, target, Prelude.none(), markers));
            assertThrows(NullPointerException.class, () -> ZoneOverlay.capture(access, selection, INTEREST,
                    ignored -> true, target, Prelude.some(project), null));
        }
    }
}
