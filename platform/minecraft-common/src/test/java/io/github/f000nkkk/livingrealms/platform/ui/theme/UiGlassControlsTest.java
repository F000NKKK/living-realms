package io.github.f000nkkk.livingrealms.platform.ui.theme;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiGlassControlsTest {
    @Test
    void exactPrimaryAndSecondaryRolesDoNotInvertHover() {
        assertEquals(0x405F646C, UiGlassControls.secondary(false).background());
        assertEquals(0x705F646C, UiGlassControls.secondary(true).background());
        assertEquals(0xD993C5FD, UiGlassControls.primary(true, false).background());
        assertEquals(0xFFB4D8FF, UiGlassControls.primary(true, true).background());
    }

    @Test
    void distinguishesInputFocusFromActionPriorityAndDisabledState() {
        var field = UiGlassControls.field(false);
        var focused = UiGlassControls.field(true);
        var secondary = UiGlassControls.secondary(false);
        var hovered = UiGlassControls.secondary(true);
        var primary = UiGlassControls.primary(true, false);
        var primaryHover = UiGlassControls.primary(true, true);
        var disabled = UiGlassControls.primary(false, false);
        assertEquals(RealmUiThemes.TEXT, field.text());
        assertEquals(field.text(), focused.text());
        assertNotEquals(field.border(), focused.border());
        assertNotEquals(secondary.background(), hovered.background());
        assertNotEquals(primary.background(), primaryHover.background());
        assertNotEquals(primary.text(), secondary.text());
        assertNotEquals(primary.text(), disabled.text());
        assertSame(disabled, UiGlassControls.primary(false, true));
        assertSame(field, UiGlassControls.field(false));
        assertSame(primary, UiGlassControls.primary(true, false));
        assertTrue((field.border() >>> 24) < (focused.border() >>> 24));
        assertTrue((secondary.background() >>> 24) < (primary.background() >>> 24));
        assertTrue((disabled.background() >>> 24) < (secondary.background() >>> 24));
    }
}
