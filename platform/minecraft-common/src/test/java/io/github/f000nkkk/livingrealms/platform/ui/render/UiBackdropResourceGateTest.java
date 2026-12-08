package io.github.f000nkkk.livingrealms.platform.ui.render;

import java.util.concurrent.atomic.AtomicReference;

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
    void refusesStaleGenerationBeforeValidationAndDuringValidation() {
        var gate = new UiBackdropResourceGate();
        var first = new Object();
        var next = new Object();
        var live = new AtomicReference<>(first);

        assertFalse(gate.admitCurrent(next, () -> { throw new AssertionError(); }, live::get));
        assertFalse(gate.matches(next));
        assertFalse(gate.admitCurrent(first, () -> {
            live.set(null);
            return true;
        }, live::get));
        assertFalse(gate.admitCurrent(first, () -> { throw new AssertionError(); }, live::get));
        assertFalse(gate.admitCurrent(null, () -> { throw new AssertionError(); }, live::get));
        assertFalse(gate.matches(first));

        live.set(next);
        assertTrue(gate.admitCurrent(next, () -> true, live::get));
        assertTrue(gate.admitCurrent(next, () -> { throw new AssertionError(); }, live::get));
        assertThrows(NullPointerException.class, () -> gate.admitCurrent(next, null, live::get));
        assertThrows(NullPointerException.class, () -> gate.admitCurrent(next, () -> true, null));
    }

    @Test
    void rejectedPackStaysRejectedUntilAnotherCurrentGeneration() {
        var gate = new UiBackdropResourceGate();
        var rejected = new Object();
        var restored = new Object();
        var live = new AtomicReference<>(rejected);
        assertFalse(gate.admitCurrent(rejected, () -> false, live::get));
        assertFalse(gate.admitCurrent(rejected, () -> { throw new AssertionError(); }, live::get));
        live.set(restored);
        assertFalse(gate.admitCurrent(rejected, () -> { throw new AssertionError(); }, live::get));
        assertTrue(gate.admitCurrent(restored, () -> true, live::get));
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
