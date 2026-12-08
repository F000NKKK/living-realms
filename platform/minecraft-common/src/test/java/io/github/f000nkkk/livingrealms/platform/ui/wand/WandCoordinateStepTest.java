package io.github.f000nkkk.livingrealms.platform.ui.wand;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class WandCoordinateStepTest {
    @Test
    void allStepsCycleInBothDirectionsWithExactAcceleration() {
        var values = WandCoordinateStep.values();
        int[] expected = {1, 5, 10, 16, 32, 64};
        assertEquals(expected.length, values.length);
        for (int i = 0; i < values.length; i++) {
            var step = values[i];
            assertEquals(expected[i], step.blocks());
            assertEquals(expected[i], step.amount(false));
            assertEquals(expected[i] * 10, step.amount(true));
            assertSame(values[(i + 1) % values.length], step.cycle(true));
            assertSame(values[(i + values.length - 1) % values.length], step.cycle(false));
        }
    }
}
