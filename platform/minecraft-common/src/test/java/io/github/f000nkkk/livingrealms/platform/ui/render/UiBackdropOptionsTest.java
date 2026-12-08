package io.github.f000nkkk.livingrealms.platform.ui.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiBackdropOptionsTest {
    @Test
    void normalModeDefaultsToBottomUpSceneSampling() {
        var options = UiBackdropOptions.fromProperties(null, null);
        assertTrue(options.enabled());
        assertTrue(options.flipV());
        assertEquals(1f, options.textureV(0f));
        assertEquals(.75f, options.textureV(.25f));
        assertEquals(.5f, options.textureV(.5f));
        assertEquals(.25f, options.textureV(.75f));
        assertEquals(0f, options.textureV(1f));
        assertEquals(1.25f, options.textureV(-.25f));
        assertEquals(-.25f, options.textureV(1.25f));
    }

    @Test
    void diagnosticsCanDisableOrOverrideOrientationIndependently() {
        var disabled = UiBackdropOptions.fromProperties("TRUE", null);
        assertFalse(disabled.enabled());
        assertTrue(disabled.flipV());
        var direct = UiBackdropOptions.fromProperties("false", "FALSE");
        assertTrue(direct.enabled());
        assertFalse(direct.flipV());
        assertEquals(0f, direct.textureV(0f));
        assertEquals(.25f, direct.textureV(.25f));
        assertEquals(1f, direct.textureV(1f));
        assertEquals(1.25f, direct.textureV(1.25f));
        assertFalse(UiBackdropOptions.fromProperties("true", "false").enabled());
        assertFalse(UiBackdropOptions.fromProperties("true", "false").flipV());
        assertTrue(UiBackdropOptions.fromProperties("invalid", "invalid").enabled());
        assertTrue(UiBackdropOptions.fromProperties("invalid", "invalid").flipV());
        assertTrue(UiBackdropOptions.fromProperties(null, "true").flipV());
    }
}
