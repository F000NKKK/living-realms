package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class WandNumericKeysTest {
    private static final int[] ROW = {39, 30, 31, 32, 33, 34, 35, 36, 37, 38};
    private static final int[] PAD = {98, 89, 90, 91, 92, 93, 94, 95, 96, 97};

    private static WandCoordinateEditor editor() {
        return new WandCoordinateEditor(some(new BlockPoint(1, 2, 3)), some(new BlockPoint(4, 5, 6)));
    }

    @Test
    void everyPhysicalDigitOnBothKeyboardsReplacesSelectedAxis() {
        var input = editor();
        for (int digit = 0; digit < 10; digit++) {
            for (var keyboard : new int[][]{ROW, PAD}) {
                input.selectAll();
                assertTrue(WandNumericKeys.type(input, keyboard[digit]));
                assertEquals(Integer.toString(digit), input.value(0));
            }
        }
    }

    @Test
    void actualMinusAndRepeatedKeyEventsDoNotRequireCharacterEvents() {
        var input = editor();
        assertTrue(WandNumericKeys.type(input, 45));
        assertEquals("-", input.value(0));
        for (int key : new int[]{30, 30, 98, 97}) {
            assertTrue(WandNumericKeys.type(input, key));
        }
        assertEquals("-1109", input.value(0));
        input.focus(3);
        assertTrue(WandNumericKeys.type(input, 86));
        assertTrue(WandNumericKeys.type(input, 89));
        assertTrue(WandNumericKeys.type(input, 39));
        assertEquals("-10", input.value(3));
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(-1109, 2, 3),
                new BlockPoint(-10, 5, 6))), input.action());
        assertTrue(input.undo());
        assertEquals("-1", input.value(3));
        assertTrue(input.redo());
        assertEquals("-10", input.value(3));
    }

    @Test
    void unrelatedScancodesNeverMutateTheFormOrHistory() {
        var input = editor();
        var before = input.action();
        for (int key : new int[]{-1, 0, 29, 40, 44, 46, 79, 80, 81, 82, 85, 87, 88, 99, 333, 512}) {
            assertFalse(WandNumericKeys.type(input, key), "scancode " + key);
        }
        assertSame(before, input.action());
        assertFalse(input.undo());
    }
}
