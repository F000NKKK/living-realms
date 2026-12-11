package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class WandAxisGuidesTest {
    @Test
    void allAxesAreCenteredOnLogicalPointAndOnlyChangedGuidesAreRebuilt() {
        var first = new BlockPoint(20, -8, 30);
        var second = new BlockPoint(-15, 70, -5);
        var points = some(new WandUiAction.Coordinates(first, second));
        var region = new WandCoordinatePreview().update(some(Cuboid.between(first, second)), -64, 319);
        var handles = new WandCornerMarkers();
        var guides = new WandAxisGuides();
        var markers = handles.update(region, points, 0);
        var initial = guides.update(markers, points, 0);
        assertEquals(6, initial.boxes().size());
        for (int i = 0; i < 3; i++) {
            assertSame(markers.boxes().get(i), initial.boxes().get(i));
        }
        assertGuide(initial.boxes().get(3), first, 1.65, 0.075, 0.075, 0xffff7b7b, 2.5f);
        assertGuide(initial.boxes().get(4), first, 0.035, 1.15, 0.035, 0xff70e0a1, 1.0f);
        assertGuide(initial.boxes().get(5), first, 0.035, 0.035, 1.15, 0xff79aaff, 1.0f);
        assertSame(initial, guides.update(markers, points, 0));
        var y = guides.update(markers, points, 1);
        assertNotSame(initial.boxes().get(3), y.boxes().get(3));
        assertNotSame(initial.boxes().get(4), y.boxes().get(4));
        assertSame(initial.boxes().get(5), y.boxes().get(5));
        assertGuide(y.boxes().get(4), first, 0.075, 1.65, 0.075, 0xff70e0a1, 2.5f);
        var z = guides.update(markers, points, 2);
        assertSame(y.boxes().get(3), z.boxes().get(3));
        assertGuide(z.boxes().get(5), first, 0.075, 0.075, 1.65, 0xff79aaff, 2.5f);
        var secondMarkers = handles.update(region, points, 5);
        var other = guides.update(secondMarkers, points, 5);
        assertGuide(other.boxes().get(5), second, 0.075, 0.075, 1.65, 0xff79aaff, 2.5f);
        var movedFirst = new BlockPoint(19, -8, 30);
        var moved = some(new WandUiAction.Coordinates(movedFirst, second));
        var newRegion = new WandCoordinatePreview().update(some(Cuboid.between(movedFirst, second)), -64, 319);
        var movedMarkers = handles.update(newRegion, moved, 5);
        var sameAxis = guides.update(movedMarkers, moved, 5);
        for (int i = 3; i < 6; i++) {
            assertSame(other.boxes().get(i), sameAxis.boxes().get(i));
        }
        // The source is independent of the logical point input: a stale caller frame must not
        // cause an incorrect cache hit even if the source geometry identity has not changed.
        var changedPoint = guides.update(movedMarkers, points, 0);
        assertGuide(changedPoint.boxes().get(3), first, 1.65, 0.075, 0.075, 0xffff7b7b, 2.5f);
        guides.update(movedMarkers, moved, 5);
        assertSame(WandCoordinatePreview.EMPTY, guides.update(movedMarkers, none(), 5));
        var restored = guides.update(movedMarkers, moved, 5);
        assertEquals(sameAxis, restored);
        assertNotSame(sameAxis.boxes().get(5), restored.boxes().get(5));
        assertSame(WandCoordinatePreview.EMPTY, guides.update(WandCoordinatePreview.EMPTY, moved, 5));
    }

    @Test
    void hoverAndCaptureRetainAxisLengthAndRebuildOnlyChangedStyles() {
        var point = new BlockPoint(0, 64, 0);
        var points = some(new WandUiAction.Coordinates(point, point));
        var region = new WandCoordinatePreview().update(some(Cuboid.between(point, point)), -64, 319);
        var guides = new WandAxisGuides();
        var base = guides.update(region, points, 0);
        var hovered = guides.update(region, points, 0,
                some(io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Axis.Y), false);
        assertSame(base.boxes().get(1), hovered.boxes().get(1));
        assertSame(base.boxes().get(3), hovered.boxes().get(3));
        assertEquals(point.y()+0.5+1.15, hovered.boxes().get(2).maxY(), 1e-9);
        assertEquals(2.0f, hovered.boxes().get(2).strokeWidth());
        assertEquals(0x9070e0a1, hovered.boxes().get(2).fillArgb());
        assertSame(hovered, guides.update(region, points, 0,
                some(io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Axis.Y), false));
        var activeHover = guides.update(region, points, 0,
                some(io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Axis.X), false);
        assertEquals(point.x()+0.5+1.65, activeHover.boxes().get(1).maxX(), 1e-9);
        assertEquals(3.0f, activeHover.boxes().get(1).strokeWidth());
        assertEquals(0x90ff7b7b, activeHover.boxes().get(1).fillArgb());
        var captured = guides.update(region, points, 0, none(), true);
        assertEquals(point.x()+0.5+1.65, captured.boxes().get(1).maxX(), 1e-9);
        assertEquals(3.5f, captured.boxes().get(1).strokeWidth());
        assertEquals(0xb0ff7b7b, captured.boxes().get(1).fillArgb());
        assertSame(activeHover.boxes().get(2), captured.boxes().get(2));
        assertSame(activeHover.boxes().get(3), captured.boxes().get(3));
        assertSame(captured, guides.update(region, points, 0, none(), true));
        assertEquals(base, guides.update(region, points, 0));
    }

    @Test
    void distanceBandChangesAllAxesOnceAndKeepsMarkerIdentity() {
        var point = new BlockPoint(0, 64, 0);
        var points = some(new WandUiAction.Coordinates(point, point));
        var region = new WandCoordinatePreview().update(some(Cuboid.between(point, point)), -64, 319);
        var guides = new WandAxisGuides();
        var near = guides.update(region, points, 0);
        var scale = io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.GuideScale.FAR;
        var far = guides.update(region, points, 0, none(), false, scale);
        assertSame(region.boxes().get(0), far.boxes().get(0));
        for (int i = 1; i < 4; i++) {
            assertNotSame(near.boxes().get(i), far.boxes().get(i));
        }
        assertGuide(far.boxes().get(1), point, 6.6, 0.3, 0.3, 0xffff7b7b, 2.5f);
        assertGuide(far.boxes().get(2), point, 0.14, 4.6, 0.14, 0xff70e0a1, 1.0f);
        assertGuide(far.boxes().get(3), point, 0.14, 0.14, 4.6, 0xff79aaff, 1.0f);
        assertSame(far, guides.update(region, points, 0, none(), false, scale));
        assertEquals(near, guides.update(region, points, 0));
    }

    private static void assertGuide(ZoneRenderGeometry.Box box, BlockPoint point,
            double dx, double dy, double dz, int stroke, float width) {
        assertEquals(point.x()+0.5-dx, box.minX(), 1e-9);
        assertEquals(point.x()+0.5+dx, box.maxX(), 1e-9);
        assertEquals(point.y()+0.5-dy, box.minY(), 1e-9);
        assertEquals(point.y()+0.5+dy, box.maxY(), 1e-9);
        assertEquals(point.z()+0.5-dz, box.minZ(), 1e-9);
        assertEquals(point.z()+0.5+dz, box.maxZ(), 1e-9);
        assertEquals(stroke, box.strokeArgb());
        assertEquals(0x50000000 | (stroke & 0x00ffffff), box.fillArgb());
        assertEquals(width, box.strokeWidth());
    }
}
