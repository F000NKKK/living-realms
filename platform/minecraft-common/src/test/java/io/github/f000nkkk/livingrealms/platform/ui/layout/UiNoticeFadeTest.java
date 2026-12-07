package io.github.f000nkkk.livingrealms.platform.ui.layout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

final class UiNoticeFadeTest {
    @Test
    void exactBoundariesAndMidpoints() {
        long duration = UiNoticeFade.DURATION_NANOS;
        long in = UiNoticeFade.FADE_IN_NANOS;
        long out = UiNoticeFade.FADE_OUT_NANOS;
        assertEquals(0, UiNoticeFade.alpha(Long.MIN_VALUE));
        assertEquals(0, UiNoticeFade.alpha(-1));
        assertEquals(0, UiNoticeFade.alpha(0));
        assertEquals(0, UiNoticeFade.alpha(1));
        assertEquals(127, UiNoticeFade.alpha(in / 2));
        assertEquals(254, UiNoticeFade.alpha(in - 1));
        assertEquals(255, UiNoticeFade.alpha(in));
        assertEquals(255, UiNoticeFade.alpha(in + 1));
        assertEquals(255, UiNoticeFade.alpha(duration - out - 1));
        assertEquals(255, UiNoticeFade.alpha(duration - out));
        assertEquals(254, UiNoticeFade.alpha(duration - out + 1));
        assertEquals(127, UiNoticeFade.alpha(duration - out / 2));
        assertEquals(0, UiNoticeFade.alpha(duration - 1));
        assertEquals(0, UiNoticeFade.alpha(duration));
        assertEquals(0, UiNoticeFade.alpha(duration + 1));
        assertEquals(0, UiNoticeFade.alpha(Long.MAX_VALUE));
    }

    @Test
    void boundedAndMonotoneWithinEachTransition() {
        int last = 0;
        for (long step = 0; step <= 100; step++) {
            int alpha = UiNoticeFade.alpha(UiNoticeFade.FADE_IN_NANOS * step / 100);
            assertTrue(alpha >= last && alpha <= 255);
            last = alpha;
        }
        for (long step = 0; step <= 100; step++) {
            int alpha = UiNoticeFade.alpha(UiNoticeFade.DURATION_NANOS - UiNoticeFade.FADE_OUT_NANOS
                    + UiNoticeFade.FADE_OUT_NANOS * step / 100);
            assertTrue(alpha <= last && alpha >= 0);
            last = alpha;
        }
    }
}
