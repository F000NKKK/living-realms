package io.github.f000nkkk.livingrealms.platform.ui.layout;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class UiScrollThumbTest {

    @Test
    void hidesIndicatorWhenThereIsNothingToScroll() {
        assertEquals(none(), UiScrollThumb.calculate(0, 100, 0, 8));
        assertEquals(none(), UiScrollThumb.calculate(100, 100, 0, 8));
        assertEquals(none(), UiScrollThumb.calculate(100, 99, 0, 8));
        assertEquals(none(), UiScrollThumb.calculate(100, 0, 0, 8));
    }

    @Test
    void mapsScrollProportionallyAndClampsBothEndpoints() {
        assertEquals(some(new UiScrollThumb(0, 25)), UiScrollThumb.calculate(100, 400, -1, 8));
        assertEquals(some(new UiScrollThumb(0, 25)), UiScrollThumb.calculate(100, 400, 0, 8));
        assertEquals(some(new UiScrollThumb(37, 25)), UiScrollThumb.calculate(100, 400, 150, 8));
        assertEquals(some(new UiScrollThumb(75, 25)), UiScrollThumb.calculate(100, 400, 300, 8));
        assertEquals(some(new UiScrollThumb(75, 25)), UiScrollThumb.calculate(100, 400, 301, 8));
        assertEquals(37, new UiScrollThumb(37, 25).offset());
        assertEquals(25, new UiScrollThumb(37, 25).height());
    }

    @Test
    void respectsMinimumAndViewportAndAvoidsOverflow() {
        assertEquals(some(new UiScrollThumb(6, 8)), UiScrollThumb.calculate(20, 2000, 990, 8));
        assertEquals(some(new UiScrollThumb(0, 3)), UiScrollThumb.calculate(3, 100, 50, 8));
        assertEquals(some(new UiScrollThumb(1, Integer.MAX_VALUE - 2)),
                UiScrollThumb.calculate(Integer.MAX_VALUE - 1, Integer.MAX_VALUE, 1, 1));
        assertThrows(IllegalArgumentException.class, () -> UiScrollThumb.calculate(-1, 100, 0, 8));
        assertThrows(IllegalArgumentException.class, () -> UiScrollThumb.calculate(1, -1, 0, 8));
        assertThrows(IllegalArgumentException.class, () -> UiScrollThumb.calculate(1, 100, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> UiScrollThumb.calculate(1, 100, 0, -1));
    }
}
