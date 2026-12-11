package io.github.f000nkkk.livingrealms.platform.ui.theme;

import static java.util.Objects.requireNonNull;

/** Immutable appearance for each interactive state, shared across features. */
public record UiButtonPalette(UiButtonStyle normal, UiButtonStyle hovered, UiButtonStyle focused,
        UiButtonStyle pressed, UiButtonStyle disabled) {

    public UiButtonPalette {
        requireNonNull(normal);
        requireNonNull(hovered);
        requireNonNull(focused);
        requireNonNull(pressed);
        requireNonNull(disabled);
    }

    public UiButtonStyle style(UiButtonState state) {
        return switch (requireNonNull(state)) {
            case NORMAL -> normal;
            case HOVERED -> hovered;
            case FOCUSED -> focused;
            case PRESSED -> pressed;
            case DISABLED -> disabled;
        };
    }
}
