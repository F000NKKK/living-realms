package io.github.f000nkkk.livingrealms.platform.ui.theme;

import java.util.Properties;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiHudPreferencesTest {

    @Test
    void defaultsRoundTripAndPreserveCompactGlass() {
        var defaults = UiHudPreferences.DEFAULT;
        assertEquals(0.5f, defaults.scale());
        assertEquals(0.22f, defaults.panelOpacity());
        assertEquals(0.22f, defaults.backdropStrength());
        assertEquals(56, defaults.backdropAlpha());
        assertEquals(24, defaults.tintAlpha());
        assertEquals(35, defaults.surfaceAlpha());
        assertEquals(12, defaults.shadowAlpha());
        assertEquals(defaults, UiHudPreferences.fromProperties(new Properties()));
        assertEquals(defaults, UiHudPreferences.fromProperties(defaults.toProperties()));
    }

    @Test
    void validSettingsRoundTripIndependently() {
        var properties = new Properties();
        properties.setProperty(UiHudPreferences.SCALE_KEY, " 0.75 ");
        properties.setProperty(UiHudPreferences.OPACITY_KEY, "0.4");
        var expected = new UiHudPreferences(0.75f, 0.4f);
        assertEquals(expected, UiHudPreferences.fromProperties(properties));
        assertEquals(expected, UiHudPreferences.fromProperties(expected.toProperties()));
    }

    @Test
    void invalidValuesFallBackIndependently() {
        var properties = new Properties();
        for (String invalid : new String[]{"", "bad", "NaN", "Infinity", "-Infinity", "-1", "2"}) {
            properties.setProperty(UiHudPreferences.SCALE_KEY, invalid);
            properties.setProperty(UiHudPreferences.OPACITY_KEY, "0.7");
            assertEquals(new UiHudPreferences(0.5f, 0.7f), UiHudPreferences.fromProperties(properties));
            properties.setProperty(UiHudPreferences.SCALE_KEY, "0.75");
            properties.setProperty(UiHudPreferences.OPACITY_KEY, invalid);
            assertEquals(new UiHudPreferences(0.75f, 0.22f), UiHudPreferences.fromProperties(properties));
        }
        assertThrows(NullPointerException.class, () -> UiHudPreferences.fromProperties(null));
    }

    @Test
    void validatesConstructionAndOpacityExtremes() {
        assertThrows(IllegalArgumentException.class, () -> new UiHudPreferences(0.24f, 0.2f));
        assertThrows(IllegalArgumentException.class, () -> new UiHudPreferences(1.01f, 0.2f));
        assertThrows(IllegalArgumentException.class, () -> new UiHudPreferences(0.5f, -0.01f));
        assertThrows(IllegalArgumentException.class, () -> new UiHudPreferences(0.5f, 1.01f));
        assertThrows(IllegalArgumentException.class, () -> new UiHudPreferences(Float.NaN, 0.2f));
        assertThrows(IllegalArgumentException.class, () -> new UiHudPreferences(0.5f, Float.NaN));
        var clear = new UiHudPreferences(UiHudPreferences.MIN_SCALE, 0.0f);
        assertEquals(0, clear.tintAlpha());
        assertEquals(0, clear.surfaceAlpha());
        assertEquals(0, clear.shadowAlpha());
        var opaque = new UiHudPreferences(UiHudPreferences.MAX_SCALE, 1.0f);
        assertEquals(255, opaque.surfaceAlpha());
        assertTrue(opaque.tintAlpha() > 0);
        assertTrue(opaque.shadowAlpha() > 0);
        assertEquals(clear, UiHudPreferences.fromProperties(clear.toProperties()));
        assertEquals(opaque, UiHudPreferences.fromProperties(opaque.toProperties()));
    }

    @Test
    void externalPreferencesReturnTypedFailures() {
        assertTrue(UiHudPreferences.create(0.24f, 0.2f).isErr());
        assertTrue(UiHudPreferences.create(1.01f, 0.2f).isErr());
        assertTrue(UiHudPreferences.create(0.5f, -0.01f).isErr());
        assertTrue(UiHudPreferences.create(0.5f, 1.01f).isErr());
        assertTrue(UiHudPreferences.create(Float.NaN, 0.2f).isErr());
        assertTrue(UiHudPreferences.create(0.5f, Float.NaN).isErr());
        assertTrue(UiHudPreferences.create(0.5f, 0.22f).isOkAnd(UiHudPreferences.DEFAULT::equals));
    }

    @Test
    void backdropStrengthIsIndependentAndOldFilesPreserveTheirAppearance() {
        var properties = new Properties();
        properties.setProperty(UiHudPreferences.OPACITY_KEY, "0.37");
        assertEquals(0.37f, UiHudPreferences.fromProperties(properties).backdropStrength());
        properties.setProperty(UiHudPreferences.BACKDROP_KEY, "0.91");
        var independent = new UiHudPreferences(0.5f, 0.37f, 0.91f);
        assertEquals(independent, UiHudPreferences.fromProperties(properties));
        assertEquals(independent, UiHudPreferences.fromProperties(independent.toProperties()));
        properties.setProperty(UiHudPreferences.OPACITY_KEY, "bad");
        assertEquals(new UiHudPreferences(0.5f, 0.22f, 0.91f), UiHudPreferences.fromProperties(properties));
        properties.setProperty(UiHudPreferences.OPACITY_KEY, "0.37");
        for (String invalid : new String[]{"", "bad", "NaN", "Infinity", "-Infinity", "-1", "2"}) {
            properties.setProperty(UiHudPreferences.BACKDROP_KEY, invalid);
            assertEquals(new UiHudPreferences(0.5f, 0.37f, 0.37f), UiHudPreferences.fromProperties(properties));
        }
        for (float invalid : new float[]{-.01f, 1.01f, Float.NaN, Float.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> new UiHudPreferences(.5f, .22f, invalid));
            assertTrue(UiHudPreferences.create(.5f, .22f, invalid).isErr());
        }
        var noBlur = new UiHudPreferences(.5f, .37f, 0f);
        var fullBlur = new UiHudPreferences(.5f, .37f, 1f);
        assertEquals(0, noBlur.backdropAlpha());
        assertEquals(255, fullBlur.backdropAlpha());
        assertEquals(noBlur.tintAlpha(), fullBlur.tintAlpha());
        assertEquals(noBlur.surfaceAlpha(), fullBlur.surfaceAlpha());
        assertEquals(noBlur.shadowAlpha(), fullBlur.shadowAlpha());
        assertTrue(UiHudPreferences.create(.5f, .37f, 1f).isOkAnd(fullBlur::equals));
        assertEquals(255, new UiHudPreferences(.5f, 0f, 1f).backdropAlpha());
        for (int step=0; step<=100; step++) {
            float strength = step / 100f;
            assertEquals(Math.round(strength*255), new UiHudPreferences(.5f,.22f,strength).backdropAlpha());
        }
    }

    @Test
    void compositeOpacityTracksRequestedValueWithinQuantization() {
        for (int step = 0; step <= 100; step++) {
            float requested = step / 100.0f;
            var preferences = new UiHudPreferences(0.5f, requested);
            double tint = preferences.tintAlpha() / 255.0;
            double surface = preferences.surfaceAlpha() / 255.0;
            assertEquals(requested, tint + (1.0 - tint) * surface, 1.0 / 255.0);
        }
    }
}
