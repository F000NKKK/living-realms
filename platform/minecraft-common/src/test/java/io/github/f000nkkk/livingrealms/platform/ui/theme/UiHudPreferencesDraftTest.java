package io.github.f000nkkk.livingrealms.platform.ui.theme;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class UiHudPreferencesDraftTest {
    @Test
    void previewsIndependentEditsWithoutChangingOriginal() {
        var initial = UiHudPreferences.DEFAULT;
        var draft = new UiHudPreferencesDraft(initial);
        assertEquals(initial, draft.preview());
        draft.scale().step(15);
        assertEquals(new UiHudPreferences(0.65f, 0.22f), draft.preview());
        draft.opacity().step(-12);
        assertEquals(new UiHudPreferences(0.65f, 0.1f, 0.22f), draft.preview());
        draft.backdrop().step(63);
        assertEquals(new UiHudPreferences(0.65f, 0.1f, 0.85f), draft.preview());
        assertEquals(initial, draft.original());
        draft.scale().step(-15);
        draft.opacity().step(12);
        draft.backdrop().step(-63);
        assertEquals(initial, draft.preview());
    }

    @Test
    void resetUsesExactDefaultsWithoutChangingOriginalEvenAtEqualRoundedValues() {
        var initial = new UiHudPreferences(0.503f, 0.226f, 0.804f);
        var draft = new UiHudPreferencesDraft(initial);
        draft.resetDefaults();
        assertEquals(UiHudPreferences.DEFAULT, draft.preview());
        assertEquals(initial, draft.original());
        draft.scale().step(1);
        assertEquals(new UiHudPreferences(0.51f, 0.22f), draft.preview());
        draft.resetDefaults();
        assertEquals(UiHudPreferences.DEFAULT, draft.preview());
    }

    @Test
    void unchangedFieldsPreserveExactLoadedPrecision() {
        var initial = new UiHudPreferences(0.503f, 0.226f, 0.804f);
        var draft = new UiHudPreferencesDraft(initial);
        assertEquals(initial, draft.preview());
        draft.scale().step(1);
        assertEquals(new UiHudPreferences(0.51f, 0.226f, 0.804f), draft.preview());
        draft.opacity().step(1);
        assertEquals(new UiHudPreferences(0.51f, 0.24f, 0.804f), draft.preview());
        draft.backdrop().step(1);
        assertEquals(new UiHudPreferences(0.51f, 0.24f, 0.81f), draft.preview());
        draft.backdrop().step(-1);
        assertEquals(new UiHudPreferences(0.51f, 0.24f, 0.804f), draft.preview());
        assertThrows(NullPointerException.class, () -> new UiHudPreferencesDraft(null));
    }
}
