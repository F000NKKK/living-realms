package io.github.f000nkkk.livingrealms.platform.ui.theme;

/** Dimensions in GUI-scaled pixels, independent of physical display resolution. */
public record UiMetrics(int minimumActionWidth, int actionHeight, int gap, int panelPadding,
        int borderWidth, int textPadding) {

    public UiMetrics {
        if (minimumActionWidth <= 0 || actionHeight <= 0 || gap < 0 || panelPadding < 0
                || borderWidth <= 0 || textPadding < 0) {
            throw new IllegalArgumentException("Invalid UI metrics");
        }
        long horizontalInsets = 2L * ((long) borderWidth + textPadding);
        if (horizontalInsets >= minimumActionWidth || 2L * borderWidth >= actionHeight) {
            throw new IllegalArgumentException("UI insets leave no content area");
        }
    }
}
