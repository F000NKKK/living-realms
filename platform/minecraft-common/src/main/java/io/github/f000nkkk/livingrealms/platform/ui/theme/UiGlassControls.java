package io.github.f000nkkk.livingrealms.platform.ui.theme;

/** Reusable glass controls. Distinguish input focus, secondary actions and primary intent. */
public final class UiGlassControls {
    private static final UiButtonStyle FIELD = new UiButtonStyle(0x40202024, 0x185F646C, RealmUiThemes.TEXT);
    private static final UiButtonStyle FIELD_FOCUS = new UiButtonStyle(0x503B5875, 0xB093C5FD, RealmUiThemes.TEXT);
    private static final UiButtonStyle SECONDARY = new UiButtonStyle(0x405F646C, 0x185F646C, RealmUiThemes.TEXT);
    private static final UiButtonStyle SECONDARY_HOVER = new UiButtonStyle(0x705F646C, 0x305F646C, RealmUiThemes.TEXT);
    private static final UiButtonStyle PRIMARY = new UiButtonStyle(0xD993C5FD, 0x4093C5FD, 0xFF142437);
    private static final UiButtonStyle PRIMARY_HOVER = new UiButtonStyle(0xFFB4D8FF, 0x4093C5FD, 0xFF142437);
    private static final UiButtonStyle DISABLED = new UiButtonStyle(0x245F646C, 0x105F646C, 0xFF85919A);

    private UiGlassControls() {}

    public static UiButtonStyle field(boolean focused) {
        return focused ? FIELD_FOCUS : FIELD;
    }

    public static UiButtonStyle secondary(boolean hovered) {
        return hovered ? SECONDARY_HOVER : SECONDARY;
    }

    public static UiButtonStyle primary(boolean enabled, boolean hovered) {
        if (!enabled) {
            return DISABLED;
        }
        return hovered ? PRIMARY_HOVER : PRIMARY;
    }
}
