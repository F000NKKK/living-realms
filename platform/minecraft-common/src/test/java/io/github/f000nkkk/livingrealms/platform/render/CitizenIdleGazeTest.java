package io.github.f000nkkk.livingrealms.platform.render;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.platform.render.CitizenIdleGaze.*;
import static org.junit.jupiter.api.Assertions.*;

final class CitizenIdleGazeTest {
    @Test
    void gazeSelectsBothDirectionsAndRestoresNeutralAtTheHeadTurnBoundary() {
        assertEquals(CitizenIdleGaze.Eyes.CENTER, CitizenIdleGaze.eyes(0));
        assertEquals(CitizenIdleGaze.Eyes.CENTER, CitizenIdleGaze.eyes(Math.nextDown(5F)));
        assertEquals(CitizenIdleGaze.Eyes.CENTER, CitizenIdleGaze.eyes(Math.nextUp(-5F)));
        assertEquals(CitizenIdleGaze.Eyes.LEFT, CitizenIdleGaze.eyes(5F));
        assertEquals(CitizenIdleGaze.Eyes.RIGHT, CitizenIdleGaze.eyes(-5F));
        assertEquals(CitizenIdleGaze.Eyes.CENTER, CitizenIdleGaze.eyes(Float.NaN));
        assertEquals(CitizenIdleGaze.Eyes.CENTER, CitizenIdleGaze.eyes(Float.POSITIVE_INFINITY));
    }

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

    @Test
    void pitchFollowsTheSameEaseAndDoesNotReverseWithLateralDirection() {
        assertEquals(0F, pitch(0F, 0F, 0));
        assertEquals(1F, pitch(7F, 0F, 0));
        assertEquals(2F, pitch(14F, 0F, 0));
        assertEquals(2F, pitch(-14F, 0F, 0));
        assertEquals(2F, pitch(100F, 0F, 0));
        assertEquals(1F, pitch(14F, -6F, 0));
        assertEquals(0F, pitch(14F, 12F, 0));
        assertEquals(0F, pitch(14F, -12F, 0));
        assertEquals(0F, pitch(Float.NaN, 0F, 0));
        assertEquals(0F, pitch(14F, Float.POSITIVE_INFINITY, 0));
    }

    @Test
    void inclinationIsIdentityBoundedAndFadesWithTheLateralGesture() {
        boolean looksUp = false;
        boolean looksDown = false;
        for (int id = -32; id <= 32; id++) {
            float angle = pitch(14F, 0F, id);
            assertTrue(Math.abs(angle) >= 2F && Math.abs(angle) <= 4F);
            assertEquals(angle, pitch(14F, 0F, id));
            looksUp |= angle < 0F;
            looksDown |= angle > 0F;
            assertEquals(0F, pitch(yaw(TURN_TICKS, 0, id, 0, 0, 256), 0F, id));
            assertEquals(0F, pitch(yaw(TURN_TICKS, 0, id, 0.12F, 0, 0), 0F, id));
        }
        assertTrue(looksUp && looksDown);
    }
}
