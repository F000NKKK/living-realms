package io.github.f000nkkk.livingrealms.platform.ui.widget;

import org.junit.jupiter.api.Test;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiSliderTest {
    @Test
    void validatesRangeAndInitialValue() {
        assertThrows(IllegalArgumentException.class, () -> new UiSlider(10, 10, 10));
        assertThrows(IllegalArgumentException.class, () -> new UiSlider(10, 9, 10));
        assertThrows(IllegalArgumentException.class, () -> new UiSlider(10, 20, 9));
        assertThrows(IllegalArgumentException.class, () -> new UiSlider(10, 20, 21));
        assertEquals(0.0, new UiSlider(10, 20, 10).fraction());
        assertEquals(1.0, new UiSlider(10, 20, 20).fraction());
    }

    @Test
    void externalSliderRangesReturnStructuredErrors() {
        assertTrue(UiSlider.create(10, 10, 10).isErrAnd(error -> error == UiError.INVALID_SLIDER));
        assertTrue(UiSlider.create(10, 9, 10).isErr());
        assertTrue(UiSlider.create(10, 20, 9).isErr());
        assertTrue(UiSlider.create(10, 20, 21).isErr());
        assertTrue(UiSlider.create(10, 20, 10).isOkAnd(slider -> slider.value() == 10));
        assertTrue(UiSlider.create(10, 20, 20).isOkAnd(slider -> slider.value() == 20));
    }

    @Test
    void pointerMapsToNearestStepAndClampsAtTrackEndpoints() {
        var slider = new UiSlider(25, 100, 50);
        assertEquals(1.0 / 3.0, slider.fraction());
        assertTrue(slider.select(110, 10, 200));
        assertEquals(63, slider.value());
        assertFalse(slider.select(110, 10, 200));
        assertTrue(slider.select(10, 10, 200));
        assertEquals(25, slider.value());
        assertFalse(slider.select(-100, 10, 200));
        assertTrue(slider.select(210, 10, 200));
        assertEquals(100, slider.value());
        assertFalse(slider.select(1000, 10, 200));
    }

    @Test
    void ignoresInvalidPointerAndTrackWithoutMutation() {
        var slider = new UiSlider(0, 100, 22);
        for (double invalid : new double[]{Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY}) {
            assertFalse(slider.select(invalid, 0, 100));
        }
        assertFalse(slider.select(50, 0, 0));
        assertFalse(slider.select(50, 0, -1));
        assertEquals(22, slider.value());
    }

    @Test
    void stepsSaturateWithoutOverflowIncludingFullIntegerRange() {
        var slider = new UiSlider(Integer.MIN_VALUE, Integer.MAX_VALUE, 0);
        assertTrue(slider.step(Integer.MAX_VALUE));
        assertEquals(Integer.MAX_VALUE, slider.value());
        assertFalse(slider.step(1));
        assertTrue(slider.step(Integer.MIN_VALUE));
        assertEquals(-1, slider.value());
        assertTrue(slider.step(Integer.MIN_VALUE));
        assertEquals(Integer.MIN_VALUE, slider.value());
        assertFalse(slider.step(-1));
        assertTrue(slider.select(50, 0, 100));
        assertEquals(0, slider.value());
        assertFalse(slider.step(0));
    }
}
