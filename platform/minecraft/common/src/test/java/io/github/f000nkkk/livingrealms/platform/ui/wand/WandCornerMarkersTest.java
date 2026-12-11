package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import io.github.f000nkkk.livingrealms.platform.spatial.ZoneRenderGeometry;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class WandCornerMarkersTest {
    private static ZoneRenderGeometry region(BlockPoint a, BlockPoint b) {
        return new WandCoordinatePreview().update(some(Cuboid.between(a, b)), -64, 319);
    }

    @Test
    void logicalColorsAndCentersSurviveCrossedAxesAndFocusChanges() {
        var first = new BlockPoint(14, -5, -12);
        var second = new BlockPoint(-7, 8, 31);
        var region = region(first, second);
        var points = some(new WandUiAction.Coordinates(first, second));
        var markers = new WandCornerMarkers();
        var frame = markers.update(region, points, 0);
        assertEquals(3, frame.boxes().size());
        assertSame(region.boxes().getFirst(), frame.boxes().getFirst());
        assertBox(frame.boxes().get(1), first, 0.40, 0xff67e8f9, 0x3067e8f9, 4.0f);
        assertBox(frame.boxes().get(2), second, 0.24, 0xfff0abfc, 0x30f0abfc, 2.0f);
        assertSame(frame, markers.update(region, points, 2));
        var switched = markers.update(region, points, 3);
        assertSame(region.boxes().getFirst(), switched.boxes().getFirst());
        assertBox(switched.boxes().get(1), first, 0.24, 0xff67e8f9, 0x3067e8f9, 2.0f);
        assertBox(switched.boxes().get(2), second, 0.40, 0xfff0abfc, 0x30f0abfc, 4.0f);
        assertSame(switched, markers.update(region, points, 5));
        var moved = new BlockPoint(-9, 1, 2);
        var nextRegion = region(moved, second);
        var next = markers.update(nextRegion, some(new WandUiAction.Coordinates(moved, second)), 3);
        assertSame(switched.boxes().get(2), next.boxes().get(2));
        assertNotSame(switched.boxes().get(1), next.boxes().get(1));
        assertBox(next.boxes().get(1), moved, 0.24, 0xff67e8f9, 0x3067e8f9, 2.0f);
        // Same normalized geometry, different logical order.
        var reversed = markers.update(nextRegion, some(new WandUiAction.Coordinates(second, moved)), 3);
        assertBox(reversed.boxes().get(1), second, 0.24, 0xff67e8f9, 0x3067e8f9, 2.0f);
        assertBox(reversed.boxes().get(2), moved, 0.40, 0xfff0abfc, 0x30f0abfc, 4.0f);
    }

    @Test
    void movingOnlySecondCornerKeepsFirstHandleIdentity() {
        var first = new BlockPoint(14, -5, -12);
        var second = new BlockPoint(-7, 8, 31);
        var markers = new WandCornerMarkers();
        var before = markers.update(region(first, second),
                some(new WandUiAction.Coordinates(first, second)), 0);
        var moved = new BlockPoint(-9, 1, 2);
        var updatedRegion = region(first, moved);
        var after = markers.update(updatedRegion, some(new WandUiAction.Coordinates(first, moved)), 0);
        assertSame(before.boxes().get(1), after.boxes().get(1));
        assertNotSame(before.boxes().get(2), after.boxes().get(2));
        assertSame(updatedRegion.boxes().getFirst(), after.boxes().getFirst());
        assertBox(after.boxes().get(2), moved, 0.24, 0xfff0abfc, 0x30f0abfc, 2.0f);
        assertSame(after, markers.update(updatedRegion, some(new WandUiAction.Coordinates(first, moved)), 1));
    }

    @Test
    void sourceOnlyChangeAndEqualPointValuesReuseBothHandles() {
        var first = new BlockPoint(14, -5, -12);
        var second = new BlockPoint(-7, 8, 31);
        var points = some(new WandUiAction.Coordinates(first, second));
        var markers = new WandCornerMarkers();
        var region = region(first, second);
        var before = markers.update(region, points, 0);
        var equalPoints = some(new WandUiAction.Coordinates(
                new BlockPoint(14, -5, -12), new BlockPoint(-7, 8, 31)));
        assertSame(before, markers.update(region, equalPoints, 1));
        var replacement = new ZoneRenderGeometry(region.boxes());
        var next = markers.update(replacement, equalPoints, 2);
        assertNotSame(before, next);
        assertSame(before.boxes().get(1), next.boxes().get(1));
        assertSame(before.boxes().get(2), next.boxes().get(2));
        assertSame(next, markers.update(replacement, points, 0));
        assertEquals(3, before.boxes().size());
        assertEquals(before, next);
        markers.clear();
        // Clear after first-corner focus (sameFocus is true but both point identities are gone).
        var restored = markers.update(replacement, points, 0);
        assertNotSame(next.boxes().get(1), restored.boxes().get(1));
        assertNotSame(next.boxes().get(2), restored.boxes().get(2));
    }

    @Test
    void singletonUsesNestedHandlesAndInvalidDraftClearsAllCachedObjects() {
        var point = new BlockPoint(-29_999_984, 319, 29_999_984);
        var region = region(point, point);
        var points = some(new WandUiAction.Coordinates(point, point));
        var markers = new WandCornerMarkers();
        var first = markers.update(region, points, 0);
        assertBox(first.boxes().get(1), point, 0.40, 0xff67e8f9, 0x3067e8f9, 4.0f);
        assertBox(first.boxes().get(2), point, 0.24, 0xfff0abfc, 0x30f0abfc, 2.0f);
        assertSame(WandCoordinatePreview.EMPTY, markers.update(WandCoordinatePreview.EMPTY, points, 0));
        var restored = markers.update(region, points, 0);
        assertEquals(first, restored);
        assertNotSame(first.boxes().get(1), restored.boxes().get(1));
        assertSame(WandCoordinatePreview.EMPTY, markers.update(region, none(), 0));
        var again = markers.update(region, points, 0);
        assertNotSame(restored.boxes().get(2), again.boxes().get(2));
        markers.clear();
        assertNotSame(again, markers.update(region, points, 0));
    }

    private static void assertBox(ZoneRenderGeometry.Box box, BlockPoint p, double radius,
            int stroke, int fill, float width) {
        assertEquals(p.x() + 0.5 - radius, box.minX(), 1e-9);
        assertEquals(p.y() + 0.5 - radius, box.minY(), 1e-9);
        assertEquals(p.z() + 0.5 - radius, box.minZ(), 1e-9);
        assertEquals(p.x() + 0.5 + radius, box.maxX(), 1e-9);
        assertEquals(p.y() + 0.5 + radius, box.maxY(), 1e-9);
        assertEquals(p.z() + 0.5 + radius, box.maxZ(), 1e-9);
        assertEquals(stroke, box.strokeArgb());
        assertEquals(fill, box.fillArgb());
        assertEquals(width, box.strokeWidth());
    }
}
