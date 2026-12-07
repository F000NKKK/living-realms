package io.github.f000nkkk.livingrealms.platform.ui.theme;

import java.util.Properties;

import static java.util.Objects.requireNonNull;

/** Client-local HUD preferences, independent of Minecraft and persistence. */
public record UiHudPreferences(float scale, float panelOpacity) {

    public static final String SCALE_KEY = "hud.scale";
    public static final String OPACITY_KEY = "hud.panelOpacity";
    public static final float MIN_SCALE = 0.25f;
    public static final float MAX_SCALE = 1.0f;
    public static final float MIN_OPACITY = 0.0f;
    public static final float MAX_OPACITY = 1.0f;
    public static final UiHudPreferences DEFAULT = new UiHudPreferences(0.5f, 0.22f);

    private static final float TINT_SHARE = 0.43f;
    private static final float SHADOW_SHARE = 0.21f;
    private static final int MAX_ALPHA = 255;

    public UiHudPreferences {
        if (!inRange(scale, MIN_SCALE, MAX_SCALE) || !inRange(panelOpacity, MIN_OPACITY, MAX_OPACITY)) {
            throw new IllegalArgumentException("Invalid HUD preferences");
        }
    }

    /** Independently restore defaults for malformed, missing or out-of-range values. */
    public static UiHudPreferences fromProperties(Properties properties) {
        requireNonNull(properties);
        return new UiHudPreferences(read(properties, SCALE_KEY, DEFAULT.scale(), MIN_SCALE, MAX_SCALE),
                read(properties, OPACITY_KEY, DEFAULT.panelOpacity(), MIN_OPACITY, MAX_OPACITY));
    }

    public Properties toProperties() {
        var properties = new Properties();
        properties.setProperty(SCALE_KEY, Float.toString(scale));
        properties.setProperty(OPACITY_KEY, Float.toString(panelOpacity));
        return properties;
    }

    public int tintAlpha() {
        return Math.round(panelOpacity * TINT_SHARE * MAX_ALPHA);
    }

    /** Account for the outer tint when compositing the inset surface. */
    public int surfaceAlpha() {
        float tint = (float) tintAlpha() / MAX_ALPHA;
        return Math.round(Math.max(0.0f, (panelOpacity - tint) / (1.0f - tint)) * MAX_ALPHA);
    }

    public int shadowAlpha() {
        return Math.round(panelOpacity * SHADOW_SHARE * MAX_ALPHA);
    }

    private static float read(Properties properties, String key, float fallback, float min, float max) {
        var raw = properties.getProperty(key, Float.toString(fallback));
        try {
            float value = Float.parseFloat(raw.trim());
            return inRange(value, min, max) ? value : fallback;
        } catch (NumberFormatException invalid) {
            return fallback;
        }
    }

    private static boolean inRange(float value, float min, float max) {
        return value >= min && value <= max;
    }
}
