package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudSettingsLayout.Control;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class WandHudSettingsLayoutTest {
    @Test
    void settingsFitAndHitTestingShareDisjointBounds() {
        var metrics = RealmUiThemes.DEFAULT.metrics();
        assertTrue(WandHudSettingsLayout.fit(100, 400, 9, metrics).isNone());
        assertTrue(WandHudSettingsLayout.fit(400, 80, 9, metrics).isNone());
        for (int width : new int[]{180, 400, 1200}) {
            var layout = WandHudSettingsLayout.fit(width, 260, 9, metrics)
                    .unwrapOrElse(() -> { throw new AssertionError(); });
            var panel = layout.panel();
            assertTrue(panel.x() >= 0);
            assertTrue(panel.x() + panel.width() <= width);
            assertTrue(panel.y() >= 0);
            assertTrue(panel.y() + panel.height() <= 260);
            for (var control : Control.values()) {
                var rect = layout.control(control);
                assertTrue(layout.hit(rect.x(), rect.y()).isSomeAnd(control::equals));
                assertTrue(layout.hit(rect.x() + rect.width() / 2.0, rect.y() + rect.height() / 2.0)
                        .isSomeAnd(control::equals));
                assertTrue(layout.hit(rect.x() + rect.width(), rect.y()).isNone());
                assertTrue(layout.hit(rect.x(), rect.y() + rect.height()).isNone());
                assertTrue(panel.contains(rect.x(), rect.y()));
                assertTrue(panel.contains(rect.x() + rect.width() - 1, rect.y() + rect.height() - 1));
                assertFalse(control.key().isBlank());
            }
            assertEquals(layout.scaleCaption(), layout.caption(Control.SCALE));
            assertEquals(layout.opacityCaption(), layout.caption(Control.OPACITY));
            assertEquals(layout.backdropCaption(), layout.caption(Control.BACKDROP));
            assertTrue(layout.preview().y() >= panel.y()+panel.height());
            assertTrue(layout.preview().y()+layout.preview().height() <= 260);
            for (var button : new Control[]{Control.RESET, Control.CANCEL, Control.SAVE}) {
                assertThrows(IllegalArgumentException.class, () -> layout.caption(button));
            }
            assertTrue(layout.hit(layout.preview().x(), layout.preview().y()).isNone());
        }
    }

    @Test
    void keyboardTraversalWrapsAndOnlyNumericControlsAreSliders() {
        var values = Control.values();
        for (int i = 0; i < values.length; i++) {
            var control = values[i];
            assertEquals(values[(i + 1) % values.length], control.cycle(true));
            assertEquals(values[(i + values.length - 1) % values.length], control.cycle(false));
            assertEquals(i < 3, control.isSlider());
        }
    }
}
