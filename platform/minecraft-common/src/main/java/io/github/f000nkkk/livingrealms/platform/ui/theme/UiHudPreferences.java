package io.github.f000nkkk.livingrealms.platform.ui.theme;

import java.util.Properties;
import io.github.f000nkkk.livingrealms.foundation.types.Result;
import io.github.f000nkkk.livingrealms.platform.ui.UiError;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.err;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.ok;

import static java.util.Objects.requireNonNull;

/** Client-local HUD preferences, independent of Minecraft and persistence. */
public record UiHudPreferences(float scale, float panelOpacity, float backdropStrength) {

    public static final String SCALE_KEY = "hud.scale";
    public static final String OPACITY_KEY = "hud.panelOpacity";
    public static final String BACKDROP_KEY = "hud.backdropStrength";
    public static final float MIN_SCALE = 0.25f;
    public static final float MAX_SCALE = 1.0f;
    public static final float MIN_OPACITY = 0.0f;
    public static final float MAX_OPACITY = 1.0f;
    public static final UiHudPreferences DEFAULT = new UiHudPreferences(0.5f, 0.22f, 0.22f);

    private static final float TINT_SHARE = 0.43f;
    private static final float SHADOW_SHARE = 0.21f;
    private static final int MAX_ALPHA = 255;

    public UiHudPreferences {
        if (!valid(scale, panelOpacity, backdropStrength)) {
            throw new IllegalArgumentException("Invalid HUD preferences");
        }
    }

    /** Compatibility for existing glass styles and old linked-opacity preferences. */
    public UiHudPreferences(float scale, float panelOpacity) {
        this(scale, panelOpacity, panelOpacity);
    }

    public static Result<UiHudPreferences, UiError> create(float scale, float panelOpacity) {
        return create(scale, panelOpacity, panelOpacity);
    }

    public static Result<UiHudPreferences, UiError> create(float scale, float panelOpacity, float backdropStrength) {
        return valid(scale, panelOpacity, backdropStrength)
                ? ok(new UiHudPreferences(scale, panelOpacity, backdropStrength))
                : err(UiError.INVALID_HUD_PREFERENCES);
    }

    private static boolean valid(float scale, float opacity, float strength) {
        return inRange(scale, MIN_SCALE, MAX_SCALE) && inRange(opacity, MIN_OPACITY, MAX_OPACITY)
                && inRange(strength, MIN_OPACITY, MAX_OPACITY);
    }

    /** Older files used panel opacity as the backdrop blend; retain that appearance on migration. */
    public static UiHudPreferences fromProperties(Properties properties) {
        requireNonNull(properties);
        float opacity = read(properties, OPACITY_KEY, DEFAULT.panelOpacity(), MIN_OPACITY, MAX_OPACITY);
        return new UiHudPreferences(read(properties, SCALE_KEY, DEFAULT.scale(), MIN_SCALE, MAX_SCALE),
                opacity, read(properties, BACKDROP_KEY, opacity, MIN_OPACITY, MAX_OPACITY));
    }

    public Properties toProperties() {
        var properties = new Properties();
        properties.setProperty(SCALE_KEY, Float.toString(scale));
        properties.setProperty(OPACITY_KEY, Float.toString(panelOpacity));
        properties.setProperty(BACKDROP_KEY, Float.toString(backdropStrength));
        return properties;
    }

    /** Blend of filtered scene against the original world, not the shader radius. */
    public int backdropAlpha() {
        return Math.round(backdropStrength * MAX_ALPHA);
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
