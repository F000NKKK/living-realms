package io.github.f000nkkk.livingrealms.platform.ui.render;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiBackdropPlanTest {
    @Test
    void exactBytesAndRoundedHalfResolution() {
        var odd = UiBackdropPlan.fit(3, 5).toOptional().orElseThrow();
        assertEquals(2, odd.filterWidth());
        assertEquals(3, odd.filterHeight());
        assertEquals(108, odd.bytes());
        var hd = new UiBackdropPlan(1920, 1080);
        assertEquals(960, hd.filterWidth());
        assertEquals(540, hd.filterHeight());
        assertEquals(12_441_600L, hd.bytes());
        var uhd = new UiBackdropPlan(3840, 2160);
        assertEquals(49_766_400L, uhd.bytes());
        assertEquals(12, new UiBackdropPlan(1, 1).bytes());
        assertTrue(UiBackdropPlan.fit(8192, 1).isSome());
        assertTrue(UiBackdropPlan.fit(1, 8192).isSome());
    }

    @Test
    void invalidAndOversizedWindowFallsBackWithoutOverflow() {
        for (int[] size : new int[][]{{0,1},{1,0},{-1,1},{1,-1},{8193,1},{1,8193},
                {8192,8192},{Integer.MAX_VALUE,Integer.MAX_VALUE},{7680,4320}}) {
            assertTrue(UiBackdropPlan.fit(size[0], size[1]).isNone());
            assertThrows(IllegalArgumentException.class, () -> new UiBackdropPlan(size[0], size[1]));
        }
        assertTrue(UiBackdropPlan.fit(4096, 2730).isSome());
        assertTrue(UiBackdropPlan.fit(4096, 2731).isNone());
    }
}
