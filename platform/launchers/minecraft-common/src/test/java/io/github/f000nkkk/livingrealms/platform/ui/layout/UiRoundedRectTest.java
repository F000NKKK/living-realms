package io.github.f000nkkk.livingrealms.platform.ui.layout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiRoundedRectTest {
    @Test
    void clampsRadiusToSmallerDimension() {
        assertEquals(0, UiRoundedRect.radius(20, 10, 0));
        assertEquals(3, UiRoundedRect.radius(20, 10, 3));
        assertEquals(5, UiRoundedRect.radius(20, 11, 99));
        assertEquals(3, UiRoundedRect.radius(7, 20, 99));
        assertEquals(0, UiRoundedRect.radius(1, 20, 99));
        assertThrows(IllegalArgumentException.class, () -> UiRoundedRect.radius(0, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> UiRoundedRect.radius(1, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> UiRoundedRect.radius(1, 1, -1));
    }

    @Test
    void cornersAreMonotoneAndMatchPixelCentres() {
        assertEquals(0, UiRoundedRect.cornerInset(1, 0));
        assertEquals(2, UiRoundedRect.cornerInset(4, 0));
        assertEquals(1, UiRoundedRect.cornerInset(4, 1));
        assertEquals(0, UiRoundedRect.cornerInset(4, 2));
        for (int radius = 1; radius <= 32; radius++) {
            int previous = radius;
            for (int row = 0; row < radius; row++) {
                int inset = UiRoundedRect.cornerInset(radius, row);
                assertTrue(inset >= 0 && inset <= previous);
                double x = radius - inset - 0.5;
                double y = radius - row - 0.5;
                assertTrue(x * x + y * y <= radius * radius);
                if (inset > 0) {
                    assertTrue((x + 1) * (x + 1) + y * y > radius * radius);
                }
                previous = inset;
            }
        }
        assertThrows(IllegalArgumentException.class, () -> UiRoundedRect.cornerInset(0, 0));
        assertThrows(IllegalArgumentException.class, () -> UiRoundedRect.cornerInset(2, -1));
        assertThrows(IllegalArgumentException.class, () -> UiRoundedRect.cornerInset(2, 2));
    }
}
