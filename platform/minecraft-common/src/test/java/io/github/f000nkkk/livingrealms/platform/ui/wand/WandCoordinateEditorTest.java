package io.github.f000nkkk.livingrealms.platform.ui.wand;

import io.github.f000nkkk.livingrealms.core.spatial.BlockPoint;
import org.junit.jupiter.api.Test;

import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.none;
import static io.github.f000nkkk.livingrealms.foundation.prelude.Prelude.some;
import static org.junit.jupiter.api.Assertions.*;

final class WandCoordinateEditorTest {
    @Test
    void editsSignedPointsAndValidatesWithoutExceptions() {
        var input = new WandCoordinateEditor(none(), none());
        assertTrue(input.action().isNone());
        for (int i = 0; i < WandCoordinateEditor.FIELDS; i++) {
            input.focus(i);
            for (char c : Integer.toString(i - 3).toCharArray()) input.type(c);
        }
        assertEquals(some(new WandUiAction.Coordinates(new BlockPoint(-3, -2, -1), new BlockPoint(0, 1, 2))), input.action());
        input.step(true);
        assertEquals(0, input.focus());
        input.step(false);
        assertEquals(5, input.focus());
        input.focus(0);
        input.type('-');
        assertTrue(input.action().isNone());
        input.type('2');
        input.type('-');
        input.type('x');
        assertEquals("-2", input.value(0));
        input.erase();
        assertEquals("-", input.value(0));
        input.focus(0);
        input.erase();
        input.erase();
        assertEquals("", input.value(0));
        assertThrows(IllegalArgumentException.class, () -> input.focus(-1));
        assertThrows(IllegalArgumentException.class, () -> input.focus(6));
    }

    @Test
    void prefillsAndRejectsOverflowIncludingNegativeLimit() {
        var first = new BlockPoint(Integer.MIN_VALUE, 0, Integer.MAX_VALUE);
        var second = new BlockPoint(3, 4, 5);
        var input = new WandCoordinateEditor(some(first), some(second));
        assertEquals(some(new WandUiAction.Coordinates(first, second)), input.action());
        assertSame(input.action(), input.action());
        for (char c : "2147483648".toCharArray()) input.type(c);
        assertTrue(input.action().isNone());
        input.focus(0);
        for (char c : "-2147483649".toCharArray()) input.type(c);
        input.type('9');
        assertEquals("-2147483649", input.value(0));
        assertTrue(input.action().isNone());
        input.focus(0);
        for (char c : "-2147483648".toCharArray()) input.type(c);
        assertTrue(input.action().isSome());
        assertThrows(NullPointerException.class, () -> new WandCoordinateEditor(null, none()));
        assertThrows(NullPointerException.class, () -> new WandCoordinateEditor(none(), null));
    }
}
