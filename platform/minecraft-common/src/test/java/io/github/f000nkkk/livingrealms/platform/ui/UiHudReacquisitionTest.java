package io.github.f000nkkk.livingrealms.platform.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiHudReacquisitionTest {

    @Test
    void hotbarReturnWaitsForConsecutiveEligibleTicks() {
        var gate = new UiHudReacquisition(3, 4);
        assertFalse(gate.readyToOpen(true));
        assertFalse(gate.readyToOpen(true));
        assertFalse(gate.readyToOpen(false));
        assertFalse(gate.readyToOpen(true));
        assertFalse(gate.readyToOpen(true));
        assertTrue(gate.readyToOpen(true));
        assertTrue(gate.readyToOpen(true));
        gate.reset();
        assertFalse(gate.readyToOpen(true));
        assertFalse(gate.readyToOpen(true));
        assertTrue(gate.readyToOpen(true));
    }

    @Test
    void abandonsOnlyConsecutivelyMissingHudSnapshots() {
        var gate = new UiHudReacquisition(2, 3);
        assertFalse(gate.shouldReopen(true, true));
        assertFalse(gate.shouldReopen(true, true));
        assertFalse(gate.shouldReopen(true, false));
        assertFalse(gate.shouldReopen(true, true));
        assertFalse(gate.shouldReopen(true, true));
        assertFalse(gate.shouldReopen(false, true));
        assertFalse(gate.shouldReopen(true, true));
        assertFalse(gate.shouldReopen(true, true));
        assertTrue(gate.shouldReopen(true, true));
        assertTrue(gate.shouldReopen(true, true));
        gate.reset();
        assertFalse(gate.shouldReopen(true, true));
    }

    @Test
    void validatesLimitsAndSingleTickThreshold() {
        assertThrows(IllegalArgumentException.class, () -> new UiHudReacquisition(0, 1));
        assertThrows(IllegalArgumentException.class, () -> new UiHudReacquisition(1, 0));
        assertThrows(IllegalArgumentException.class, () -> new UiHudReacquisition(-1, 1));
        assertThrows(IllegalArgumentException.class, () -> new UiHudReacquisition(1, -1));
        var gate = new UiHudReacquisition(1, 1);
        assertTrue(gate.readyToOpen(true));
        assertTrue(gate.shouldReopen(true, true));
        assertFalse(gate.readyToOpen(false));
        assertFalse(gate.shouldReopen(false, false));
    }
}
