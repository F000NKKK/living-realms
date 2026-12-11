package io.github.f000nkkk.livingrealms.platform.render;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class CitizenEyeLightTest {
    private static final UUID FIRST = new UUID(6, 1);

    @Test
    void adaptsOverTimeAndDoesNotFlickerInTheDeadband() {
        var eyes = new CitizenEyeLight();
        assertFalse(eyes.dilated(FIRST, 0, () -> 14));
        assertFalse(eyes.dilated(FIRST, 1, () -> 4));
        for (int tick = 2; tick < 30; tick++) eyes.dilated(FIRST, tick, () -> 4);
        assertTrue(eyes.dilated(FIRST, 30, () -> 4));
        for (int tick = 31; tick < 60; tick++) assertTrue(eyes.dilated(FIRST, tick, () -> 7));
        assertTrue(eyes.dilated(FIRST, 60, () -> 14));
        for (int tick = 61; tick < 90; tick++) eyes.dilated(FIRST, tick, () -> 14);
        assertFalse(eyes.dilated(FIRST, 90, () -> 14));
        for (int tick = 91; tick < 120; tick++) assertFalse(eyes.dilated(FIRST, tick, () -> 8));
    }

    @Test
    void samplingIsBoundedPerTickAndStartsFreshForARecreatedEntityOrWorld() {
        var eyes = new CitizenEyeLight();
        var reads = new AtomicInteger();
        assertTrue(eyes.dilated(FIRST, 20, reads::getAndIncrement));
        assertTrue(eyes.dilated(FIRST, 20, reads::getAndIncrement));
        assertEquals(1, reads.get());
        assertFalse(eyes.dilated(FIRST, 1, () -> 15));
        eyes.clear();
        assertTrue(eyes.dilated(FIRST, 1, () -> 0));
        for (int index = 2; index <= 129; index++) {
            assertFalse(eyes.dilated(new UUID(6, index), 1, () -> 15));
        }
        assertFalse(eyes.dilated(FIRST, 1, () -> 15));
    }
}
