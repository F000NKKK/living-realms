package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudSettingsLayout.Control;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static org.junit.jupiter.api.Assertions.*;

final class WandHudSettingsPointerTest {
    @Test
    void keyboardOrWheelCanCancelAnyCapturedControlWithoutLateRelease() {
        var pointer = new WandHudSettingsPointer();
        var layout = WandHudSettingsLayout.fit(400, 260, 9, RealmUiThemes.DEFAULT.metrics());
        pointer.paint(layout);
        for (var control : Control.values()) {
            var rect = layout.toOptional().orElseThrow().control(control);
            assertTrue(pointer.press(rect.x(), rect.y()).isSomeAnd(control::equals));
            assertEquals(control.isSlider(), pointer.slider().isSome());
            pointer.cancel();
            assertTrue(pointer.slider().isNone());
            assertTrue(pointer.release(rect.x(), rect.y()).isNone());
        }
    }

    @Test
    void equalPaintRetainsCaptureButChangedOrMissingLayoutCancelsIt() {
        var pointer = new WandHudSettingsPointer();
        var metrics = RealmUiThemes.DEFAULT.metrics();
        var layout = WandHudSettingsLayout.fit(400, 260, 9, metrics);
        var close = layout.toOptional().orElseThrow().close();
        assertTrue(pointer.press(close.x(), close.y()).isNone());
        pointer.paint(layout);
        assertEquals(layout, pointer.layout());
        assertTrue(pointer.press(close.x(), close.y()).isSomeAnd(Control.CLOSE::equals));
        pointer.paint(WandHudSettingsLayout.fit(400, 260, 9, metrics));
        assertTrue(pointer.release(close.x(), close.y()).isSomeAnd(Control.CLOSE::equals));
        assertTrue(pointer.release(close.x(), close.y()).isNone());

        pointer.press(close.x(), close.y());
        pointer.paint(WandHudSettingsLayout.fit(400, 228, 9, metrics));
        assertTrue(pointer.release(close.x(), close.y()).isNone());

        pointer.paint(layout);
        pointer.press(close.x(), close.y());
        pointer.paint(none());
        assertTrue(pointer.release(close.x(), close.y()).isNone());

        pointer.paint(layout);
        pointer.press(close.x(), close.y());
        pointer.invalidateLayout();
        assertTrue(pointer.layout().isNone());
        assertTrue(pointer.release(close.x(), close.y()).isNone());
        assertThrows(NullPointerException.class, () -> pointer.paint(null));
    }

    @Test
    void releaseRequiresSameButtonAndCannotActivateSliderOrOutsidePress() {
        var pointer = new WandHudSettingsPointer();
        var layout = WandHudSettingsLayout.fit(400, 260, 9, RealmUiThemes.DEFAULT.metrics());
        pointer.paint(layout);
        var value = layout.toOptional().orElseThrow();
        var reset = value.reset();
        var close = value.close();
        var slider = value.scale();
        pointer.press(reset.x(), reset.y());
        assertTrue(pointer.release(close.x(), close.y()).isNone());
        pointer.press(slider.x(), slider.y());
        assertTrue(pointer.slider().isSomeAnd(Control.SCALE::equals));
        assertTrue(pointer.release(slider.x(), slider.y()).isNone());
        pointer.press(close.x(), close.y());
        assertTrue(pointer.press(-1, -1).isNone());
        assertTrue(pointer.release(close.x(), close.y()).isNone());
    }
}
