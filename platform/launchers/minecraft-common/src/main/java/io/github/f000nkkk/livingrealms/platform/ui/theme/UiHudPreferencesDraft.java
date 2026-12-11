package io.github.f000nkkk.livingrealms.platform.ui.theme;

import io.github.f000nkkk.livingrealms.platform.ui.widget.UiSlider;

import static java.util.Objects.requireNonNull;

/** Local settings transaction: preview edits without publishing them until explicitly saved. */
public final class UiHudPreferencesDraft {

    private static final int PERCENT = 100;
    private final UiHudPreferences original;
    private final UiSlider scale;
    private final UiSlider opacity;
    private final UiSlider backdrop;
    private UiHudPreferences baseline;

    public UiHudPreferencesDraft(UiHudPreferences original) {
        this.original = requireNonNull(original);
        baseline = original;
        scale = new UiSlider(percent(UiHudPreferences.MIN_SCALE), percent(UiHudPreferences.MAX_SCALE),
                percent(original.scale()));
        opacity = new UiSlider(percent(UiHudPreferences.MIN_OPACITY), percent(UiHudPreferences.MAX_OPACITY),
                percent(original.panelOpacity()));
        backdrop = new UiSlider(percent(UiHudPreferences.MIN_OPACITY), percent(UiHudPreferences.MAX_OPACITY),
                percent(original.backdropStrength()));
    }

    public UiSlider scale() {
        return scale;
    }

    public UiSlider opacity() {
        return opacity;
    }

    public UiSlider backdrop() {
        return backdrop;
    }

    /** Preserve sub-percent values loaded from disk until their own slider actually changes. */
    public UiHudPreferences preview() {
        return new UiHudPreferences(
                value(scale, baseline.scale()), value(opacity, baseline.panelOpacity()),
                value(backdrop, baseline.backdropStrength()));
    }

    /** Reset only the draft; persistence is still an explicit caller action. */
    public void resetDefaults() {
        baseline = UiHudPreferences.DEFAULT;
        scale.step(percent(UiHudPreferences.DEFAULT.scale()) - scale.value());
        opacity.step(percent(UiHudPreferences.DEFAULT.panelOpacity()) - opacity.value());
        backdrop.step(percent(UiHudPreferences.DEFAULT.backdropStrength()) - backdrop.value());
    }

    public UiHudPreferences original() {
        return original;
    }

    private static float value(UiSlider slider, float baseline) {
        return slider.value() == percent(baseline) ? baseline : slider.value() / (float) PERCENT;
    }

    private static int percent(float value) {
        return Math.round(value * PERCENT);
    }
}
