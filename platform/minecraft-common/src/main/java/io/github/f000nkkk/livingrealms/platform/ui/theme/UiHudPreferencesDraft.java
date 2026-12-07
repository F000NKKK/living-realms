package io.github.f000nkkk.livingrealms.platform.ui.theme;

import io.github.f000nkkk.livingrealms.platform.ui.widget.UiSlider;

import static java.util.Objects.requireNonNull;

/** Local settings transaction: preview edits without publishing them until explicitly saved. */
public final class UiHudPreferencesDraft {

    private static final int PERCENT = 100;
    private final UiHudPreferences original;
    private final UiSlider scale;
    private final UiSlider opacity;

    public UiHudPreferencesDraft(UiHudPreferences original) {
        this.original = requireNonNull(original);
        scale = new UiSlider(percent(UiHudPreferences.MIN_SCALE), percent(UiHudPreferences.MAX_SCALE),
                percent(original.scale()));
        opacity = new UiSlider(percent(UiHudPreferences.MIN_OPACITY), percent(UiHudPreferences.MAX_OPACITY),
                percent(original.panelOpacity()));
    }

    public UiSlider scale() {
        return scale;
    }

    public UiSlider opacity() {
        return opacity;
    }

    /** Preserve sub-percent values loaded from disk until their own slider actually changes. */
    public UiHudPreferences preview() {
        return new UiHudPreferences(
                scale.value() == percent(original.scale()) ? original.scale() : scale.value() / (float) PERCENT,
                opacity.value() == percent(original.panelOpacity()) ? original.panelOpacity() : opacity.value() / (float) PERCENT);
    }

    public UiHudPreferences original() {
        return original;
    }

    private static int percent(float value) {
        return Math.round(value * PERCENT);
    }
}
