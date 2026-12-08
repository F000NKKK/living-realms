package io.github.f000nkkk.livingrealms.platform.ui;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class ClientDeliveryWatermarkTest {
    @Test
    void admitsOnlyStrictlyIncreasingPositiveSequencesUntilConnectionReset() {
        var gate = new ClientDeliveryWatermark();
        assertFalse(gate.accept(Long.MIN_VALUE));
        assertFalse(gate.accept(0));
        assertTrue(gate.accept(1));
        assertFalse(gate.accept(1));
        assertTrue(gate.accept(10));
        assertFalse(gate.accept(9));
        assertFalse(gate.accept(10));
        assertTrue(gate.accept(Long.MAX_VALUE));
        assertFalse(gate.accept(Long.MAX_VALUE));
        assertFalse(gate.accept(1));
        gate.reset();
        assertFalse(gate.accept(0));
        assertTrue(gate.accept(1));
        assertTrue(gate.accept(2));
    }
}
