package io.github.f000nkkk.livingrealms.platform.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiRequestOriginTest {
    @Test
    void requiresExactLiveOriginBeforeDispatch() {
        var old = new String("connection");
        var replacement = new String("connection");
        assertFalse(UiRequestOrigin.admits(null, null, () -> { throw new AssertionError(); }));
        assertFalse(UiRequestOrigin.admits(old, null, () -> { throw new AssertionError(); }));
        assertFalse(UiRequestOrigin.admits(null, replacement, () -> { throw new AssertionError(); }));
        assertFalse(UiRequestOrigin.admits(old, replacement, () -> { throw new AssertionError(); }));
        assertFalse(UiRequestOrigin.admits(replacement, replacement, () -> false));
        assertTrue(UiRequestOrigin.admits(replacement, replacement, () -> true));
        assertThrows(NullPointerException.class, () -> UiRequestOrigin.admits(old, old, null));
    }
}
