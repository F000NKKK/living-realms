package io.github.f000nkkk.livingrealms.platform.ui.layout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiDropdownIndicatorTest {
    @Test
    void rejectsInvalidAndTooSmallControls() {
        assertTrue(UiDropdownIndicator.fit(100, 13, -1).isNone());
        assertTrue(UiDropdownIndicator.fit(100, 3, 5).isNone());
        assertTrue(UiDropdownIndicator.fit(22, 13, 5).isNone());
        assertTrue(UiDropdownIndicator.fit(23, 13, 5).isSome());
    }

    @Test
    void reservesSeparateLabelAndTriangleRegions() {
        for (int width : new int[]{23, 100, 320}) {
            for (int height : new int[]{4, 13, 20}) {
                var value = UiDropdownIndicator.fit(width, height, 5).toOptional().orElseThrow();
                assertEquals(width - 12, value.labelWidth());
                assertEquals(width - 9, value.centerX());
                assertEquals((height - 4) / 2, value.top());
                assertEquals(value.labelWidth(), value.centerX() - 3);
                assertEquals(width - 5, value.centerX() + 4);
                assertTrue(value.top() >= 0);
                assertTrue(value.top() + UiDropdownIndicator.HEIGHT <= height);
            }
        }
        var noInset = UiDropdownIndicator.fit(8, 4, 0).toOptional().orElseThrow();
        assertEquals(new UiDropdownIndicator(4, 0, 1), noInset);
    }
}
