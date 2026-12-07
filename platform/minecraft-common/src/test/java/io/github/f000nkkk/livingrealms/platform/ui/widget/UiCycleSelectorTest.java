package io.github.f000nkkk.livingrealms.platform.ui.widget;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

final class UiCycleSelectorTest {
    @Test
    void wrapsBothWays() {
        var values = new ArrayList<>(List.of("a", "b", "c"));
        for (int i = 0; i < values.size(); i++) {
            assertEquals(some(values.get((i + 1) % values.size())),
                    UiCycleSelector.step(values, values.get(i), true));
            assertEquals(some(values.get(Math.floorMod(i - 1, values.size()))),
                    UiCycleSelector.step(values, values.get(i), false));
        }
        assertEquals(List.of("a", "b", "c"), values);
    }

    @Test
    void handlesMissingSelectionAndInvalidInputs() {
        assertEquals(none(), UiCycleSelector.step(List.of(), "a", true));
        assertEquals(none(), UiCycleSelector.step(List.of("a"), "a", false));
        assertEquals(none(), UiCycleSelector.step(List.of("a", "b"), "c", true));
        assertEquals(some("b"), UiCycleSelector.step(List.of("a", "b"), "a", true));
        assertThrows(NullPointerException.class, () -> UiCycleSelector.step(null, "a", true));
        assertThrows(NullPointerException.class, () -> UiCycleSelector.step(List.of("a"), null, true));
        var invalid = new ArrayList<String>();
        invalid.add("a");
        invalid.add(null);
        assertThrows(NullPointerException.class, () -> UiCycleSelector.step(invalid, "a", true));
    }
}
