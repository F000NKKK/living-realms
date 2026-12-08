package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Axis;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Ray;
import io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.Vector;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class WandAxisHoverTest {
    @Test
    void identicalRayIsRepickedWhenDistanceBandChanges() {
        var hover = new WandAxisHover();
        var points = some(new WandUiAction.Coordinates(new BlockPoint(0, 0, 0), new BlockPoint(10, 0, 0)));
        var ray = some(new Ray(new Vector(4.5, 0.5, 40), new Vector(0, 0, -1)));
        assertTrue(hover.update(points, 0, ray).isNone());
        var scale = io.github.f000nkkk.livingrealms.platform.spatial.SpatialAxisManipulator.GuideScale.FAR;
        var picked = hover.update(points, 0, ray, scale);
        assertEquals(some(Axis.X), picked);
        assertSame(picked, hover.update(points, 0, ray, scale));
        assertTrue(hover.update(points, 0, ray).isNone());
    }

    @Test
    void hoverMatchesPickingAndInvalidatesOnRayDraftFocusAndClear() {
        var hover = new WandAxisHover();
        var points = some(new WandUiAction.Coordinates(new BlockPoint(0, 0, 0), new BlockPoint(10, 0, 0)));
        var center = some(new Ray(new Vector(0.5, 0.5, 5), new Vector(0, 0, -1)));
        assertTrue(hover.current().isNone());
        var first = hover.update(points, 0, center);
        assertEquals(some(Axis.X), first);
        assertSame(first, hover.current());
        assertSame(first, hover.update(points, 0, center));
        assertEquals(some(Axis.Y), hover.update(points, 1, center));
        assertTrue(hover.update(points, 4, center).isNone());
        var next = some(new Ray(new Vector(10.5, 0.5, 5), new Vector(0, 0, -1)));
        assertEquals(some(Axis.Y), hover.update(points, 4, next));
        var moved = some(new WandUiAction.Coordinates(new BlockPoint(0, 0, 0), new BlockPoint(20, 0, 0)));
        assertTrue(hover.update(moved, 4, next).isNone());
        assertEquals(some(Axis.Y), hover.update(points, 4, next));
        assertTrue(hover.update(none(), 4, next).isNone());
        assertEquals(some(Axis.Y), hover.update(points, 4, next));
        assertTrue(hover.update(points, 4, none()).isNone());
        assertEquals(some(Axis.Y), hover.update(points, 4, next));
        hover.clear();
        assertTrue(hover.current().isNone());
        assertEquals(some(Axis.Y), hover.update(points, 4, next));
    }
}
