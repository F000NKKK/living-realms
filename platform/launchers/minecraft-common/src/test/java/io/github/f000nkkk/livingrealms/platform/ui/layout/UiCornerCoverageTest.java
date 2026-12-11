package io.github.f000nkkk.livingrealms.platform.ui.layout;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

final class UiCornerCoverageTest {
    @Test
    void everyPackedSampleMatchesIndependentSubpixelReferenceAndSymmetry() {
        boolean empty = false;
        boolean partial = false;
        boolean full = false;
        for (int radius = 1; radius <= UiCornerCoverage.MAX_RADIUS; radius++) {
            for (int row = 0; row < radius; row++) {
                long packed = UiCornerCoverage.row(radius, row);
                int previous = 0;
                for (int column = 0; column < radius; column++) {
                    int count = UiCornerCoverage.samples(packed, column);
                    int reference = 0;
                    for (double y = row + 0.125; y < row + 1; y += 0.25) {
                        for (double x = column + 0.125; x < column + 1; x += 0.25) {
                            if (Math.hypot(radius - x, radius - y) <= radius) {
                                reference++;
                            }
                        }
                    }
                    assertEquals(reference, count);
                    assertEquals(count, UiCornerCoverage.samples(UiCornerCoverage.row(radius, column), row));
                    assertTrue(count >= previous);
                    assertTrue(count <= UiCornerCoverage.SAMPLES);
                    empty |= count == 0;
                    partial |= count > 0 && count < UiCornerCoverage.SAMPLES;
                    full |= count == UiCornerCoverage.SAMPLES;
                    previous = count;
                }
            }
        }
        assertTrue(empty);
        assertTrue(partial);
        assertTrue(full);
        assertThrows(IllegalArgumentException.class, () -> UiCornerCoverage.row(0, 0));
        assertThrows(IllegalArgumentException.class, () -> UiCornerCoverage.row(10, 0));
        assertThrows(IllegalArgumentException.class, () -> UiCornerCoverage.row(9, -1));
        assertThrows(IllegalArgumentException.class, () -> UiCornerCoverage.row(9, 9));
    }

    @Test
    void scalesAlphaWithRoundingAndPreservesAllRgbBits() {
        for (int alpha = 0; alpha <= 255; alpha++) {
            int argb = (alpha << 24) | 0xA17D25;
            for (int coverage = 0; coverage <= UiCornerCoverage.SAMPLES; coverage++) {
                int result = UiCornerCoverage.color(argb, coverage);
                assertEquals(0xA17D25, result & 0xFFFFFF);
                assertEquals(Math.round(alpha * coverage / 16f), result >>> 24);
            }
            assertEquals(argb, UiCornerCoverage.color(argb, UiCornerCoverage.SAMPLES));
        }
    }
}
