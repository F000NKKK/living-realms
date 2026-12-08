package io.github.f000nkkk.livingrealms.platform.ui.wand;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class WandCoordinateStepTest {
    @Test
    void stableNumericPropertiesRoundTripAndMalformedValuesFallBack() {
        for (var step : WandCoordinateStep.values()) {
            var properties = step.toProperties();
            assertEquals(Integer.toString(step.blocks()), properties.getProperty(WandCoordinateStep.CONFIG_KEY));
            assertSame(step, WandCoordinateStep.fromProperties(properties));
        }
        var properties = new java.util.Properties();
        assertSame(WandCoordinateStep.ONE, WandCoordinateStep.fromProperties(properties));
        for (String invalid : new String[]{"", "0", "-1", "3", "128", "TEN", "NaN", "2147483648"}) {
            properties.setProperty(WandCoordinateStep.CONFIG_KEY, invalid);
            assertSame(WandCoordinateStep.ONE, WandCoordinateStep.fromProperties(properties));
        }
        properties.setProperty(WandCoordinateStep.CONFIG_KEY, " 16 ");
        assertSame(WandCoordinateStep.CHUNK, WandCoordinateStep.fromProperties(properties));
    }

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
