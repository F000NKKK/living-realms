package io.github.f000nkkk.livingrealms.platform.ui.layout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class UiPeripheralHudLayoutCacheTest {
    @Test
    void unchangedFramesReuseLayoutAndEveryInputInvalidates() {
        var cache = new UiPeripheralHudLayoutCache();
        var initial = cache.resolve(600, 400, 12, 3, 5, 8, 0);
        for (int frame = 0; frame < 1000; frame++) {
            assertSame(initial, cache.resolve(600, 400, 12, 3, 5, 8, 0));
        }
        int[][] changed = {{601,400,12,3,5,8,0}, {600,401,12,3,5,8,0},
                {600,400,13,3,5,8,0}, {600,400,12,4,5,8,0},
                {600,400,12,3,6,8,0}, {600,400,12,3,5,9,0}, {600,400,12,3,5,8,54}};
        for (var input : changed) {
            var baseline = cache.resolve(600, 400, 12, 3, 5, 8, 0);
            var next = cache.resolve(input[0],input[1],input[2],input[3],input[4],input[5],input[6]);
            assertNotSame(baseline, next);
            assertEquals(UiPeripheralHudLayout.calculate(input[0],input[1],input[2],input[3],input[4],input[5],input[6]), next);
            assertSame(next, cache.resolve(input[0],input[1],input[2],input[3],input[4],input[5],input[6]));
        }
    }

    @Test
    void invalidTrustedGeometryDoesNotCorruptCache() {
        var cache = new UiPeripheralHudLayoutCache();
        var baseline = cache.resolve(600, 400, 12, 3, 5, 8, 0);
        assertThrows(IllegalArgumentException.class, () -> cache.resolve(600, 400, 0, 3, 5, 8, 0));
        assertSame(baseline, cache.resolve(600, 400, 12, 3, 5, 8, 0));
    }
}
