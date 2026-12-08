package io.github.f000nkkk.livingrealms.platform.ui.widget;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

final class UiTextCaretTest {
    @Test
    void nearestMeasuredBoundaryUsesUnequalGlyphWidthsAndRightTieBreak() {
        int[] prefix = {0, 3, 10, 14};
        var offsets = new double[]{-100, 0, 1.49, 1.5, 6.49, 6.5, 11.99, 12, 14, 100};
        int[] expected = {0, 0, 0, 1, 1, 2, 2, 3, 3, 3};
        for (int i = 0; i < offsets.length; i++) {
            assertEquals(expected[i], UiTextCaret.nearest(3, offsets[i], index -> prefix[index]));
        }
        assertEquals(0, UiTextCaret.nearest(0, 100, index -> { throw new AssertionError(); }));
    }

    @Test
    void midpointCannotOverflowWithLargeMeasuredWidths() {
        assertEquals(1, UiTextCaret.nearest(2, 1_600_000_000.0,
                index -> index == 1 ? 1_500_000_000 : Integer.MAX_VALUE));
        assertEquals(2, UiTextCaret.nearest(2, 2_000_000_000.0,
                index -> index == 1 ? 1_500_000_000 : Integer.MAX_VALUE));
    }
}
