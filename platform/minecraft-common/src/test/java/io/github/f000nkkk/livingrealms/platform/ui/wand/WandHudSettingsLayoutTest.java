package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.platform.ui.theme.RealmUiThemes;
import io.github.f000nkkk.livingrealms.platform.ui.wand.WandHudSettingsLayout.Control;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class WandHudSettingsLayoutTest {
    @Test
    void compactAndNormalRowsKeepTextGapsAndShareTheAvailableButtonWidth() {
        var metrics = RealmUiThemes.DEFAULT.metrics();
        for (int height : new int[]{167, 229}) {
            var layout = WandHudSettingsLayout.fit(149 + (height == 229 ? 16 : 0), height, 9, metrics)
                    .toOptional().orElseThrow();
            int padding = height == 167 ? 4 : 8;
            int gap = height == 167 ? 2 : 4;
            assertEquals(layout.panel().y() + padding, layout.title().y());
            assertEquals(layout.title().y() + layout.title().height() + gap, layout.scaleCaption().y());
            assertEquals(layout.backdrop().y() + layout.backdrop().height() + gap, layout.status().y());
            assertEquals(layout.status().y() + layout.status().height() + gap, layout.reset().y());
            assertEquals(layout.reset().width(), layout.cancel().width());
            assertEquals(layout.reset().width(), layout.save().width(), 2);
            assertEquals(layout.reset().x() + layout.reset().width() + gap, layout.cancel().x());
            assertEquals(layout.cancel().x() + layout.cancel().width() + gap, layout.save().x());
            assertEquals(layout.panel().x() + layout.panel().width() - padding,
                    layout.save().x() + layout.save().width());
            int spaceForButtons = layout.panel().width() - 2 * padding - 2 * gap;
            assertEquals(spaceForButtons / 3, layout.reset().width());
        }
    }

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
    void compactFallbackRetainsAllControlsAndPreviewAtExactViewportBoundaries() {
        var metrics = RealmUiThemes.DEFAULT.metrics();
        var normal = WandHudSettingsLayout.fit(400, 229, 9, metrics).toOptional().orElseThrow();
        assertEquals(20, normal.scale().height());
        assertEquals(8, normal.title().x() - normal.panel().x());

        var compact = WandHudSettingsLayout.fit(400, 228, 9, metrics).toOptional().orElseThrow();
        assertEquals(14, compact.scale().height());
        assertEquals(4, compact.title().x() - compact.panel().x());

        assertTrue(WandHudSettingsLayout.fit(400, 166, 9, metrics).isNone());
        assertTrue(WandHudSettingsLayout.fit(147, 167, 9, metrics).isNone());
        var exact = WandHudSettingsLayout.fit(148, 167, 9, metrics).toOptional().orElseThrow();
        assertEquals(4, exact.panel().x());
        assertEquals(4, exact.panel().y());
        assertEquals(140, exact.panel().width());
        assertEquals(129, exact.panel().height());
        assertEquals(163, exact.preview().y() + exact.preview().height());

        for (var control : Control.values()) {
            var rect = exact.control(control);
            assertTrue(exact.panel().contains(rect.x(), rect.y()));
            assertTrue(exact.panel().contains(rect.x()+rect.width()-1, rect.y()+rect.height()-1));
            assertTrue(exact.hit(rect.x(), rect.y()).isSomeAnd(control::equals));
            assertTrue(exact.hit(rect.x()+rect.width()-1, rect.y()+rect.height()-1).isSomeAnd(control::equals));
            assertTrue(exact.hit(rect.x()+rect.width(), rect.y()).isNone());
            assertTrue(exact.hit(rect.x(), rect.y()+rect.height()).isNone());
            if (control.isSlider()) {
                var caption = exact.caption(control);
                assertEquals(rect.y(), caption.y()+caption.height());
                assertTrue(exact.hit(caption.x(), caption.y()).isNone());
            }
        }
        assertTrue(exact.preview().y() > exact.panel().y()+exact.panel().height());
        assertTrue(exact.hit(exact.preview().x(), exact.preview().y()).isNone());

        var narrow = WandHudSettingsLayout.fit(163, 300, 9, metrics).toOptional().orElseThrow();
        assertEquals(14, narrow.scale().height());
        assertEquals(4, narrow.panel().x());

        assertTrue(WandHudSettingsLayout.fit(400, 225, 16, metrics).isNone());
        var largeFont = WandHudSettingsLayout.fit(400, 226, 16, metrics).toOptional().orElseThrow();
        assertEquals(20, largeFont.scale().height());
        assertEquals(18, largeFont.scaleCaption().height());
    }

    @Test
    void largeFontControlsKeepTextClearanceInBothLayouts() {
        var metrics = RealmUiThemes.DEFAULT.metrics();
        int fontHeight = 24;
        assertTrue(WandHudSettingsLayout.fit(400, 297, fontHeight, metrics).isNone());
        for (int height : new int[]{298, 335, 336, 400}) {
            var layout = WandHudSettingsLayout.fit(400, height, fontHeight, metrics)
                    .toOptional().orElseThrow();
            int padding = height < 336 ? 4 : metrics.panelPadding();
            assertEquals(padding, layout.title().x() - layout.panel().x());
            for (var control : Control.values()) {
                var rect = layout.control(control);
                assertEquals(28, rect.height());
                assertTrue(layout.panel().contains(rect.x(), rect.y()));
                assertTrue(layout.panel().contains(rect.x() + rect.width() - 1, rect.y() + rect.height() - 1));
                assertTrue(layout.hit(rect.x(), rect.y()).isSomeAnd(control::equals));
                assertTrue(layout.hit(rect.x(), rect.y() + rect.height()).isNone());
            }
            assertTrue(layout.preview().y() + layout.preview().height() <= height);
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
