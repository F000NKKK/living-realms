package io.github.f000nkkk.livingrealms.platform.ui.layout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiRoundedSpansTest {
    @Test
    void everySpanIsDisjointAndMatchesSharedCornerCoverage() {
        for (int width = 1; width <= 24; width++) {
            for (int height = 1; height <= 24; height++) {
                for (int requested = 0; requested <= 12; requested++) {
                    int radius = Math.min(requested, Math.min(width, height) / 2);
                    var pixels = new int[height][width];
                    int color = 0xAF337799;
                    UiRoundedSpans.emit(3, -5, width, height, requested, color, (l,t,r,b,argb) -> {
                        assertTrue(l >= 3 && r <= 3 + widthFor(pixels));
                        assertTrue(t >= -5 && b <= -5 + pixels.length);
                        assertTrue(l < r && t < b);
                        for (int y = t; y < b; y++) {
                            for (int x = l; x < r; x++) {
                                assertEquals(0, pixels[y+5][x-3]);
                                pixels[y+5][x-3] = argb;
                            }
                        }
                    });
                    for (int y = 0; y < height; y++) {
                        for (int x = 0; x < width; x++) {
                            int dx = Math.min(x, width - x - 1);
                            int dy = Math.min(y, height - y - 1);
                            int expected = color;
                            if (dx < radius && dy < radius) {
                                if (radius <= UiCornerCoverage.MAX_RADIUS) {
                                    int samples = UiCornerCoverage.samples(UiCornerCoverage.row(radius,dy),dx);
                                    expected = samples == 0 ? 0 : UiCornerCoverage.color(color,samples);
                                } else {
                                    expected = dx < UiRoundedRect.cornerInset(radius,dy) ? 0 : color;
                                }
                            }
                            assertEquals(expected,pixels[y][x]);
                        }
                    }
                }
            }
        }
    }

    private static int widthFor(int[][] pixels) {
        return pixels[0].length;
    }

    @Test
    void transparentAndRoundedLowAlphaNeverEmitZeroAlpha() {
        UiRoundedSpans.emit(0,0,20,20,9,0x00334455,(l,t,r,b,c) -> fail("transparent"));
        var count = new int[1];
        UiRoundedSpans.emit(0,0,20,20,9,0x01334455,(l,t,r,b,c) -> {
            assertEquals(1,c >>> 24);
            count[0]++;
        });
        assertTrue(count[0] > 0);
        assertThrows(NullPointerException.class, () -> UiRoundedSpans.emit(0,0,1,1,0,-1,null));
        assertThrows(IllegalArgumentException.class, () -> UiRoundedSpans.emit(0,0,0,1,0,-1,(l,t,r,b,c)->{}));
        assertThrows(ArithmeticException.class, () -> UiRoundedSpans.emit(Integer.MAX_VALUE,0,1,1,0,-1,(l,t,r,b,c)->{}));
    }
}
