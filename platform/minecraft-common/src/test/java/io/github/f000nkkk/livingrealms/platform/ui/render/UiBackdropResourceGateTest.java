package io.github.f000nkkk.livingrealms.platform.ui.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiBackdropResourceGateTest {
    @Test
    void requiresCompletedReloadAndCachesBothVerdictsByIdentity() {
        var gate = new UiBackdropResourceGate();
        var first = new String("generation");
        var second = new String("generation");
        assertFalse(gate.matches(null));
        assertFalse(gate.matches(first));
        assertFalse(gate.admit(null, () -> { throw new AssertionError(); }));
        assertTrue(gate.admit(first, () -> true));
        assertTrue(gate.matches(first));
        assertFalse(gate.matches(second));
        assertTrue(gate.admit(first, () -> { throw new AssertionError(); }));
        assertFalse(gate.admit(second, () -> false));
        assertTrue(gate.matches(second));
        assertFalse(gate.admit(second, () -> { throw new AssertionError(); }));
        assertFalse(gate.admit(null, () -> { throw new AssertionError(); }));
        assertFalse(gate.matches(second));
        assertTrue(gate.admit(second, () -> true));
    }

    @Test
    void unsuccessfulValidationDoesNotPublishNewGeneration() {
        var gate = new UiBackdropResourceGate();
        var first = new Object();
        var next = new Object();
        assertTrue(gate.admit(first, () -> true));
        assertThrows(IllegalStateException.class, () -> gate.admit(next, () -> {
            throw new IllegalStateException("fixture");
        }));
        assertTrue(gate.matches(first));
        assertFalse(gate.matches(next));
        assertFalse(gate.admit(next, () -> false));
        assertThrows(NullPointerException.class, () -> gate.admit(next, null));
    }
}
