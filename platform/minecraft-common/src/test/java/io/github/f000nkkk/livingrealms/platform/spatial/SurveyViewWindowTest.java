package io.github.f000nkkk.livingrealms.platform.spatial;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import io.github.f000nkkk.livingrealms.core.spatial.Cuboid;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class SurveyViewWindowTest {

    private static BlockPoint point(int x, int y, int z) {
        return new BlockPoint(x, y, z);
    }

    @Test
    void exactVisibilityAndRetainedMarginRemainSeparate() {
        var controller = new SurveyViewWindow();
        var center = point(-10, 5, 0);
        var first = controller.update(center);
        assertEquals(new Cuboid(point(-26, -11, -16), point(6, 21, 16)), first.visible());
        assertEquals(new Cuboid(point(-30, -15, -20), point(10, 25, 20)), first.retained());
        assertSame(first, controller.update(point(-10, 5, 0)));
        assertTrue(first.includes(-26, -11, -16));
        assertTrue(first.includes(6, 21, 16));
        assertFalse(first.includes(-27, 0, 0));
        assertFalse(first.includes(7, 0, 0));
        assertFalse(first.includes(0, -12, 0));
        assertFalse(first.includes(0, 22, 0));
        assertFalse(first.includes(0, 0, -17));
        assertFalse(first.includes(0, 0, 17));
        assertFalse(first.includes(Double.NaN, 0, 0));
        assertTrue(first.retained().contains(point(10, 0, 0)));
        assertFalse(first.includes(10, 0, 0));
        var moved = controller.update(point(-6, 9, -4));
        assertSame(first.retained(), moved.retained());
        assertEquals(new Cuboid(point(-22, -7, -20), point(10, 25, 12)), moved.visible());
        assertTrue(moved.includes(10, 0, 0));
        assertNotSame(first, moved);
    }

    @Test
    void eachAxisAndDirectionRecentersOnlyOutsideMargin() {
        var controller = new SurveyViewWindow();
        for (var shift : new BlockPoint[] {
                point(5, 0, 0), point(-5, 0, 0), point(0, 5, 0),
                point(0, -5, 0), point(0, 0, 5), point(0, 0, -5)}) {
            controller.clear();
            var before = controller.update(point(0, 0, 0));
            var moved = controller.update(shift);
            assertNotEquals(before.retained(), moved.retained());
            assertEquals(point(shift.x() - 20, shift.y() - 20, shift.z() - 20), moved.retained().min());
            assertEquals(point(shift.x() + 20, shift.y() + 20, shift.z() + 20), moved.retained().max());
            assertTrue(moved.retained().contains(moved.visible().min()));
            assertTrue(moved.retained().contains(moved.visible().max()));
            assertSame(moved, controller.update(shift));
        }
        var before = controller.update(point(0, 0, 0));
        controller.clear();
        var after = controller.update(point(0, 0, 0));
        assertEquals(before, after);
        assertNotSame(before, after);
        assertThrows(NullPointerException.class, () -> controller.update(null));
    }

    @Test
    void extremeCoordinatesSaturateWithoutWraparound() {
        var controller = new SurveyViewWindow();
        int lo = Integer.MIN_VALUE;
        int hi = Integer.MAX_VALUE;
        var first = controller.update(point(lo, hi, lo));
        assertEquals(point(lo, hi - 16, lo), first.visible().min());
        assertEquals(point(lo + 16, hi, lo + 16), first.visible().max());
        assertEquals(point(lo, hi - 20, lo), first.retained().min());
        assertEquals(point(lo + 20, hi, lo + 20), first.retained().max());
        assertTrue(first.includes(lo, hi, lo));
        assertFalse(first.includes((double) lo - 1, hi, lo));
        assertFalse(first.includes(lo, (double) hi + 1, lo));
        var opposite = controller.update(point(hi, lo, hi));
        assertEquals(point(hi - 20, lo, hi - 20), opposite.retained().min());
        assertEquals(point(hi, lo + 20, hi), opposite.retained().max());
        assertTrue(opposite.includes(hi, lo, hi));
    }
}
