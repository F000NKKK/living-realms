package io.github.f000nkkk.livingrealms.platform.ui.theme;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class UiThemeTest {

    @Test
    void resolvesAllComponentStatesIndependently() {
        var normal = new UiButtonStyle(1, 2, 3);
        var hover = new UiButtonStyle(4, 5, 6);
        var focus = new UiButtonStyle(7, 8, 9);
        var pressed = new UiButtonStyle(10, 11, 12);
        var disabled = new UiButtonStyle(13, 14, 15);
        var palette = new UiButtonPalette(normal, hover, focus, pressed, disabled);
        assertSame(normal, palette.style(UiButtonState.NORMAL));
        assertSame(hover, palette.style(UiButtonState.HOVERED));
        assertSame(focus, palette.style(UiButtonState.FOCUSED));
        assertSame(pressed, palette.style(UiButtonState.PRESSED));
        assertSame(disabled, palette.style(UiButtonState.DISABLED));
        assertEquals(1, normal.background());
        assertEquals(2, normal.border());
        assertEquals(3, normal.text());
        assertThrows(NullPointerException.class, () -> palette.style(null));
        assertThrows(NullPointerException.class, () -> new UiButtonPalette(null, hover, focus, pressed, disabled));
        assertThrows(NullPointerException.class, () -> new UiButtonPalette(normal, null, focus, pressed, disabled));
        assertThrows(NullPointerException.class, () -> new UiButtonPalette(normal, hover, null, pressed, disabled));
        assertThrows(NullPointerException.class, () -> new UiButtonPalette(normal, hover, focus, null, disabled));
        assertThrows(NullPointerException.class, () -> new UiButtonPalette(normal, hover, focus, pressed, null));
    }

    @Test
    void validatesMetricsIncludingContentInsetsAndOverflow() {
        var metrics = new UiMetrics(112, 20, 4, 8, 1, 4);
        assertEquals(112, metrics.minimumActionWidth());
        assertEquals(20, metrics.actionHeight());
        assertEquals(4, metrics.gap());
        assertEquals(8, metrics.panelPadding());
        assertEquals(1, metrics.borderWidth());
        assertEquals(4, metrics.textPadding());
        assertEquals(new UiMetrics(3, 3, 0, 0, 1, 0), new UiMetrics(3, 3, 0, 0, 1, 0));
        assertThrows(IllegalArgumentException.class, () -> new UiMetrics(0, 20, 4, 8, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> new UiMetrics(112, 0, 4, 8, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> new UiMetrics(112, 20, -1, 8, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> new UiMetrics(112, 20, 4, -1, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> new UiMetrics(112, 20, 4, 8, 0, 4));
        assertThrows(IllegalArgumentException.class, () -> new UiMetrics(112, 20, 4, 8, 1, -1));
        assertThrows(IllegalArgumentException.class, () -> new UiMetrics(10, 20, 4, 8, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> new UiMetrics(9, 20, 4, 8, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> new UiMetrics(112, 2, 4, 8, 1, 4));
        assertThrows(IllegalArgumentException.class, () -> new UiMetrics(112, 1, 4, 8, 1, 4));
        assertThrows(IllegalArgumentException.class,
                () -> new UiMetrics(Integer.MAX_VALUE, 20, 4, 8, 1, Integer.MAX_VALUE));
    }

    @Test
    void defaultThemePreservesLayoutAndExposesDistinctVisualRoles() {
        var theme = RealmUiThemes.DEFAULT;
        assertEquals(new UiMetrics(112, 20, 4, 8, 1, 4), theme.metrics());
        assertNotEquals(theme.panelBackground(), theme.panelBorder());
        assertNotEquals(theme.text(), theme.mutedText());
        assertNotEquals(theme.accent(), theme.warning());
        var buttons = theme.buttons();
        assertNotEquals(buttons.normal(), buttons.hovered());
        assertNotEquals(buttons.hovered(), buttons.focused());
        assertNotEquals(buttons.focused(), buttons.pressed());
        assertNotEquals(buttons.pressed(), buttons.disabled());
        var custom = new UiTheme(theme.metrics(), buttons, 1, 2, 3, 4, 5, 6);
        assertEquals(1, custom.panelBackground());
        assertEquals(2, custom.panelBorder());
        assertEquals(3, custom.text());
        assertEquals(4, custom.mutedText());
        assertEquals(5, custom.accent());
        assertEquals(6, custom.warning());
        assertThrows(NullPointerException.class, () -> new UiTheme(null, buttons, 1, 2, 3, 4, 5, 6));
        assertThrows(NullPointerException.class, () -> new UiTheme(theme.metrics(), null, 1, 2, 3, 4, 5, 6));
    }
}
