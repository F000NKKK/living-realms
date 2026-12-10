package io.github.f000nkkk.livingrealms.platform.render;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.render.CitizenIdleGaze.*;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenIdleGazeTest {
    @Test
    void easesInHoldsThenReturnsAndAlternatesDirection() {
        assertEquals(0, yaw(0, 0, 0, 0, 0, 0));
        assertEquals(4.5F, yaw(TURN_TICKS / 2, 0, 0, 0, 0, 0));
        assertEquals(9F, yaw(TURN_TICKS, 0, 0, 0, 0, 0));
        assertEquals(9F, yaw(TURN_TICKS + HOLD_TICKS, 0, 0, 0, 0, 0));
        assertEquals(4.5F, yaw(GESTURE_TICKS - TURN_TICKS / 2, 0, 0, 0, 0, 0));
        assertEquals(0, yaw(GESTURE_TICKS, 0, 0, 0, 0, 0));
        assertEquals(-9F, yaw(MIN_PERIOD + TURN_TICKS, 0, 0, 0, 0, 0));
    }

    @Test
    void movementAuthoredLookAndDistanceFadeTheIdleEffect() {
        int tick = TURN_TICKS;
        assertEquals(4.5F, yaw(tick, 0, 0, 0.06F, 0, 0));
        assertEquals(4.5F, yaw(tick, 0, 0, 0, 9, 0));
        assertEquals(4.5F, yaw(tick, 0, 0, 0, 0, 200));
        assertEquals(0, yaw(tick, 0, 0, 0.12F, 0, 0));
        assertEquals(0, yaw(tick, 0, 0, 0, -18, 0));
        assertEquals(0, yaw(tick, 0, 0, 0, 0, 256));
    }

    @Test
    void subTickIsContinuousAndBadInputIsNeutral() {
        int tick = TURN_TICKS / 2;
        assertTrue(yaw(tick, 0.5F, 0, 0, 0, 0) > yaw(tick, 0, 0, 0, 0, 0));
        assertEquals(yaw(tick + 1, 0, 0, 0, 0, 0), yaw(tick, 1, 0, 0, 0, 0));
        assertEquals(0, yaw(-1, 0, 0, 0, 0, 0));
        assertEquals(0, yaw(tick, Float.NaN, 0, 0, 0, 0));
        assertEquals(0, yaw(tick, 0, 0, Float.POSITIVE_INFINITY, 0, 0));
        assertEquals(0, yaw(tick, 0, 0, 0, Float.NEGATIVE_INFINITY, 0));
        assertEquals(0, yaw(tick, 0, 0, 0, 0, Double.NaN));
        assertEquals(0, yaw(tick, 0, 0, 0, 0, -1));
        assertTrue(Float.isFinite(yaw(Integer.MAX_VALUE, 0.5F, -1, 0, 0, 0)));
    }
}
