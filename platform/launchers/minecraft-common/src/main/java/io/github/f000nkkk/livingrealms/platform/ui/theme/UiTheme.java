package io.github.f000nkkk.livingrealms.platform.ui.theme;

import static java.util.Objects.requireNonNull;

/** Immutable presentation inputs. Colors use packed ARGB, dimensions use GUI-scaled pixels. */
public record UiTheme(UiMetrics metrics, UiButtonPalette buttons, int panelBackground,
        int panelBorder, int text, int mutedText, int accent, int warning) {

    public UiTheme {
        requireNonNull(metrics);
        requireNonNull(buttons);
    }
}
