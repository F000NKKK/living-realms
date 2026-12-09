package io.github.f000nkkk.livingrealms.platform.spatial;

import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class SurveyFrameHandoffTest {

    @Test
    void fallbackUntilObservedThenMultipleFramesReadLatestTick() {
        var handoff = new SurveyFrameHandoff<String>();
        var connection = new Object();
        var world = new Object();
        assertFalse(handoff.publish(connection, world, "fallback"));
        assertEquals(none(), handoff.observe(connection, world));
        assertTrue(handoff.publish(connection, world, "first"));
        assertEquals(some("first"), handoff.observe(connection, world));
        assertEquals(some("first"), handoff.observe(connection, world));
        handoff.clearSource();
        assertEquals(none(), handoff.observe(connection, world));
        assertTrue(handoff.publish(connection, world, "second"));
        assertTrue(handoff.publish(connection, world, "latest"));
        assertEquals(some("latest"), handoff.observe(connection, world));
    }

    @Test
    void missingFramesRestoreFallbackAndResumeOnlyAfterFreshObservation() {
        var handoff = new SurveyFrameHandoff<Integer>();
        var connection = new Object();
        var world = new Object();
        assertTrue(handoff.observe(connection, world).isNone());
        for (int i = 0; i < SurveyFrameHandoff.MAX_TICKS_WITHOUT_FRAME; i++) {
            assertTrue(handoff.publish(connection, world, i));
        }
        assertFalse(handoff.publish(connection, world, 100));
        assertFalse(handoff.publish(connection, world, 101));
        // No previously submitted tick fallback is emitted a second time on recovery.
        assertTrue(handoff.observe(connection, world).isNone());
        assertTrue(handoff.publish(connection, world, 102));
        assertEquals(some(102), handoff.observe(connection, world));
        for (int i = 0; i < 10; i++) {
            assertTrue(handoff.publish(connection, world, i));
            assertEquals(some(i), handoff.observe(connection, world));
        }
    }

    @Test
    void scopeUsesIdentityForBothDirectionsAndResetRetiresSource() {
        var handoff = new SurveyFrameHandoff<String>();
        var a = new String("connection");
        var b = new String("connection");
        var x = new String("world");
        var y = new String("world");
        assertEquals(a, b);
        assertEquals(x, y);
        handoff.observe(a, x);
        assertTrue(handoff.publish(a, x, "old"));
        assertTrue(handoff.observe(a, y).isNone());
        assertTrue(handoff.publish(a, y, "new world"));
        assertTrue(handoff.observe(b, y).isNone());
        assertTrue(handoff.publish(b, y, "new connection"));
        assertFalse(handoff.publish(b, x, "wrong world"));
        assertTrue(handoff.observe(b, x).isNone());
        assertTrue(handoff.publish(b, x, "another world"));
        assertFalse(handoff.publish(a, x, "wrong connection"));
        assertTrue(handoff.observe(a, x).isNone());
        assertTrue(handoff.publish(a, x, "active"));
        handoff.reset();
        assertFalse(handoff.publish(a, x, "fallback"));
        assertTrue(handoff.observe(a, x).isNone());
    }

    @Test
    void nullArgumentsDoNotReplaceLivePublication() {
        var handoff = new SurveyFrameHandoff<String>();
        var connection = new Object();
        var world = new Object();
        handoff.observe(connection, world);
        assertTrue(handoff.publish(connection, world, "live"));
        assertThrows(NullPointerException.class, () -> handoff.publish(null, world, "bad"));
        assertThrows(NullPointerException.class, () -> handoff.publish(connection, null, "bad"));
        assertThrows(NullPointerException.class, () -> handoff.publish(connection, world, null));
        assertThrows(NullPointerException.class, () -> handoff.observe(null, world));
        assertThrows(NullPointerException.class, () -> handoff.observe(connection, null));
        assertEquals(some("live"), handoff.observe(connection, world));
    }
}
